package com.example.dencm.decrypt

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.FileOutputStream
import java.util.ArrayDeque

/**
 * SAF 目录树扫描（零新依赖：直接用 DocumentsContract，不用 androidx.documentfile）。
 * 全部为阻塞 IO，必须在工作线程调用。
 */
object NcmScanner {

    private val NCM_EXT = ".ncm"
    private val AUDIO_EXTS = setOf(".flac", ".mp3", ".wav", ".m4a", ".aac", ".ogg", ".opus")

    /** 扫描结果：ncm 列表 + 其他音频文件列表（直接转移用）。 */
    data class ScanResult(
        val ncm: List<NcmFile>,
        val others: List<NcmFile>,
    )

    /** 递归枚举 [treeUri] 下的全部文件，按类型分成两组。 */
    fun scan(context: Context, treeUri: Uri): ScanResult {
        val resolver = context.contentResolver
        val rootId = DocumentsContract.getTreeDocumentId(treeUri)
        val ncm = mutableListOf<NcmFile>()
        val others = mutableListOf<NcmFile>()
        val stack = ArrayDeque<Pair<String, String>>() // docId -> relative path
        stack.push(rootId to "")

        while (stack.isNotEmpty()) {
            val (parentId, relPath) = stack.pop()
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
            resolver.query(childrenUri, null, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val docId = cursor.getString(cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID))
                    val name = cursor.getString(cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME))
                    val mime = cursor.getString(cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE))
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        stack.push(docId to if (relPath.isEmpty()) name else "$relPath/$name")
                    } else {
                        val lower = name.lowercase()
                        val isNcm = lower.endsWith(NCM_EXT)
                        val isAudio = AUDIO_EXTS.any { lower.endsWith(it) }
                        if (!isNcm && !isAudio) continue
                        val size = if (cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE) >= 0)
                            cursor.getLong(cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)) else -1L
                        val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        val item = NcmFile(uri = uri, name = name, size = size, relativePath = relPath, meta = null)
                        if (isNcm) ncm += item else others += item
                    }
                }
            }
        }
        return ScanResult(
            ncm = ncm.sortedBy { (it.relativePath + "/" + it.name).lowercase() },
            others = others.sortedBy { (it.relativePath + "/" + it.name).lowercase() },
        )
    }

    /**
     * 懒读取元数据：ncm 的 头+密钥+元数据+封面 全部位于文件头部（lib 构造器只读头部），
     * 因此只拷贝前 [HEAD_BYTES]（2MB，封面通常 <1MB）到缓存即可解析，无需整文件拷贝。
     * 文件小于 2MB 时全量拷贝。失败（截断/非 ncm/IO 异常）→ null。
     */
    fun readMetaFromHead(context: Context, uri: Uri, size: Long, cacheDir: File): NcmMeta? {
        val headLen = if (size in 1..HEAD_BYTES) size else HEAD_BYTES
        val tmp = File(cacheDir, "meta_${System.nanoTime()}.ncm")
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tmp).use { output ->
                    val buf = ByteArray(64 * 1024)
                    var remaining = headLen
                    while (remaining > 0) {
                        val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                        if (n <= 0) break
                        output.write(buf, 0, n)
                        remaining -= n
                    }
                }
            }
            NativeBridge.readMeta(tmp.absolutePath)
        } catch (_: Exception) {
            null
        } catch (t: Throwable) {
            // 兜底：连 Error（如 UnsatisfiedLinkError）也只降级为 null，绝不拖垮进程
            null
        } finally {
            tmp.delete()
        }
    }

    private const val HEAD_BYTES = 2L * 1024 * 1024
}
