package com.example.dencm.decrypt

/**
 * JNI 桥：全部音频重活（解密/元数据/转码/编码/标签）都在 C++ 侧完成，
 * Kotlin 只负责 UI 与平台胶水（SAF/MediaStore/线程调度）。
 */
object NativeBridge {

    init {
        System.loadLibrary("dencm")
    }

    /**
     * 解密 .ncm → [outputDir]（注意：lib 以"目录"方式输出，
     * 输出文件名 = 源文件名去掉 .ncm 换 mp3/flac，由 lib 识别）。
     * [callback] 可选字节进度（0..1，native 已节流，工作线程同步回调）。
     *
     * @return 0 成功；-1 参数错误；-3 打开失败/非 ncm；-4 C++ 异常；-5 未知异常；1 lib 返回错误
     */
    external fun decrypt(input: String, outputDir: String, callback: ProgressCallback? = null): Int

    /**
     * 读取 ncm 内嵌元数据（曲名/作者/专辑/原格式/码率/时长/封面）。
     * 打开失败或非 ncm 文件 → null；能打开但无元数据 → 字段为空的 [NcmMeta]。
     * 注意：此调用会解析文件头（读前几百 KB），IO 线程调用。
     */
    external fun readMeta(input: String): NcmMeta?

    /**
     * 转码 / 直通（全部 C++：AMediaCodec + LAME）。输入输出均为缓存区真实文件路径。
     * 目标格式与原格式相同时走直通（仅注入标签/封面，不重编码，无损）；
     * 否则解码后按目标重编码。源格式由 native 从文件魔数识别。
     * [callback] 可选字节进度（0..1，native 已节流）。
     *
     * @param target [OutputFormat] 的 code
     * @return 0 成功；-1 参数；-10 初始化；-11 解码；-12 编码；-13 IO；-14 标签；-15 不支持的源
     */
    external fun convert(
        input: String,
        output: String,
        target: Int,
        title: String,
        artist: String,
        album: String,
        cover: ByteArray?,
        callback: ProgressCallback? = null,
    ): Int
}

/** 原生进度回调（在 worker 线程同步触发；native 侧已节流）。 */
fun interface ProgressCallback {
    fun onProgress(fraction: Float)
}

/** 输出格式（code 与 native 枚举一致，勿改动）。 */
enum class OutputFormat(val code: Int) {
    FLAC(0),
    WAV(1),
    MP3(2),
    ORIGINAL(3),
}
