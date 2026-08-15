// ID3v2.3 tag writer implementation.
#include "id3_tag.h"

#include <cstring>

namespace dencm {

namespace {

// UTF-8 -> UTF-16LE (with BOM 0xFEFF). Invalid sequences are skipped.
std::vector<uint8_t> utf16LeWithBom(const std::string& utf8) {
    std::vector<uint8_t> out;
    out.reserve(2 + utf8.size() * 2);
    out.push_back(0xFF); out.push_back(0xFE); // BOM
    size_t i = 0, n = utf8.size();
    auto push16 = [&out](uint16_t u) {
        out.push_back((uint8_t)(u & 0xFF));
        out.push_back((uint8_t)(u >> 8));
    };
    while (i < n) {
        uint8_t c = (uint8_t)utf8[i];
        uint32_t cp = 0;
        int extra = 0;
        if (c < 0x80) { cp = c; }
        else if ((c & 0xE0) == 0xC0 && i + 1 < n) { cp = ((c & 0x1F) << 6) | (utf8[i+1] & 0x3F); extra = 1; }
        else if ((c & 0xF0) == 0xE0 && i + 2 < n) { cp = ((c & 0x0F) << 12) | ((utf8[i+1] & 0x3F) << 6) | (utf8[i+2] & 0x3F); extra = 2; }
        else if ((c & 0xF8) == 0xF0 && i + 3 < n) { cp = ((c & 0x07) << 18) | ((utf8[i+1] & 0x3F) << 12) | ((utf8[i+2] & 0x3F) << 6) | (utf8[i+3] & 0x3F); extra = 3; }
        else { ++i; continue; }
        if (cp >= 0xD800 && cp <= 0xDFFF) { i += 1 + extra; continue; } // stray surrogate
        if (cp > 0xFFFF) {
            cp -= 0x10000;
            push16((uint16_t)(0xD800 + (cp >> 10)));
            push16((uint16_t)(0xDC00 + (cp & 0x3FF)));
        } else {
            push16((uint16_t)cp);
        }
        i += 1 + extra;
    }
    return out;
}

void appendFrame(std::vector<uint8_t>& out, const char id[4], const std::vector<uint8_t>& body) {
    if (body.empty()) return;
    if (body.size() > 0xFFFFFF) return; // frame too large, skip
    for (int k = 0; k < 4; ++k) out.push_back((uint8_t)id[k]);
    size_t sz = body.size();
    out.push_back((uint8_t)(sz >> 16));
    out.push_back((uint8_t)(sz >> 8));
    out.push_back((uint8_t)sz);
    out.push_back(0); out.push_back(0); // flags
    out.insert(out.end(), body.begin(), body.end());
}

// Text frame body: encoding byte 0x01 + UTF-16LE(BOM) payload.
std::vector<uint8_t> textBody(const std::string& value) {
    std::vector<uint8_t> body;
    body.push_back(0x01);
    auto u = utf16LeWithBom(value);
    body.insert(body.end(), u.begin(), u.end());
    return body;
}

const char* mimeOf(const uint8_t* data, size_t n) {
    // JPEG starts FF D8; everything else assumed PNG (matches upstream lib behavior).
    if (n >= 2 && data[0] == 0xFF && data[1] == 0xD8) return "image/jpeg";
    return "image/png";
}

} // namespace

bool buildId3v2(const Id3Tags& tags, std::vector<uint8_t>& out) {
    out.clear();
    out.reserve(1024 + tags.coverSize);

    appendFrame(out, "TIT2", textBody(tags.title));
    appendFrame(out, "TPE1", textBody(tags.artist));
    appendFrame(out, "TALB", textBody(tags.album));

    if (tags.coverData != nullptr && tags.coverSize > 0 && tags.coverSize <= 0xFFFFFF) {
        const char* mime = mimeOf(tags.coverData, tags.coverSize);
        std::vector<uint8_t> body;
        body.push_back(0x00);              // text encoding (description below is latin1)
        size_t mlen = std::strlen(mime) + 1;
        body.insert(body.end(), mime, mime + mlen);
        body.push_back(0x03);              // picture type: front cover
        body.push_back(0x00);              // description: empty string (latin1, NUL-terminated)
        body.insert(body.end(), tags.coverData, tags.coverData + tags.coverSize);
        appendFrame(out, "APIC", body);
    }

    size_t bodySize = out.size();
    if (bodySize > 0x0FFFFFFF) { out.clear(); return false; }

    std::vector<uint8_t> full;
    full.reserve(10 + bodySize);
    const char magic[3] = {'I', 'D', '3'};
    full.insert(full.end(), magic, magic + 3);
    full.push_back(0x03); full.push_back(0x00); full.push_back(0x00); // v2.3.0, no flags
    // synchsafe size
    full.push_back((uint8_t)((bodySize >> 21) & 0x7F));
    full.push_back((uint8_t)((bodySize >> 14) & 0x7F));
    full.push_back((uint8_t)((bodySize >> 7) & 0x7F));
    full.push_back((uint8_t)(bodySize & 0x7F));
    full.insert(full.end(), out.begin(), out.end());
    out.swap(full);
    return true;
}

size_t id3v2Size(const uint8_t* data, size_t len) {
    if (len < 10) return 0;
    if (data[0] != 'I' || data[1] != 'D' || data[2] != '3') return 0;
    if ((data[6] & 0x80) || (data[7] & 0x80) || (data[8] & 0x80) || (data[9] & 0x80)) return 0;
    size_t size = ((size_t)data[6] << 21) | ((size_t)data[7] << 14) | ((size_t)data[8] << 7) | data[9];
    return 10 + size;
}

} // namespace dencm
