package com.example.dencm.decrypt

/**
 * NCM 内嵌元数据。字段来自 lib 解析的 ncm 头（明文 JSON）。
 * 老版本文件可能无元数据 → 对应字段为空字符串/0。
 */
data class NcmMeta(
    val title: String,     // 曲名（只进标签，不参与文件名）
    val artist: String,    // 作者（多作者以 / 拼接）
    val album: String,     // 专辑
    val format: String,    // 原格式："mp3" / "flac"
    val bitrate: Int,      // 码率 bps
    val duration: Int,     // 时长 ms
    val cover: ByteArray?, // 封面（可能为空：网易 3.0 后部分文件无内置封面）
) {
    override fun equals(other: Any?): Boolean = other is NcmMeta &&
        title == other.title && artist == other.artist && album == other.album &&
        format == other.format && bitrate == other.bitrate &&
        duration == other.duration && cover.contentEquals(other.cover)

    override fun hashCode(): Int {
        var h = 31 * (31 * (31 * (31 * (31 * (31 * title.hashCode() + artist.hashCode()) +
            album.hashCode()) + format.hashCode()) + bitrate) + duration)
        h = 31 * h + (cover?.contentHashCode() ?: 0)
        return h
    }
}
