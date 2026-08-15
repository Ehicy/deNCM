// Transcode pipeline implementation (Android-only).
#include "transcode.h"

#include <cstdio>
#include <cstring>
#include <vector>

#include <fcntl.h>
#include <sys/stat.h>
#include <unistd.h>

#include <media/NdkMediaCodec.h>
#include <media/NdkMediaExtractor.h>
#include <media/NdkMediaFormat.h>

#include "flac_tag.h"
#include "id3_tag.h"
#include "lame_encode.h"
#include "wav_write.h"

#include <FLAC/stream_decoder.h>

namespace dencm {

namespace {

// ---------------------------------------------------------------------------
// AudioSink: receives decoded 16-bit interleaved PCM.
// ---------------------------------------------------------------------------
struct AudioSink {
    virtual ~AudioSink() = default;
    virtual bool init(int sampleRate, int channels) = 0;
    virtual bool write(const int16_t* pcm, size_t frames) = 0;
    virtual bool finish() = 0;
};

enum class SrcKind { Unknown, Mp3, Flac };
SrcKind sniffKind(const std::string& path);

// Decode mp3/flac from [path], streaming PCM into [sink].
// Byte progress (extractor-fed bytes / file size) reported throttled via [progress].
int decodeAudio(const std::string& path, AudioSink& sink,
                void (*progress)(void* ctx, float fraction), void* progressCtx) {
    unsigned long long totalBytes = 0;
    {
        FILE* pf = std::fopen(path.c_str(), "rb");
        if (pf != nullptr) {
            std::fseek(pf, 0, SEEK_END);
            totalBytes = (unsigned long long)std::ftell(pf);
            std::fclose(pf);
        }
    }
    unsigned long long fedBytes = 0;
    unsigned long long lastReport = 0;
    auto report = [&](bool force) {
        if (progress == nullptr || totalBytes == 0) return;
        if (!force && fedBytes - lastReport < (totalBytes / 200 + 1)) return;
        lastReport = fedBytes;
        float f = fedBytes >= totalBytes ? 1.0f : (float)((double)fedBytes / (double)totalBytes);
        progress(progressCtx, f);
    };

    AMediaExtractor* ex = AMediaExtractor_new();
    if (ex == nullptr) { return -10; }
    // Android 16（targetSdk 36+）：MediaExtractor 拒绝路径式 setDataSource
    // （AMEDIA_ERROR_UNSUPPORTED），必须走文件描述符。fd 在解码期间保持打开。
    int fd = ::open(path.c_str(), O_RDONLY);
    if (fd < 0) {
        AMediaExtractor_delete(ex);
        return -10;
    }
    struct stat st{};
    if (::fstat(fd, &st) != 0) { ::close(fd); AMediaExtractor_delete(ex); return -10; }
    media_status_t ds = AMediaExtractor_setDataSourceFd(ex, fd, 0, (off64_t)st.st_size);
    if (ds != AMEDIA_OK) {
        ::close(fd);
        AMediaExtractor_delete(ex);
        return -10;
    }

    AMediaFormat* trackFmt = nullptr;
    const char* mime = nullptr;
    size_t trackIdx = 0;
    bool found = false;
    size_t count = AMediaExtractor_getTrackCount(ex);
    for (size_t i = 0; i < count; ++i) {
        AMediaFormat* f = AMediaExtractor_getTrackFormat(ex, i);
        if (f == nullptr) { continue; }
        const char* m = nullptr;
        if (!AMediaFormat_getString(f, AMEDIAFORMAT_KEY_MIME, &m)) m = nullptr;
        if (m != nullptr && std::strncmp(m, "audio/", 6) == 0) {
            trackFmt = f; mime = m; trackIdx = i; found = true;
            break;
        }
        AMediaFormat_delete(f);
    }
    if (!found) { ::close(fd); AMediaExtractor_delete(ex); return -10; }

    AMediaExtractor_selectTrack(ex, trackIdx);

    AMediaCodec* codec = AMediaCodec_createDecoderByType(mime);
    if (codec == nullptr) {
        ::close(fd);
        AMediaFormat_delete(trackFmt);
        AMediaExtractor_delete(ex);
        return -10;
    }
    int rc = 0;
    bool sinkInit = false;
    bool inputDone = false;
    bool outputDone = false;
    int sr = 0;
    int ch = 0;
    uint64_t loopGuard = 0; // 保险：防病态流死循环（正常音频远小于该次数）

    if (AMediaCodec_configure(codec, trackFmt, nullptr, nullptr, 0) != AMEDIA_OK) {
        rc = -10; goto cleanup;
    }
    if (AMediaCodec_start(codec) != AMEDIA_OK) {
        rc = -10; goto cleanup;
    }
    while (!outputDone && rc == 0 && loopGuard < 20'000'000) {
        ++loopGuard;
        if (!inputDone) {
            ssize_t inIdx = AMediaCodec_dequeueInputBuffer(codec, 10000); // 10ms
            if (inIdx >= 0) {
                size_t cap = 0;
                uint8_t* buf = AMediaCodec_getInputBuffer(codec, (size_t)inIdx, &cap);
                ssize_t nread = AMediaExtractor_readSampleData(ex, buf, cap);
                if (nread < 0) {
                    AMediaCodec_queueInputBuffer(codec, (size_t)inIdx, 0, 0, 0,
                                                 AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM);
                    inputDone = true;
                } else {
                    AMediaCodec_queueInputBuffer(codec, (size_t)inIdx, 0, (size_t)nread, 0, 0);
                    AMediaExtractor_advance(ex);
                    fedBytes += (unsigned long long)nread;
                    report(false);
                }
            } else if (inIdx != AMEDIACODEC_INFO_TRY_AGAIN_LATER) {
                rc = -11;
            }
        }

        AMediaCodecBufferInfo info;
        ssize_t outIdx = AMediaCodec_dequeueOutputBuffer(codec, &info, 10000);
        if (outIdx >= 0) {
            if (!sinkInit) {
                AMediaFormat* of = AMediaCodec_getOutputFormat(codec);
                if (of != nullptr) {
                    AMediaFormat_getInt32(of, AMEDIAFORMAT_KEY_SAMPLE_RATE, &sr);
                    AMediaFormat_getInt32(of, AMEDIAFORMAT_KEY_CHANNEL_COUNT, &ch);
                    AMediaFormat_delete(of);
                }
                if (sr <= 0) sr = 44100;
                if (ch <= 0) ch = 2;
                if (!sink.init(sr, ch)) {
                    rc = -12;
                    AMediaCodec_releaseOutputBuffer(codec, (size_t)outIdx, false);
                    break;
                }
                sinkInit = true;
            }
            if (info.size > 0) {
                size_t cap = 0;
                uint8_t* buf = AMediaCodec_getOutputBuffer(codec, (size_t)outIdx, &cap);
                if (buf != nullptr) {
                    size_t frames = (size_t)info.size / (size_t)(ch * 2);
                    if (!sink.write(reinterpret_cast<const int16_t*>(buf + info.offset), frames)) {
                        rc = -13;
                        AMediaCodec_releaseOutputBuffer(codec, (size_t)outIdx, false);
                        break;
                    }
                }
            }
            if ((info.flags & AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true;
            AMediaCodec_releaseOutputBuffer(codec, (size_t)outIdx, false);
        } else if (outIdx == AMEDIACODEC_INFO_OUTPUT_FORMAT_CHANGED) {
            // format picked up lazily above via getOutputFormat
        } else if (outIdx == AMEDIACODEC_INFO_OUTPUT_BUFFERS_CHANGED) {
            // obsolete in modern NDK; ignore
        } else if (outIdx != AMEDIACODEC_INFO_TRY_AGAIN_LATER) {
            rc = -11;
        }
    }
    if (loopGuard >= 20'000'000) rc = -11; // 解码超时保护
    report(true); // 终态上报（含失败路径，让 UI 收敛）

    if (rc == 0) {
        if (!sink.finish()) rc = -13;
    }

cleanup:
    AMediaCodec_stop(codec);
    AMediaCodec_delete(codec);
    AMediaFormat_delete(trackFmt);
    AMediaExtractor_delete(ex);
    ::close(fd);
    return rc;
}

// 通用直解（完全绕开 MediaExtractor——部分 ROM 提取器残缺）：
// 直接以 raw 流喂给解码器。FLAC：csd-0=fLaC+STREAMINFO，从帧区开始喂；
// MP3：跳过 ID3v2，从首帧开始喂（解码器自解析帧头）。
// 采样率/声道在首个输出缓冲时从输出格式取（懒初始化 sink）。
int decodeDirect(const std::string& path, const char* mime,
                 const uint8_t* csd, size_t csdSize, size_t skipBytes,
                 int preSr, int preCh,
                 AudioSink& sink,
                 void (*progress)(void* ctx, float fraction), void* progressCtx) {
    // 文件总长（进度用）
    unsigned long long totalBytes = 0;
    {
        FILE* f2 = std::fopen(path.c_str(), "rb");
        if (f2 != nullptr) {
            std::fseek(f2, 0, SEEK_END);
            totalBytes = (unsigned long long)std::ftell(f2);
            std::fclose(f2);
        }
    }
    if (skipBytes > totalBytes) return -10;
    unsigned long long fedBytes = skipBytes;
    unsigned long long lastReport = 0;
    auto report = [&](bool force) {
        if (progress == nullptr || totalBytes == 0) return;
        if (!force && fedBytes - lastReport < (totalBytes / 200 + 1)) return;
        lastReport = fedBytes;
        float f = fedBytes >= totalBytes ? 1.0f : (float)((double)fedBytes / (double)totalBytes);
        progress(progressCtx, f);
    };

    AMediaCodec* codec = AMediaCodec_createDecoderByType(mime);
    if (codec == nullptr) {
        return -10;
    }
    AMediaFormat* fmt = AMediaFormat_new();
    AMediaFormat_setString(fmt, AMEDIAFORMAT_KEY_MIME, mime);
    if (preSr > 0 && preCh > 0) {
        AMediaFormat_setInt32(fmt, AMEDIAFORMAT_KEY_SAMPLE_RATE, preSr);
        AMediaFormat_setInt32(fmt, AMEDIAFORMAT_KEY_CHANNEL_COUNT, preCh);
    }
    AMediaFormat_setInt32(fmt, AMEDIAFORMAT_KEY_MAX_INPUT_SIZE, (int32_t)(totalBytes > 0 ? totalBytes : (1 << 20)));
    if (csd != nullptr && csdSize > 0) {
        AMediaFormat_setBuffer(fmt, AMEDIAFORMAT_KEY_CSD_0, csd, csdSize);
    }

    int rc = 0;
    if (AMediaCodec_configure(codec, fmt, nullptr, nullptr, 0) != AMEDIA_OK) {
        AMediaFormat_delete(fmt);
        AMediaCodec_delete(codec);
        return -10;
    }
    AMediaFormat_delete(fmt);
    if (AMediaCodec_start(codec) != AMEDIA_OK) {
        AMediaCodec_delete(codec);
        return -10;
    }

    FILE* in = std::fopen(path.c_str(), "rb");
    if (in == nullptr) {
        AMediaCodec_stop(codec);
        AMediaCodec_delete(codec);
        return -10;
    }
    if (skipBytes > 0) {
        if (std::fseek(in, (long)skipBytes, SEEK_SET) != 0) {
            std::fclose(in);
            AMediaCodec_stop(codec);
            AMediaCodec_delete(codec);
            return -10;
        }
    }

    bool sinkInit = false;
    int channels = 2;
    bool inputDone = false;
    bool outputDone = false;
    uint64_t loopGuard = 0;
    size_t outBuffers = 0;

    while (!outputDone && rc == 0 && loopGuard < 20'000'000) {
        ++loopGuard;
        if (!inputDone) {
            ssize_t inIdx = AMediaCodec_dequeueInputBuffer(codec, 10000);
            if (inIdx >= 0) {
                size_t cap = 0;
                uint8_t* buf = AMediaCodec_getInputBuffer(codec, (size_t)inIdx, &cap);
                size_t nread = std::fread(buf, 1, cap, in);
                if (nread == 0) {
                    AMediaCodec_queueInputBuffer(codec, (size_t)inIdx, 0, 0, 0,
                                                 AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM);
                    inputDone = true;
                } else {
                    AMediaCodec_queueInputBuffer(codec, (size_t)inIdx, 0, nread, 0, 0);
                    fedBytes += nread;
                    report(false);
                }
            } else if (inIdx != AMEDIACODEC_INFO_TRY_AGAIN_LATER) {
                rc = -11;
            }
        }

        AMediaCodecBufferInfo info;
        ssize_t outIdx = AMediaCodec_dequeueOutputBuffer(codec, &info, 10000);
        if (outIdx >= 0) {
            if (!sinkInit) {
                int sr = 0, ch = 0;
                AMediaFormat* of = AMediaCodec_getOutputFormat(codec);
                if (of != nullptr) {
                    AMediaFormat_getInt32(of, AMEDIAFORMAT_KEY_SAMPLE_RATE, &sr);
                    AMediaFormat_getInt32(of, AMEDIAFORMAT_KEY_CHANNEL_COUNT, &ch);
                    AMediaFormat_delete(of);
                }
                if (sr <= 0) sr = 44100;
                if (ch <= 0) ch = 2;
                channels = ch;
                if (!sink.init(sr, ch)) {
                    rc = -12;
                    AMediaCodec_releaseOutputBuffer(codec, (size_t)outIdx, false);
                    break;
                }
                sinkInit = true;
            }
            if (info.size > 0) {
                size_t cap = 0;
                uint8_t* buf = AMediaCodec_getOutputBuffer(codec, (size_t)outIdx, &cap);
                if (buf != nullptr) {
                    size_t frames = (size_t)info.size / (size_t)(channels * 2);
                    if (!sink.write(reinterpret_cast<const int16_t*>(buf + info.offset), frames)) {
                        rc = -13;
                        AMediaCodec_releaseOutputBuffer(codec, (size_t)outIdx, false);
                        break;
                    }
                    outBuffers++;
                }
            }
            if ((info.flags & AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true;
            AMediaCodec_releaseOutputBuffer(codec, (size_t)outIdx, false);
        } else if (outIdx == AMEDIACODEC_INFO_OUTPUT_FORMAT_CHANGED ||
                   outIdx == AMEDIACODEC_INFO_OUTPUT_BUFFERS_CHANGED) {
            // ignore
        } else if (outIdx != AMEDIACODEC_INFO_TRY_AGAIN_LATER) {
            rc = -11;
        }
    }
    if (loopGuard >= 20'000'000) rc = -11;
    report(true);

    std::fclose(in);
    AMediaCodec_stop(codec);
    AMediaCodec_delete(codec);
    if (rc == 0 && !sink.finish()) rc = -13;
    if (rc == 0 && outBuffers == 0) rc = -16; // 解码器零输出（配置/喂法不匹配）
    return rc;
}

// FLAC 纯软件解码（libFLAC，全机型通用，不依赖任何系统解码器）。
// 进度按"已写样本数/总样本数"（STREAMINFO 36bit total samples）精确上报。
struct FlacSwCtx {
    AudioSink* sink = nullptr;
    int channels = 2;
    int bps = 16;
    unsigned long long totalSamples = 0;
    unsigned long long doneSamples = 0;
    unsigned long long lastReport = 0;
    void (*progress)(void* ctx, float fraction) = nullptr;
    void* progressCtx = nullptr;
    bool failed = false;
    int outBuffers = 0;
};

static FLAC__StreamDecoderWriteStatus flacSwWrite(
        const FLAC__StreamDecoder*, const FLAC__Frame* frame,
        const FLAC__int32* const buffer[], void* clientData) {
    auto* c = static_cast<FlacSwCtx*>(clientData);
    if (c == nullptr || c->sink == nullptr) return FLAC__STREAM_DECODER_WRITE_STATUS_ABORT;
    const unsigned blocksize = frame->header.blocksize;
    std::vector<int16_t> pcm((size_t)blocksize * (size_t)c->channels);
    const int shift = frame->header.bits_per_sample > 16 ? frame->header.bits_per_sample - 16 : 0;
    for (unsigned ch = 0; ch < (unsigned)c->channels; ++ch) {
        const FLAC__int32* src = buffer[ch];
        for (unsigned i = 0; i < blocksize; ++i) {
            int v = shift > 0 ? (int)(src[i] >> shift) : (int)src[i];
            if (v > 32767) v = 32767;
            if (v < -32768) v = -32768;
            pcm[(size_t)i * (size_t)c->channels + ch] = (int16_t)v;
        }
    }
    if (!c->sink->write(pcm.data(), blocksize)) {
        c->failed = true;
        return FLAC__STREAM_DECODER_WRITE_STATUS_ABORT;
    }
    c->outBuffers++;
    c->doneSamples += blocksize;
    if (c->progress != nullptr && c->totalSamples > 0 &&
        c->doneSamples - c->lastReport >= c->totalSamples / 200 + 1) {
        c->lastReport = c->doneSamples;
        float f = c->doneSamples >= c->totalSamples ? 1.0f
                  : (float)((double)c->doneSamples / (double)c->totalSamples);
        c->progress(c->progressCtx, f);
    }
    return FLAC__STREAM_DECODER_WRITE_STATUS_CONTINUE;
}

static void flacSwMeta(const FLAC__StreamDecoder*, const FLAC__StreamMetadata*, void*) {
    // 忽略（采样率/声道已由我方 readFlacMeta 解析）
}

static void flacSwError(const FLAC__StreamDecoder*, FLAC__StreamDecoderErrorStatus, void* clientData) {
    static_cast<FlacSwCtx*>(clientData)->failed = true;
}

int decodeFlacSoftware(const std::string& path, AudioSink& sink,
                       void (*progress)(void* ctx, float fraction), void* progressCtx) {
    // 解析 STREAMINFO：采样率/声道/总样本数
    FILE* pf = std::fopen(path.c_str(), "rb");
    if (pf == nullptr) return -10;
    std::vector<uint8_t> head(1 << 20);
    size_t headLen = std::fread(head.data(), 1, head.size(), pf);
    std::fclose(pf);
    head.resize(headLen);
    std::vector<std::vector<uint8_t>> payloads;
    std::vector<uint8_t> types;
    size_t frameOffset = 0;
    if (!readFlacMeta(head.data(), head.size(), payloads, types, frameOffset)) return -10;
    if (payloads.empty() || types[0] != 0 || payloads[0].size() < 18) return -10;
    const std::vector<uint8_t>& si = payloads[0];
    int sr = ((si[10] << 12) | (si[11] << 4) | (si[12] >> 4));
    int ch = ((si[12] >> 1) & 0x07) + 1;
    int bps = (((si[12] & 0x01) << 4) | (si[13] >> 4)) + 1; // 字段存 bps-1
    if (bps <= 1) bps = 16; // 编码 0 = 未知，默认 16
    unsigned long long totalSamples =
        (((unsigned long long)si[13] & 0x0F) << 32) |
        ((unsigned long long)si[14] << 24) | ((unsigned long long)si[15] << 16) |
        ((unsigned long long)si[16] << 8) | (unsigned long long)si[17];
    if (!sink.init(sr, ch)) return -12;

    FlacSwCtx ctx;
    ctx.sink = &sink;
    ctx.channels = ch;
    ctx.bps = bps;
    ctx.totalSamples = totalSamples;
    ctx.progress = progress;
    ctx.progressCtx = progressCtx;

    FLAC__StreamDecoder* dec = FLAC__stream_decoder_new();
    if (dec == nullptr) return -10;
    FILE* in = std::fopen(path.c_str(), "rb");
    if (in == nullptr) {
        FLAC__stream_decoder_delete(dec);
        return -10;
    }
    FLAC__StreamDecoderInitStatus st = FLAC__stream_decoder_init_FILE(
        dec, in, flacSwWrite, flacSwMeta, flacSwError, &ctx);
    if (st != FLAC__STREAM_DECODER_INIT_STATUS_OK) {
        std::fclose(in);
        FLAC__stream_decoder_delete(dec);
        return -10;
    }
    FLAC__stream_decoder_process_until_end_of_stream(dec);
    FLAC__stream_decoder_finish(dec);
    FLAC__stream_decoder_delete(dec);
    std::fclose(in);

    int rc = ctx.failed ? -11 : 0;
    if (rc == 0 && ctx.outBuffers == 0) rc = -16;
    if (rc == 0 && !sink.finish()) rc = -13;
    if (progress != nullptr) progress(progressCtx, 1.0f);
    return rc;
}

// MP3 直解：跳过 ID3v2，解析首帧头得到采样率/声道（荣耀的解码器配置时要求），
// 然后从首帧开始喂 raw MPEG 帧。
int decodeMp3Direct(const std::string& path, AudioSink& sink,
                    void (*progress)(void* ctx, float fraction), void* progressCtx) {
    std::vector<uint8_t> head(1 << 20); // ID3+封面可达数百 KB，缓冲要给足
    size_t headLen = 0;
    {
        FILE* f = std::fopen(path.c_str(), "rb");
        if (f == nullptr) return -10;
        headLen = std::fread(head.data(), 1, head.size(), f);
        std::fclose(f);
    }
    head.resize(headLen);
    size_t skip = id3v2Size(head.data(), head.size());

    // 找首帧同步（FF Ex），解析采样率/声道
    int sr = 0, ch = 0;
    static const int mpeg1Rates[3] = {44100, 48000, 32000};
    static const int mpeg2Rates[3] = {22050, 24000, 16000};
    static const int mpeg25Rates[3] = {11025, 12000, 8000};
    for (size_t i = skip; i + 4 <= head.size(); ++i) {
        if (head[i] != 0xFF || (head[i + 1] & 0xE0) != 0xE0) continue;
        unsigned b1 = head[i + 1], b2 = head[i + 2], b3 = head[i + 3];
        unsigned version = (b1 >> 3) & 0x03;   // 3=MPEG1, 2=MPEG2, 0=MPEG2.5
        unsigned srIdx = (b2 >> 2) & 0x03;
        if (srIdx == 3) continue;
        if (version == 3) sr = mpeg1Rates[srIdx];
        else if (version == 2) sr = mpeg2Rates[srIdx];
        else if (version == 0) sr = mpeg25Rates[srIdx];
        unsigned mode = (b3 >> 6) & 0x03;
        ch = (mode == 3) ? 1 : 2;
        break;
    }
    return decodeDirect(path, "audio/mpeg", nullptr, 0, skip, sr, ch,
                        sink, progress, progressCtx);
}

// ---------------------------------------------------------------------------
// Sinks
// ---------------------------------------------------------------------------

// WAV: direct streaming write, header patched at finish.
struct WavSink : AudioSink {
    WavWriter w_;
    WavTags tags_;
    std::string path_;

    explicit WavSink(const std::string& path, const WavTags& tags)
        : path_(path), tags_(tags) {}

    bool init(int sr, int ch) override {
        return w_.open(path_, sr, ch, tags_);
    }
    bool write(const int16_t* pcm, size_t frames) override {
        return w_.write(pcm, frames);
    }
    bool finish() override { return w_.finish(); }
};

// MP3: ID3v2 header first, then LAME frames appended.
struct Mp3Sink : AudioSink {
    Mp3Encoder enc_;
    Id3Tags tags_;
    std::string path_;

    Mp3Sink(const std::string& path, const Id3Tags& tags)
        : path_(path), tags_(tags) {}

    bool init(int sr, int ch) override {
        std::vector<uint8_t> id3;
        if (!buildId3v2(tags_, id3)) return false;
        FILE* f = std::fopen(path_.c_str(), "wb");
        if (f == nullptr) return false;
        bool ok = id3.empty() || std::fwrite(id3.data(), 1, id3.size(), f) == id3.size();
        std::fclose(f);
        if (!ok) return false;
        return enc_.open(path_, sr, ch, /*append=*/true);
    }
    bool write(const int16_t* pcm, size_t frames) override {
        return enc_.write(pcm, frames);
    }
    bool finish() override { return enc_.finish(); }
};

// FLAC: encoder output collected to temp, then header rewritten with tags.
struct FlacSink : AudioSink {
    std::string tmpPath_;
    std::string outPath_;
    FlacTags tags_;
    const uint8_t* cover_ = nullptr;
    size_t coverSize_ = 0;
    AMediaCodec* codec_ = nullptr;
    FILE* f_ = nullptr;
    int channels_ = 0;
    bool initDone_ = false;

    FlacSink(const std::string& tmpPath, const std::string& outPath, const FlacTags& tags,
             const uint8_t* cover, size_t coverSize)
        : tmpPath_(tmpPath), outPath_(outPath), tags_(tags), cover_(cover), coverSize_(coverSize) {}

    ~FlacSink() override {
        if (codec_ != nullptr) { AMediaCodec_stop(codec_); AMediaCodec_delete(codec_); }
        if (f_ != nullptr) std::fclose(f_);
    }

    bool init(int sr, int ch) override {
        channels_ = ch;
        codec_ = AMediaCodec_createEncoderByType("audio/flac");
        if (codec_ == nullptr) return false;
        AMediaFormat* fmt = AMediaFormat_new();
        AMediaFormat_setString(fmt, AMEDIAFORMAT_KEY_MIME, "audio/flac");
        AMediaFormat_setInt32(fmt, AMEDIAFORMAT_KEY_SAMPLE_RATE, sr);
        AMediaFormat_setInt32(fmt, AMEDIAFORMAT_KEY_CHANNEL_COUNT, ch);
        AMediaFormat_setInt32(fmt, AMEDIAFORMAT_KEY_PCM_ENCODING, 16);
        AMediaFormat_setInt32(fmt, AMEDIAFORMAT_KEY_FLAC_COMPRESSION_LEVEL, 5);
        if (AMediaCodec_configure(codec_, fmt, nullptr, nullptr, AMEDIACODEC_CONFIGURE_FLAG_ENCODE) != AMEDIA_OK) {
            AMediaFormat_delete(fmt);
            return false;
        }
        AMediaFormat_delete(fmt);
        if (AMediaCodec_start(codec_) != AMEDIA_OK) return false;
        f_ = std::fopen(tmpPath_.c_str(), "wb");
        return f_ != nullptr;
    }

    bool write(const int16_t* pcm, size_t frames) override {
        // queue PCM, then drain encoder output
        size_t pending = frames;
        size_t off = 0;
        uint64_t guard = 0;
        while (pending > 0 && guard++ < 2'000'000) {
            ssize_t inIdx = AMediaCodec_dequeueInputBuffer(codec_, 10000);
            if (inIdx >= 0) {
                size_t cap = 0;
                uint8_t* buf = AMediaCodec_getInputBuffer(codec_, (size_t)inIdx, &cap);
                size_t want = pending * (size_t)channels_ * 2;
                size_t take = want < cap ? want : cap;
                std::memcpy(buf, pcm + off * (size_t)channels_, take);
                size_t framesTaken = take / ((size_t)channels_ * 2);
                AMediaCodec_queueInputBuffer(codec_, (size_t)inIdx, 0, take, 0, 0);
                pending -= framesTaken;
                off += framesTaken;
            } else if (inIdx != AMEDIACODEC_INFO_TRY_AGAIN_LATER) {
                return false;
            }
            if (!drain(false)) return false;
        }
        return pending == 0;
    }

    bool drain(bool untilEos) {
        uint64_t guard = 0;
        for (;;) {
            if (guard++ > 20'000'000) return false; // 防病态卡死
            AMediaCodecBufferInfo info;
            ssize_t outIdx = AMediaCodec_dequeueOutputBuffer(codec_, &info, 10000);
            if (outIdx >= 0) {
                if (info.size > 0) {
                    size_t cap = 0;
                    uint8_t* buf = AMediaCodec_getOutputBuffer(codec_, (size_t)outIdx, &cap);
                    if (buf != nullptr && std::fwrite(buf + info.offset, 1, (size_t)info.size, f_) != (size_t)info.size) {
                        AMediaCodec_releaseOutputBuffer(codec_, (size_t)outIdx, false);
                        return false;
                    }
                }
                bool eos = (info.flags & AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM) != 0;
                AMediaCodec_releaseOutputBuffer(codec_, (size_t)outIdx, false);
                if (eos) return true;
            } else if (outIdx == AMEDIACODEC_INFO_TRY_AGAIN_LATER) {
                return !untilEos;
            } else if (outIdx == AMEDIACODEC_INFO_OUTPUT_FORMAT_CHANGED ||
                       outIdx == AMEDIACODEC_INFO_OUTPUT_BUFFERS_CHANGED) {
                // continue
            } else {
                return false;
            }
        }
    }

    bool finish() override {
        // queue EOS and drain everything
        bool eosQueued = false;
        for (uint64_t guard = 0; !eosQueued && guard < 2'000'000; ++guard) {
            ssize_t inIdx = AMediaCodec_dequeueInputBuffer(codec_, 10000);
            if (inIdx >= 0) {
                AMediaCodec_queueInputBuffer(codec_, (size_t)inIdx, 0, 0, 0,
                                             AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM);
                eosQueued = true;
            } else if (inIdx != AMEDIACODEC_INFO_TRY_AGAIN_LATER) {
                return false;
            }
        }
        if (!eosQueued) return false;
        if (!drain(true)) return false;
        std::fclose(f_);
        f_ = nullptr;
        AMediaCodec_stop(codec_);
        AMediaCodec_delete(codec_);
        codec_ = nullptr;
        // rewrite header with tags (frames untouched)
        return rewriteFlacWithTags(tmpPath_, outPath_, tags_, cover_, coverSize_);
    }
};

// ---------------------------------------------------------------------------
// Format sniffing & passthrough
// ---------------------------------------------------------------------------

SrcKind sniffKind(const std::string& path) {    FILE* f = std::fopen(path.c_str(), "rb");
    if (f == nullptr) return SrcKind::Unknown;
    uint8_t head[10] = {0};
    size_t n = std::fread(head, 1, sizeof(head), f);
    std::fclose(f);
    if (n >= 4 && head[0] == 'f' && head[1] == 'L' && head[2] == 'a' && head[3] == 'C') return SrcKind::Flac;
    if (n >= 3 && head[0] == 'I' && head[1] == 'D' && head[2] == '3') return SrcKind::Mp3;
    if (n >= 2 && head[0] == 0xFF && (head[1] & 0xE0) == 0xE0) return SrcKind::Mp3;
    return SrcKind::Unknown;
}

// mp3 passthrough: our ID3v2 + original frames (existing ID3v2 skipped, ID3v1 kept).
bool passthroughMp3(const std::string& inPath, const std::string& outPath, const Id3Tags& tags,
                    void (*progress)(void* ctx, float fraction), void* progressCtx) {
    FILE* in = std::fopen(inPath.c_str(), "rb");
    if (in == nullptr) return false;
    std::vector<uint8_t> id3;
    if (!buildId3v2(tags, id3)) { std::fclose(in); return false; }
    FILE* out = std::fopen(outPath.c_str(), "wb");
    if (out == nullptr) { std::fclose(in); return false; }

    bool ok = true;
    if (!id3.empty() && std::fwrite(id3.data(), 1, id3.size(), out) != id3.size()) ok = false;

    std::vector<uint8_t> buf(1 << 16);
    size_t r = std::fread(buf.data(), 1, buf.size(), in);
    if (r >= 10) {
        size_t skip = id3v2Size(buf.data(), r);
        if (skip > 0) std::fseek(in, (long)skip, SEEK_SET);
        else std::fseek(in, 0, SEEK_SET);
    } else {
        std::fseek(in, 0, SEEK_SET);
    }
    while (ok && (r = std::fread(buf.data(), 1, buf.size(), in)) > 0) {
        if (std::fwrite(buf.data(), 1, r, out) != r) ok = false;
        if (ok && progress != nullptr) progress(progressCtx, 1.0f); // 直通拷贝极快，近似整体完成
    }
    if (progress != nullptr) progress(progressCtx, 1.0f);

    std::fclose(in);
    std::fclose(out);
    if (!ok) std::remove(outPath.c_str());
    return ok;
}

bool passthroughFlac(const std::string& inPath, const std::string& outPath,
                     const FlacTags& tags, const uint8_t* cover, size_t coverSize,
                     void (*progress)(void* ctx, float fraction), void* progressCtx) {
    return rewriteFlacWithTags(inPath, outPath, tags, cover, coverSize, progress, progressCtx);
}

// 解码分派：FLAC 走 libFLAC 纯软件解码（全机型通用），MP3 走 MediaCodec 直解，
// 未知格式走 extractor 兜底。
static int decodeAny(const std::string& in, AudioSink& sink,
                     void (*progress)(void* ctx, float fraction), void* progressCtx) {
    SrcKind kind = sniffKind(in);
    if (kind == SrcKind::Flac) {
        return decodeFlacSoftware(in, sink, progress, progressCtx);
    }
    if (kind == SrcKind::Mp3) {
        return decodeMp3Direct(in, sink, progress, progressCtx);
    }
    return decodeAudio(in, sink, progress, progressCtx);
}

int transcodeToFlac(const std::string& in, const std::string& out,
                    const FlacTags& tags, const uint8_t* cover, size_t coverSize,
                    void (*progress)(void* ctx, float fraction), void* progressCtx) {
    std::string tmp = out + ".flacraw";
    std::remove(tmp.c_str());
    {
        FlacSink sink(tmp, out, tags, cover, coverSize);
        int rc = decodeAny(in, sink, progress, progressCtx);
        if (rc != 0) { std::remove(tmp.c_str()); std::remove(out.c_str()); return rc; }
    }
    std::remove(tmp.c_str());
    return 0;
}

int transcodeToWav(const std::string& in, const std::string& out, const WavTags& tags,
                   void (*progress)(void* ctx, float fraction), void* progressCtx) {
    WavSink sink(out, tags);
    int rc = decodeAny(in, sink, progress, progressCtx);
    if (rc != 0) std::remove(out.c_str());
    return rc;
}

int transcodeToMp3(const std::string& in, const std::string& out, const Id3Tags& tags,
                   void (*progress)(void* ctx, float fraction), void* progressCtx) {
    Mp3Sink sink(out, tags);
    int rc = decodeAny(in, sink, progress, progressCtx);
    if (rc != 0) std::remove(out.c_str());
    return rc;
}

} // namespace

int convert(const std::string& input, const std::string& output, int target,
            const std::string& title, const std::string& artist, const std::string& album,
            const uint8_t* coverData, size_t coverSize,
            void (*progress)(void* ctx, float fraction), void* progressCtx) {
    if (input.empty() || output.empty() || target < 0 || target > 3) return -1;

    SrcKind kind = sniffKind(input);
    if (kind == SrcKind::Unknown) return -15;

    FlacTags ftags{title, artist, album};
    Id3Tags itags{title, artist, album, coverData, coverSize};
    WavTags wtags{title, artist, album};

    // Fast path: target equals source container -> passthrough + tag injection (lossless, no re-encode).
    bool passthrough = (target == TARGET_ORIGINAL) ||
                       (target == TARGET_MP3 && kind == SrcKind::Mp3) ||
                       (target == TARGET_FLAC && kind == SrcKind::Flac);
    if (passthrough) {
        if (kind == SrcKind::Mp3) {
            return passthroughMp3(input, output, itags, progress, progressCtx) ? 0 : -13;
        }
        return passthroughFlac(input, output, ftags, coverData, coverSize, progress, progressCtx) ? 0 : -14;
    }

    // Transcode paths.
    switch (target) {
        case TARGET_FLAC:
            return transcodeToFlac(input, output, ftags, coverData, coverSize, progress, progressCtx);
        case TARGET_WAV:
            return transcodeToWav(input, output, wtags, progress, progressCtx);
        case TARGET_MP3:
            return transcodeToMp3(input, output, itags, progress, progressCtx);
        default:
            return -1;
    }
}

} // namespace dencm
