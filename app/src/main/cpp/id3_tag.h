// ID3v2.3 tag writer (pure C++, host-testable).
// Text frames use encoding byte 0x01 (UTF-16LE with BOM) for full CJK compatibility.
#pragma once
#include <cstddef>
#include <cstdint>
#include <string>
#include <vector>

namespace dencm {

struct Id3Tags {
    std::string title;
    std::string artist;
    std::string album;
    const uint8_t* coverData = nullptr;
    size_t coverSize = 0;
};

// Builds a complete ID3v2.3 tag (10-byte header + frames). Returns false on size overflow only.
bool buildId3v2(const Id3Tags& tags, std::vector<uint8_t>& out);

// If the stream begins with an ID3v2 tag, returns its total byte length (header + body), else 0.
size_t id3v2Size(const uint8_t* data, size_t len);

} // namespace dencm
