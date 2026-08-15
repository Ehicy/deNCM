// Transcode pipeline orchestration (Android-only: AMediaExtractor/AMediaCodec via NDK).
#pragma once
#include <cstddef>
#include <cstdint>
#include <string>

namespace dencm {

// Target formats (must match NativeBridge.kt constants).
enum TargetFormat {
    TARGET_FLAC = 0,
    TARGET_WAV = 1,
    TARGET_MP3 = 2,
    TARGET_ORIGINAL = 3,
};

// Error codes:
//   0 ok | -1 bad args | -10 extractor/setup | -11 decode | -12 encode | -13 io | -14 tag write | -15 unsupported source
//
// input  : decrypted audio file (mp3/flac) on a real filesystem path (cache dir)
// output : target file path (cache dir); caller streams it to SAF/MediaStore afterwards
// coverData/coverSize: optional embedded cover (nullptr/0 allowed)
// progress: optional byte-progress callback (0..1), throttled internally; nullptr allowed
int convert(const std::string& input, const std::string& output, int target,
            const std::string& title, const std::string& artist, const std::string& album,
            const uint8_t* coverData, size_t coverSize,
            void (*progress)(void* ctx, float fraction) = nullptr, void* progressCtx = nullptr);

} // namespace dencm
