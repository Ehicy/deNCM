// LAME MP3 encoder wrapper implementation.
#include "lame_encode.h"

#include <cstdio>
#include <vector>

#include <lame.h>

namespace dencm {

Mp3Encoder::Mp3Encoder() = default;

Mp3Encoder::~Mp3Encoder() {
    if (f_ != nullptr) std::fclose(f_);
    if (lame_ != nullptr) lame_close(static_cast<lame_t>(lame_));
}

bool Mp3Encoder::open(const std::string& path, int sampleRate, int channels, bool append) {
    path_ = path;
    f_ = std::fopen(path.c_str(), append ? "ab" : "wb");
    if (f_ == nullptr) return false;

    lame_t gf = lame_init();
    if (gf == nullptr) return false;
    lame_ = gf;
    lame_set_in_samplerate(gf, sampleRate);
    lame_set_num_channels(gf, channels);
    lame_set_brate(gf, 320);
    lame_set_quality(gf, 2);
    lame_set_bWriteVbrTag(gf, 0);
    if (lame_init_params(gf) < 0) return false;
    channels_ = channels;
    ok_ = true;
    return true;
}

bool Mp3Encoder::write(const int16_t* pcm, size_t frames) {
    if (!ok_ || f_ == nullptr) return false;
    if (frames == 0) return true;
    lame_t gf = static_cast<lame_t>(lame_);
    const size_t maxOut = size_t(1.25 * frames * channels_ * 2) + 7200;
    std::vector<unsigned char> out(maxOut);
    int written = lame_encode_buffer_interleaved(gf,
        const_cast<int16_t*>(pcm), (int)frames, out.data(), (int)maxOut);
    if (written < 0) return false;
    if (written > 0) return std::fwrite(out.data(), 1, (size_t)written, f_) == (size_t)written;
    return true;
}

bool Mp3Encoder::finish() {
    if (!ok_ || f_ == nullptr) return false;
    lame_t gf = static_cast<lame_t>(lame_);
    std::vector<unsigned char> out(7200 * 4);
    int written = lame_encode_flush(gf, out.data(), (int)out.size());
    while (written > 0) {
        if (std::fwrite(out.data(), 1, (size_t)written, f_) != (size_t)written) return false;
        written = lame_encode_flush(gf, out.data(), (int)out.size());
    }
    bool ok = (written == 0);
    std::fclose(f_);
    f_ = nullptr;
    if (!ok) std::remove(path_.c_str());
    return ok;
}

} // namespace dencm
