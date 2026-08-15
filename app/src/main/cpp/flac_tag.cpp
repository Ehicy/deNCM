// FLAC metadata block builder implementation.
#include "flac_tag.h"

#include <cstdio>
#include <cstring>

namespace dencm {


namespace {

constexpr size_t kMaxHeadRead = 1 << 20; // 1 MiB of metadata is plenty

uint32_t be24(const uint8_t* p) { return ((uint32_t)p[0] << 16) | ((uint32_t)p[1] << 8) | p[2]; }
uint32_t le32(const uint8_t* p) { return (uint32_t)p[0] | ((uint32_t)p[1] << 8) | ((uint32_t)p[2] << 16) | ((uint32_t)p[3] << 24); }

void putLe32(std::vector<uint8_t>& v, uint32_t x) {
    v.push_back((uint8_t)x); v.push_back((uint8_t)(x >> 8));
    v.push_back((uint8_t)(x >> 16)); v.push_back((uint8_t)(x >> 24));
}
void putBe32(std::vector<uint8_t>& v, uint32_t x) {
    v.push_back((uint8_t)(x >> 24)); v.push_back((uint8_t)(x >> 16));
    v.push_back((uint8_t)(x >> 8)); v.push_back((uint8_t)x);
}

void appendBytes(std::vector<uint8_t>& dst, const void* src, size_t n) {
    const uint8_t* p = static_cast<const uint8_t*>(src);
    dst.insert(dst.end(), p, p + n);
}

} // namespace

bool readFlacMeta(const uint8_t* head, size_t headLen,
                  std::vector<std::vector<uint8_t>>& blockPayloads,
                  std::vector<uint8_t>& blockTypes,
                  size_t& frameOffset) {
    blockPayloads.clear();
    blockTypes.clear();
    if (headLen < 4) return false;
    if (head[0] != 'f' || head[1] != 'L' || head[2] != 'a' || head[3] != 'C') return false;
    size_t off = 4;
    bool last = false;
    while (!last) {
        if (off + 4 > headLen) return false;
        uint8_t b = head[off];
        last = (b & 0x80) != 0;
        uint8_t type = b & 0x7F;
        uint32_t len = be24(head + off + 1);
        off += 4;
        if (off + len > headLen) return false;
        blockTypes.push_back(type);
        blockPayloads.emplace_back(head + off, head + off + len);
        off += len;
    }
    frameOffset = off;
    return true;
}

bool buildFlacComment(const FlacTags& tags, std::vector<uint8_t>& payload) {
    payload.clear();
    const char vendor[] = "deNCM";
    putLe32(payload, (uint32_t)(sizeof(vendor) - 1));
    appendBytes(payload, vendor, sizeof(vendor) - 1);

    struct Field { const char* key; const std::string& val; };
    Field fields[] = {
        {"TITLE", tags.title}, {"ARTIST", tags.artist}, {"ALBUM", tags.album}
    };
    uint32_t count = 0;
    for (auto& f : fields) if (!f.val.empty()) ++count;
    putLe32(payload, count);
    for (auto& f : fields) {
        if (f.val.empty()) continue;
        std::string item = std::string(f.key) + "=" + f.val;
        putLe32(payload, (uint32_t)item.size());
        appendBytes(payload, item.data(), item.size());
    }
    return true;
}

bool buildFlacPicture(const uint8_t* data, size_t len, std::vector<uint8_t>& payload) {
    payload.clear();
    if (data == nullptr || len == 0) return false;
    putBe32(payload, 3); // picture type: front cover
    const char* mime = (len >= 2 && data[0] == 0xFF && data[1] == 0xD8) ? "image/jpeg" : "image/png";
    putBe32(payload, (uint32_t)std::strlen(mime));
    appendBytes(payload, mime, std::strlen(mime));
    putBe32(payload, 0); // description length
    putBe32(payload, 0); // width
    putBe32(payload, 0); // height
    putBe32(payload, 0); // depth
    putBe32(payload, 0); // colors
    putBe32(payload, (uint32_t)len);
    appendBytes(payload, data, len);
    return true;
}

bool rewriteFlacWithTags(const std::string& inPath, const std::string& outPath,
                         const FlacTags& tags,
                         const uint8_t* coverData, size_t coverSize,
                         void (*progress)(void* ctx, float fraction), void* progressCtx) {
    FILE* in = nullptr;
    FILE* out = nullptr;
    bool ok = false;
    in = std::fopen(inPath.c_str(), "rb");
    if (in == nullptr) goto done;
    out = std::fopen(outPath.c_str(), "wb");
    if (out == nullptr) goto done;

    {
        std::vector<uint8_t> head(kMaxHeadRead);
        size_t n = std::fread(head.data(), 1, head.size(), in);
        head.resize(n);
        std::vector<std::vector<uint8_t>> payloads;
        std::vector<uint8_t> types;
        size_t frameOffset = 0;
        if (!readFlacMeta(head.data(), head.size(), payloads, types, frameOffset)) goto done;
        if (payloads.empty() || types[0] != 0) goto done; // STREAMINFO must be first
        std::vector<uint8_t> comment, picture;
        if (!buildFlacComment(tags, comment)) goto done;
        bool hasCover = coverData != nullptr && coverSize > 0 && buildFlacPicture(coverData, coverSize, picture);

        // header: fLaC + blocks
        if (std::fwrite("fLaC", 1, 4, out) != 4) goto done;
        // count blocks actually written (skipped COMMENT/PICTURE do not count!)
        size_t kept = 0;
        for (size_t i = 0; i < payloads.size(); ++i) {
            if (types[i] != 4 && types[i] != 6) ++kept;
        }
        size_t total = kept + 1 + (hasCover ? 1 : 0);
        size_t index = 0;
        auto writeBlock = [&](uint8_t type, const uint8_t* data, uint32_t len) {
            bool last = (++index == total);
            uint8_t hdr = (last ? 0x80 : 0x00) | (type & 0x7F);
            std::fputc(hdr, out);
            std::fputc((len >> 16) & 0xFF, out);
            std::fputc((len >> 8) & 0xFF, out);
            std::fputc(len & 0xFF, out);
            std::fwrite(data, 1, len, out);
        };
        for (size_t i = 0; i < payloads.size(); ++i) {
            if (types[i] == 4 || types[i] == 6) continue; // replace comment/picture
            writeBlock(types[i], payloads[i].data(), (uint32_t)payloads[i].size());
        }
        writeBlock(4, comment.data(), (uint32_t)comment.size());
        if (hasCover) writeBlock(6, picture.data(), (uint32_t)picture.size());

        // stream the frames verbatim
        if (std::fseek(in, (long)frameOffset, SEEK_SET) != 0) goto done;
        {
            unsigned long long total = 0;
            {
                std::fseek(in, 0, SEEK_END);
                total = (unsigned long long)std::ftell(in);
                std::fseek(in, (long)frameOffset, SEEK_SET);
            }
            unsigned long long copied = 0;
            unsigned long long lastReport = 0;
            std::vector<uint8_t> buf(1 << 16);
            size_t r;
            while ((r = std::fread(buf.data(), 1, buf.size(), in)) > 0) {
                if (std::fwrite(buf.data(), 1, r, out) != r) goto done;
                copied += r;
                if (progress != nullptr && total > 0 && (copied - lastReport >= 262144 || copied >= total)) {
                    lastReport = copied;
                    progress(progressCtx, copied >= total ? 1.0f : (float)((double)copied / (double)total));
                }
            }
            if (progress != nullptr) progress(progressCtx, 1.0f);
        }
        ok = true;
    }

done:
    if (in) std::fclose(in);
    if (out) {
        std::fclose(out);
        if (!ok) std::remove(outPath.c_str());
    }
    return ok;
}

} // namespace dencm
