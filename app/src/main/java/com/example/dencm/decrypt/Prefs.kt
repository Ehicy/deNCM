package com.example.dencm.decrypt

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * 轻量偏好（SharedPreferences）：记住 源文件夹 / 输出模式与目录 / 目标格式。
 */
object Prefs {

    private const val NAME = "dencm_prefs"
    private const val KEY_SOURCE_TREE = "source_tree_uri"
    private const val KEY_OUTPUT_MODE = "output_mode"   // 0=下载/Music 1=源文件夹 2=自定义目录
    private const val KEY_OUTPUT_TREE = "output_tree_uri"
    private const val KEY_TARGET_FORMAT = "target_format"

    const val OUTPUT_MODE_MEDIA = 0
    const val OUTPUT_MODE_SOURCE = 1
    const val OUTPUT_MODE_TREE = 2

    private fun sp(context: Context) = context.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    /** 请求对 tree URI 的持久化读写授权（选完文件夹后调用一次）。 */
    fun persistTreePermission(context: Context, uri: Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        } catch (_: Exception) {
            // 部分 provider 不支持持久化授权；本次会话内仍可用
        }
    }

    fun getSourceTreeUri(context: Context): Uri? =
        sp(context).getString(KEY_SOURCE_TREE, null)?.let(Uri::parse)

    fun setSourceTreeUri(context: Context, uri: Uri?) {
        sp(context).edit().putString(KEY_SOURCE_TREE, uri?.toString()).apply()
    }

    fun getOutputMode(context: Context): Int =
        sp(context).getInt(KEY_OUTPUT_MODE, OUTPUT_MODE_MEDIA)

    fun setOutputMode(context: Context, mode: Int) {
        sp(context).edit().putInt(KEY_OUTPUT_MODE, mode).apply()
    }

    fun getOutputTreeUri(context: Context): Uri? =
        sp(context).getString(KEY_OUTPUT_TREE, null)?.let(Uri::parse)

    fun setOutputTreeUri(context: Context, uri: Uri?) {
        sp(context).edit().putString(KEY_OUTPUT_TREE, uri?.toString()).apply()
    }

    fun getTargetFormat(context: Context): OutputFormat =
        OutputFormat.entries.getOrElse(sp(context).getInt(KEY_TARGET_FORMAT, OutputFormat.FLAC.code)) {
            OutputFormat.FLAC
        }

    fun setTargetFormat(context: Context, format: OutputFormat) {
        sp(context).edit().putInt(KEY_TARGET_FORMAT, format.code).apply()
    }
}
