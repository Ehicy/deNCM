// FLAC metadata block builder (pure C++, host-testable).
// Used for both transcode (rewrite encoder header) and passthrough (inject tags).
#pragma once
#include <cstddef>
#include <cstdint>
#include <string>
#include <vector>

namespace dencm {

struct FlacTags {
    std::string title;
    std::string artist;
    std::string album;
};

// Reads the metadata section of a FLAC file: returns true and fills
// [payload] with the concatenated non-COMMENT/non-PICTURE metadata block payloads
// (first one is always STREAMINFO per spec) and [frameOffset] with the byte offset
// where the audio frames start. Returns false if the file is not valid FLAC.
bool readFlacMeta(const uint8_t* head, size_t headLen,
                  std::vector<std::vector<uint8_t>>& blockPayloads,
                  std::vector<uint8_t>& blockTypes,
                  size_t& frameOffset);

// Builds a VORBIS_COMMENT payload (LE lengths) for the tags. Empty fields are omitted.
bool buildFlacComment(const FlacTags& tags, std::vector<uint8_t>& payload);

// Builds a PICTURE payload (BE lengths, type 3 = front cover). JPEG/PNG detected by magic.
bool buildFlacPicture(const uint8_t* data, size_t len, std::vector<uint8_t>& payload);

// Rewrites [inPath] to [outPath] injecting tags + cover:
// copies original blocks except COMMENT(4)/PICTURE(6), appends our COMMENT and PICTURE,
// sets the last-metadata-block flag on the final block, then streams the frames verbatim.
// STREAMINFO MD5 remains valid because frame bytes are untouched.
// progress: optional byte-copy progress (0..1), nullptr allowed.
// Returns true on success.
bool rewriteFlacWithTags(const std::string& inPath, const std::string& outPath,
                         const FlacTags& tags,
                         const uint8_t* coverData, size_t coverSize,
                         void (*progress)(void* ctx, float fraction) = nullptr,
                         void* progressCtx = nullptr);

} // namespace dencm
