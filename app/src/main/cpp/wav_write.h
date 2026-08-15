// WAV container writer (pure C++, host-testable).
// Streaming: 44-byte placeholder header, PCM data, then patch lengths and append LIST INFO tags.
#pragma once
#include <cstddef>
#include <cstdint>
#include <string>

namespace dencm {

struct WavTags {
    std::string title;
    std::string artist;
    std::string album;
};

class WavWriter {
public:
    // Returns false if the file cannot be created.
    bool open(const std::string& path, int sampleRate, int channels, const WavTags& tags);
    // Writes interleaved 16-bit PCM frames. Returns false on IO error.
    bool write(const int16_t* pcm, size_t frames);
    // Patches RIFF/data sizes and appends LIST INFO. Returns false on error.
    bool finish();

private:
    FILE* f_ = nullptr;
    std::string path_;
    int sampleRate_ = 0;
    int channels_ = 0;
    uint64_t dataBytes_ = 0;
    WavTags tags_;
};

} // namespace dencm
