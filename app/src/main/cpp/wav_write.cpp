// WAV container writer implementation.
#include "wav_write.h"

#include <cstdio>
#include <cstring>
#include <vector>

namespace dencm {

namespace {

void putLe32(std::vector<uint8_t>& v, uint32_t x) {
    v.push_back((uint8_t)x); v.push_back((uint8_t)(x >> 8));
    v.push_back((uint8_t)(x >> 16)); v.push_back((uint8_t)(x >> 24));
}
void putLe16(std::vector<uint8_t>& v, uint16_t x) {
    v.push_back((uint8_t)x); v.push_back((uint8_t)(x >> 8));
}

// "LIST" + size + "INFO" + INAM/IART/IALB (UTF-8; most modern players read UTF-8 INFO).
bool buildInfoChunk(const WavTags& tags, std::vector<uint8_t>& out) {
    out.clear();
    struct Field { const char* id; const std::string& val; };
    Field fields[] = { {"INAM", tags.title}, {"IART", tags.artist}, {"IALB", tags.album} };
    std::vector<uint8_t> body;
    const char info[4] = {'I', 'N', 'F', 'O'};
    body.insert(body.end(), info, info + 4);
    for (auto& f : fields) {
        if (f.val.empty()) continue;
        body.insert(body.end(), f.id, f.id + 4);
        putLe32(body, (uint32_t)f.val.size() + 1); // + NUL, pad handled below
        body.insert(body.end(), f.val.begin(), f.val.end());
        body.push_back(0);
        if (body.size() % 2) body.push_back(0); // pad to even
    }
    const char list[4] = {'L', 'I', 'S', 'T'};
    out.insert(out.end(), list, list + 4);
    putLe32(out, (uint32_t)body.size());
    out.insert(out.end(), body.begin(), body.end());
    return true;
}

} // namespace

bool WavWriter::open(const std::string& path, int sampleRate, int channels, const WavTags& tags) {
    f_ = std::fopen(path.c_str(), "wb");
    if (f_ == nullptr) return false;
    path_ = path;
    sampleRate_ = sampleRate;
    channels_ = channels;
    dataBytes_ = 0;
    tags_ = tags;

    std::vector<uint8_t> h;
    const char riff[4] = {'R', 'I', 'F', 'F'};
    h.insert(h.end(), riff, riff + 4);
    putLe32(h, 0); // patched in finish()
    const char wave[4] = {'W', 'A', 'V', 'E'};
    h.insert(h.end(), wave, wave + 4);
    const char fmt[4] = {'f', 'm', 't', ' '};
    h.insert(h.end(), fmt, fmt + 4);
    putLe32(h, 16);
    putLe16(h, 1); // PCM
    putLe16(h, (uint16_t)channels);
    putLe32(h, (uint32_t)sampleRate);
    putLe32(h, (uint32_t)sampleRate * channels * 2);
    putLe16(h, (uint16_t)(channels * 2));
    putLe16(h, 16);
    const char data[4] = {'d', 'a', 't', 'a'};
    h.insert(h.end(), data, data + 4);
    putLe32(h, 0); // patched in finish()
    return std::fwrite(h.data(), 1, h.size(), f_) == h.size();
}

bool WavWriter::write(const int16_t* pcm, size_t frames) {
    if (f_ == nullptr) return false;
    size_t bytes = frames * (size_t)channels_ * 2;
    if (bytes == 0) return true;
    dataBytes_ += bytes;
    return std::fwrite(pcm, 1, bytes, f_) == bytes;
}

bool WavWriter::finish() {
    if (f_ == nullptr) return false;
    bool ok = true;

    std::vector<uint8_t> info;
    buildInfoChunk(tags_, info);

    if (dataBytes_ > 0xFFFFFFF0ull) ok = false; // RIFF32 overflow guard

    if (ok) {
        // patch data size at offset 40
        uint32_t dataSize = (uint32_t)dataBytes_;
        if (std::fseek(f_, 40, SEEK_SET) != 0) ok = false;
        uint8_t le2[4] = { (uint8_t)dataSize, (uint8_t)(dataSize >> 8), (uint8_t)(dataSize >> 16), (uint8_t)(dataSize >> 24) };
        if (ok && std::fwrite(le2, 1, 4, f_) != 4) ok = false;
    }
    if (ok) {
        // append LIST INFO after data (standard for streaming writers)
        if (std::fseek(f_, 0, SEEK_END) != 0) ok = false;
        if (ok && !info.empty() && std::fwrite(info.data(), 1, info.size(), f_) != info.size()) ok = false;
    }
    if (ok) {
        // RIFF size = total file size - 8 (must include the appended LIST chunk)
        long totalSize = std::ftell(f_);
        if (totalSize < 8) ok = false;
        uint32_t riffSize = (uint32_t)(totalSize - 8);
        if (ok && std::fseek(f_, 4, SEEK_SET) != 0) ok = false;
        uint8_t le[4] = { (uint8_t)riffSize, (uint8_t)(riffSize >> 8), (uint8_t)(riffSize >> 16), (uint8_t)(riffSize >> 24) };
        if (ok && std::fwrite(le, 1, 4, f_) != 4) ok = false;
    }

    std::fclose(f_);
    f_ = nullptr;
    if (!ok) std::remove(path_.c_str());
    return ok;
}

} // namespace dencm
