package com.example.dencm.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.dencm.R
import com.example.dencm.decrypt.NcmFile
import com.example.dencm.decrypt.TaskStage
import com.example.dencm.decrypt.TaskState

/** 单个 ncm 文件的 MD3 卡片：勾选 + 封面 + 信息 + 状态。 */
@Composable
fun FileCard(
    file: NcmFile,
    selected: Boolean,
    generated: Boolean,
    task: TaskState?,
    enabled: Boolean,
    onToggle: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    val active = task != null && task.stage != TaskStage.QUEUED &&
        task.stage != TaskStage.DONE && task.stage != TaskStage.FAILED

    Surface(
        shape = MaterialTheme.shapes.large,
        color = when {
            generated -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
            task?.stage == TaskStage.FAILED -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
            task?.stage == TaskStage.DONE -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
            selected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
            else -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f)
        },
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
        modifier = modifier
            .fillMaxWidth()
            .floatingShadow(MaterialTheme.shapes.large, spread = 7.dp, alpha = 0.18f)
            .clip(MaterialTheme.shapes.large)
            .bouncyClickable(enabled = enabled && !generated) { onToggle() },
    ) {
        Column {
            Row(
                modifier = Modifier.padding(start = 4.dp, top = 8.dp, end = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = selected && !generated,
                    onCheckedChange = { onToggle() },
                    enabled = enabled && !generated,
                )

                CoverThumb(cover = file.meta?.cover)

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = file.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val meta = file.meta
                    if (meta != null) {
                        Text(
                            text = listOf(meta.title, meta.artist, meta.album)
                                .filter { it.isNotBlank() }.joinToString(" · ").ifEmpty { file.name },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = meta.format.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            if (meta.bitrate > 0) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.bitrate_kbps, meta.bitrate / 1000),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (meta.duration > 0) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = formatDuration(meta.duration),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (file.relativePath.isNotEmpty()) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = file.relativePath,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    } else {
                        Text(
                            text = subtitle ?: stringResource(R.string.unknown_meta),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // 状态区
                when {
                    generated -> StatusChip("✗ " + stringResource(R.string.already_generated), MaterialTheme.colorScheme.error)
                    task?.stage == null -> Unit
                    task?.stage == TaskStage.QUEUED -> StatusChip(stringResource(R.string.stage_queued), MaterialTheme.colorScheme.onSurfaceVariant)
                    task?.stage == TaskStage.PREPARING -> StatusChip(stringResource(R.string.stage_preparing), MaterialTheme.colorScheme.primary)
                    task?.stage == TaskStage.DECRYPTING -> StatusChip(stringResource(R.string.stage_decrypting), MaterialTheme.colorScheme.primary)
                    task?.stage == TaskStage.TRANSCODING -> StatusChip(stringResource(R.string.stage_transcoding), MaterialTheme.colorScheme.primary)
                    task?.stage == TaskStage.WRITING -> StatusChip(stringResource(R.string.stage_writing), MaterialTheme.colorScheme.primary)
                    task?.stage == TaskStage.DONE -> StatusChip("✓ " + stringResource(R.string.stage_done), MaterialTheme.colorScheme.secondary)
                    task?.stage == TaskStage.FAILED -> StatusChip("✗ " + stringResource(R.string.stage_failed), MaterialTheme.colorScheme.error)
                }
            }

            // 进行中的确定值进度条（发光尖端样式）
            if (active) {
                WavyBar(
                    progress = task?.progress ?: 0f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                )
                Spacer(Modifier.height(8.dp))
            }

            // 失败：原因 + 重试
            if (task?.stage == TaskStage.FAILED) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = task.message ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                }
            }

            // 完成：输出位置
            if (task?.stage == TaskStage.DONE && task.outputPath != null) {
                Text(
                    text = "${stringResource(R.string.output_in)} ${task.outputPath}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun StatusChip(text: String, color: Color) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = color,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

/** 封面缩略图：meta.cover 解码；无封面显示渐变占位。 */
@Composable
private fun CoverThumb(cover: ByteArray?) {
    val bitmap = remember(cover) {
        cover?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() }
    }
    val accent = MonetAccents.current()
    Box(
        modifier = Modifier
            .size(52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        accent.accentGlow.copy(alpha = 0.55f),
                        accent.accent.copy(alpha = 0.45f),
                    )
                )
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.size(52.dp),
                contentScale = ContentScale.Crop,
            )
        } else {
            Text("♪", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

private fun formatDuration(ms: Int): String {
    val totalSec = ms / 1000
    return "%d:%02d".format(totalSec / 60, totalSec % 60)
}
