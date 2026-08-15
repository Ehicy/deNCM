package com.example.dencm.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.dencm.R
import com.example.dencm.decrypt.Prefs

/** 输出位置三选一对话框：下载/Music · 源文件夹 · 自定义目录（自定义触发 SAF 选择器）。 */
@Composable
fun OutputDirPicker(
    currentMode: Int,
    currentTreeName: String,
    onPickMode: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dialog_output_title)) },
        text = {
            Column {
                RowOption(
                    selected = currentMode == Prefs.OUTPUT_MODE_MEDIA,
                    label = stringResource(R.string.output_media),
                    onClick = { onPickMode(Prefs.OUTPUT_MODE_MEDIA) },
                )
                Spacer(Modifier.height(4.dp))
                RowOption(
                    selected = currentMode == Prefs.OUTPUT_MODE_SOURCE,
                    label = stringResource(R.string.output_source),
                    onClick = { onPickMode(Prefs.OUTPUT_MODE_SOURCE) },
                )
                Spacer(Modifier.height(4.dp))
                RowOption(
                    selected = currentMode == Prefs.OUTPUT_MODE_TREE,
                    label = if (currentMode == Prefs.OUTPUT_MODE_TREE && currentTreeName.isNotBlank())
                        currentTreeName else stringResource(R.string.output_custom),
                    onClick = { onPickMode(Prefs.OUTPUT_MODE_TREE) },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun RowOption(selected: Boolean, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
