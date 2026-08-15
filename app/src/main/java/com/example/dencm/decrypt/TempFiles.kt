package com.example.dencm.decrypt

import android.content.Context
import java.io.File

/**
 * 每任务独立缓存目录（一首歌一个任务、一个线程）：
 * cache/ncm/<taskId>/{src.ncm, decrypted, converted}
 * 任务结束整体清理，绝不影响源文件。
 */
object TempFiles {

    fun taskDir(context: Context, taskId: String): File {
        val dir = File(context.cacheDir, "ncm/$taskId")
        dir.mkdirs()
        return dir
    }

    fun cleanupTaskDir(dir: File) {
        dir.deleteRecursively()
    }

    /** 启动时清掉上次遗留的任务缓存。 */
    fun cleanupAll(context: Context) {
        File(context.cacheDir, "ncm").deleteRecursively()
    }

    /** 把 SAF 文档完整拷贝为真实文件（原生库只吃路径）。返回目标文件是否完整。 */
    fun copyFromUri(context: Context, uri: android.net.Uri, dest: File, expectedSize: Long = -1): Boolean {
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            }
            val ok = dest.exists() && dest.length() > 0 &&
                (expectedSize < 0 || dest.length() == expectedSize)
            if (!ok) dest.delete()
            ok
        } catch (_: Exception) {
            dest.delete()
            false
        }
    }
}
