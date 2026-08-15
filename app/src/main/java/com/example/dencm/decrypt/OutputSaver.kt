package com.example.dencm.decrypt

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.io.File

/** 输出目标（三选一，用户定稿）。 */
sealed interface OutputTarget {
    /** 默认：下载/Music（MediaStore，零权限） */
    data object MediaStoreMusic : OutputTarget

    /** 源文件夹（与所选 ncm 同一目录树） */
    data class Tree(val treeUri: Uri) : OutputTarget
}

/**
 * 输出写入层（三选一目标，用户定稿）：
 * - MediaStoreMusic：默认「下载/Music」——IS_PENDING=1 写入→0 发布（防半成品进媒体库），
 *   重名先删后写 = 覆盖语义
 * - Tree：源文件夹 / 自定义目录（SAF DocumentsContract）——同名子文档截断重写，
 *   授权失效（荣耀等 ROM 会丢持久化授权）时抛明确错误，由 ViewModel 兜底降级默认目录
 * 另提供 existingNames（M12 回测去重）与 displayTreeName（UI 显示目录名）。
 */
object OutputSaver {

    /** 输出文件名：原名去掉 .ncm + 目标扩展名。保持原名、不含作者（用户定稿）。 */
    fun outputFileName(file: NcmFile, format: OutputFormat): String {
        val ext = when (format) {
            OutputFormat.FLAC -> "flac"
            OutputFormat.WAV -> "wav"
            OutputFormat.MP3 -> "mp3"
            OutputFormat.ORIGINAL -> when (file.meta?.format?.lowercase()) {
                "flac" -> "flac"
                else -> "mp3"
            }
        }
        return "${file.baseName}.$ext"
    }

    fun mimeFor(ext: String): String = when (ext) {
        "flac" -> "audio/flac"
        "wav" -> "audio/wav"
        "m4a" -> "audio/mp4"
        "aac" -> "audio/aac"
        "ogg", "opus" -> "audio/ogg"
        else -> "audio/mpeg"
    }

    /**
     * 把已转码的缓存文件 [source] 写入输出目标。**重名直接覆盖**（用户定稿）。
     * @return 写入位置的可展示描述；失败抛 IOException。
     */
    @Throws(java.io.IOException::class)
    fun save(context: Context, source: File, target: OutputTarget, fileName: String, mime: String): String {
        return when (target) {
            is OutputTarget.MediaStoreMusic -> saveToMediaStore(context, source, fileName, mime)
            is OutputTarget.Tree -> {
                saveToTree(context, source, target.treeUri, fileName, mime)
                displayTreeName(context, target.treeUri)
            }
        }
    }

    // ---- MediaStore（默认 下载/Music） ----
    private fun saveToMediaStore(context: Context, source: File, fileName: String, mime: String): String {
        val resolver = context.contentResolver
        val relativePath = "Download/Music"
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

        // 覆盖：先删同名（先收集 ID 再删，避免在游标遍历中删除）
        val existingIds = mutableListOf<Long>()
        resolver.query(
            collection,
            arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME),
            "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?",
            arrayOf(fileName, "$relativePath/"),
            null,
        )?.use { c ->
            while (c.moveToNext()) existingIds += c.getLong(0)
        }
        existingIds.forEach { id ->
            resolver.delete(collection, "${MediaStore.MediaColumns._ID}=?", arrayOf(id.toString()))
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$relativePath/")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw java.io.IOException("MediaStore insert failed: $fileName")

        try {
            resolver.openOutputStream(uri, "w")?.use { out ->
                source.inputStream().use { it.copyTo(out) }
            } ?: throw java.io.IOException("openOutputStream failed: $fileName")

            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return "$relativePath/$fileName"
    }

    // ---- SAF 树（源文件夹 / 自定义目录） ----
    private fun saveToTree(context: Context, source: File, treeUri: Uri, fileName: String, mime: String) {
        val resolver = context.contentResolver
        val rootId = DocumentsContract.getTreeDocumentId(treeUri)

        // 覆盖：找同名子文档 → 截断重写；否则新建
        var existing: Uri? = null
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootId)
        resolver.query(children, null, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME))
                val m = cursor.getString(cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE))
                if (name == fileName && m != DocumentsContract.Document.MIME_TYPE_DIR) {
                    existing = DocumentsContract.buildDocumentUriUsingTree(
                        treeUri,
                        cursor.getString(cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)),
                    )
                    break
                }
            }
        }

        val target: Uri? = existing ?: runCatching {
            DocumentsContract.createDocument(resolver, treeUri, mime, fileName)
        }.getOrNull()

        if (target == null) {
            // 树 URI 已失效（授权丢失，荣耀等 ROM 常见）→ 明确报错提示重选目录
            throw java.io.IOException("输出目录授权已失效，请重新选择输出位置")
        }

        resolver.openOutputStream(target, "wt")?.use { out ->
            source.inputStream().use { it.copyTo(out) }
        } ?: throw java.io.IOException("openOutputStream failed: $fileName")
    }

    /** 树 URI 的可读名（UI 显示用）；失败返回 "已选文件夹"。 */
    fun displayTreeName(context: Context, treeUri: Uri): String {
        return try {
            val rootId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootId)
            context.contentResolver.query(
                rootUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null, null, null,
            )?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: "已选文件夹"
        } catch (_: Exception) {
            "已选文件夹"
        }
    }

    /** 目标目录中已存在的全部文件名（回测去重用，单次批量查询）。 */
    fun existingNames(context: Context, target: OutputTarget): Set<String> {
        return when (target) {
            is OutputTarget.MediaStoreMusic -> {
                val names = mutableSetOf<String>()
                runCatching {
                    context.contentResolver.query(
                        MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                        arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
                        "${MediaStore.MediaColumns.RELATIVE_PATH}=?",
                        arrayOf("Download/Music/"),
                        null,
                    )?.use { c ->
                        while (c.moveToNext()) names += c.getString(0) ?: ""
                    }
                }
                names
            }
            is OutputTarget.Tree -> {
                val names = mutableSetOf<String>()
                runCatching {
                    val rootId = DocumentsContract.getTreeDocumentId(target.treeUri)
                    val children = DocumentsContract.buildChildDocumentsUriUsingTree(target.treeUri, rootId)
                    context.contentResolver.query(children, null, null, null, null)?.use { cursor ->
                        while (cursor.moveToNext()) {
                            val name = cursor.getString(cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME))
                            val mime = cursor.getString(cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE))
                            if (mime != DocumentsContract.Document.MIME_TYPE_DIR) names += name
                        }
                    }
                }
                names
            }
        }
    }
}
