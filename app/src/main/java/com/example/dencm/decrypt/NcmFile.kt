package com.example.dencm.decrypt

import android.net.Uri

/**
 * 列表中的单个 ncm 文件（SAF 文档）。
 */
data class NcmFile(
    val uri: Uri,
    val name: String,          // 文件名（含 .ncm），输出保持原名只换扩展名
    val size: Long,            // 字节；未知为 -1
    val relativePath: String,  // 相对所选文件夹的子路径（根下为空串）
    val meta: NcmMeta?,        // 元数据（懒加载：null 表示尚未读取或读取失败）
) {
    val baseName: String
        get() = if (name.endsWith(".ncm", ignoreCase = true)) name.dropLast(4) else name
}
