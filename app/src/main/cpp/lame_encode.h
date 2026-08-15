// LAME MP3 encoder wrapper (links libmp3lame.so; host-testable with a host lame build).
#pragma once
#include <cstdint>
#include <string>

namespace dencm {

// Streams PCM in, writes MPEG frames to a FILE we open ourselves.
// ID3 tags are handled separately (see id3_tag.h) and written before frames.
class Mp3Encoder {
public:
    Mp3Encoder();
    ~Mp3Encoder();
    Mp3Encoder(const Mp3Encoder&) = delete;
    Mp3Encoder& operator=(const Mp3Encoder&) = delete;

    // Opens output file and initializes LAME (CBR 320k, quality 2).
    // When [append] is true, frames are appended to an existing file (e.g. after an ID3 header).
    bool open(const std::string& path, int sampleRate, int channels, bool append = false);
    // Encodes interleaved 16-bit PCM frames. Returns false on error.
    bool write(const int16_t* pcm, size_t frames);
    // Flushes final frames and closes. Returns false on error.
    bool finish();

    const std::string& path() const { return path_; }

private:
    void* lame_ = nullptr; // lame_t
    FILE* f_ = nullptr;
    std::string path_;
    int channels_ = 0;
    bool ok_ = false;
};

} // namespace dencm
