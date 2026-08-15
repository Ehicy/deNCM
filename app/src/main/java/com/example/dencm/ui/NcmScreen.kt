package com.example.dencm.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.dencm.R
import com.example.dencm.decrypt.DecryptViewModel
import com.example.dencm.decrypt.OutputFormat
import com.example.dencm.decrypt.Prefs
import com.example.dencm.decrypt.TaskStage
import com.example.dencm.decrypt.TaskState

/**
 * 主屏（唯一界面）布局：顶栏 → 玻璃控制区（选歌曲文件夹 / 输出格式 / 输出位置）→
 * 页签（NCM 转换 / 直接转移）→ 文件列表 → 底部栏（全选 / 总数 / 波浪总进度 + 详情 / 开始）。
 * 全部状态来自 DecryptViewModel，本层零业务逻辑。
 * 视觉语言（用户定稿）：毛玻璃+悬浮投影（面板无描边）、Monet 强调色（深色亮/浅色暗）、
 * 非线性弹簧动画（bouncySpring）、波浪"方便面"进度条（WavyBar）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NcmScreen(vm: DecryptViewModel) {
    val state by vm.ui.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val isDark = isSystemInDarkTheme()
    val accent = MonetAccents.current()

    LaunchedEffect(Unit) {
        vm.events.collect { snackbarHostState.showSnackbar(it) }
    }

    var showOutputDialog by remember { mutableStateOf(false) }

    // SAF：源文件夹选择器
    val sourcePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        uri?.let { vm.loadFolder(it) }
    }
    // SAF：自定义输出目录选择器
    val outputPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        uri?.let { vm.setOutputTree(it) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = state.sourceName.ifEmpty { stringResource(R.string.empty_title) },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    if (state.sourceUri != null) {
                        TextButton(onClick = { state.sourceUri?.let { vm.loadFolder(it) } }, enabled = !state.isRunning && !state.scanning) {
                            Text(stringResource(R.string.rescan_folder))
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            val currentList = if (state.tab == 0) state.files else state.others
            val currentBlocked = if (state.tab == 0) state.generatedKeys else state.generatedOtherKeys
            val selectedInTab = state.selected.filter { k -> currentList.any { it.uri.toString() == k } }
            BottomBar(
                selectedCount = selectedInTab.size,
                allSelected = currentList.isNotEmpty() && currentList.all { it.uri.toString() in state.selected || it.uri.toString() in currentBlocked },
                doneCount = state.doneCount,
                totalCount = state.tasks.size,
                overallProgress = state.overallProgress,
                activeTasks = currentList.mapNotNull { f ->
                    val st = state.tasks[f.uri.toString()] ?: return@mapNotNull null
                    if (st.stage == TaskStage.DONE || st.stage == TaskStage.FAILED) null
                    else f.name to st
                },
                isRunning = state.isRunning,
                startLabel = if (state.tab == 0) stringResource(R.string.start_convert) else stringResource(R.string.start_transfer),
                onSelectAll = vm::selectAll,
                onClearAll = vm::clearSelection,
                onStart = vm::start,
            )
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
        ) {
            // 控制区（玻璃拟态：顶部高光渐变 + 双层悬浮投影，无描边）
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = Color.Transparent,
                modifier = Modifier
                    .fillMaxWidth()
                    .floatingShadow(MaterialTheme.shapes.extraLarge, spread = 20.dp, alpha = 0.24f)
                    .glassPanel(
                        shape = MaterialTheme.shapes.extraLarge,
                        base = MaterialTheme.colorScheme.surfaceContainerHigh,
                        baseAlpha = 0.82f,
                        topSheen = 0.16f,
                    ),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = Color.Transparent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .floatingShadow(MaterialTheme.shapes.large, spread = 16.dp, alpha = 0.28f)
                            .glassPanel(
                                shape = MaterialTheme.shapes.large,
                                base = accent.accent,
                                baseAlpha = 0.92f,
                                topSheen = 0.22f,
                            )
                            .bouncyClickable(enabled = !state.isRunning) { sourcePicker.launch(null) },
                    ) {
                        // 主按钮：未选文件夹="选择文件夹"；已选后="选择歌曲文件夹"（可随时换文件夹重扫）
                        Text(
                            text = if (state.sourceUri == null) stringResource(R.string.choose_folder)
                            else stringResource(R.string.choose_songs_folder),
                            style = MaterialTheme.typography.labelLarge,
                            color = accent.onAccent,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 13.dp),
                        )
                    }
                    Spacer(Modifier.height(12.dp))

                    // 格式选择
                    Text(stringResource(R.string.format_label), style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(8.dp))
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        listOf(OutputFormat.FLAC, OutputFormat.WAV, OutputFormat.MP3, OutputFormat.ORIGINAL)
                            .forEachIndexed { index, format ->
                                SegmentedButton(
                                    selected = state.format == format,
                                    onClick = { vm.setFormat(format) },
                                    enabled = !state.isRunning,
                                    shape = SegmentedButtonDefaults.itemShape(index = index, count = 4),
                                    colors = SegmentedButtonDefaults.colors(
                                        activeContainerColor = accent.accent,
                                        activeContentColor = accent.onAccent,
                                        inactiveContainerColor = Color.Transparent,
                                        inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    ),
                                ) {
                                    Text(if (format == OutputFormat.ORIGINAL) stringResource(R.string.format_original) else format.name)
                                }
                            }
                    }
                    Spacer(Modifier.height(12.dp))

                    // 输出位置（玻璃胶囊）
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.output_label), style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.width(12.dp))
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color.Transparent,
                            modifier = Modifier
                                .floatingShadow(RoundedCornerShape(50), spread = 8.dp, alpha = 0.20f)
                                .glassPanel(
                                    shape = RoundedCornerShape(50),
                                    base = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    baseAlpha = 0.72f,
                                    topSheen = 0.12f,
                                )
                                .bouncyClickable(enabled = !state.isRunning) { showOutputDialog = true },
                        ) {
                            Text(
                                text = "${state.outputDisplay} ▾",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // 页签：NCM 转换 / 直接转移
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = state.tab == 0,
                    onClick = { vm.setTab(0) },
                    enabled = !state.isRunning,
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = accent.accent,
                        activeContentColor = accent.onAccent,
                        inactiveContainerColor = Color.Transparent,
                        inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                ) { Text(stringResource(R.string.tab_ncm)) }
                SegmentedButton(
                    selected = state.tab == 1,
                    onClick = { vm.setTab(1) },
                    enabled = !state.isRunning,
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = accent.accent,
                        activeContentColor = accent.onAccent,
                        inactiveContainerColor = Color.Transparent,
                        inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                ) { Text(stringResource(R.string.tab_transfer)) }
            }
            Spacer(Modifier.height(8.dp))

            val list = if (state.tab == 0) state.files else state.others
            val blocked = if (state.tab == 0) state.generatedKeys else state.generatedOtherKeys

            // 列表 / 空态
            when {
                state.scanning -> CenteredBox {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text(stringResource(R.string.scanning), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                state.sourceUri == null -> CenteredBox {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("♪", style = MaterialTheme.typography.displayLarge, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(16.dp))
                        Text(stringResource(R.string.empty_title), style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.empty_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                list.isEmpty() -> CenteredBox {
                    Text(
                        if (state.tab == 0) stringResource(R.string.no_ncm) else stringResource(R.string.no_others),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(list, key = { it.uri.toString() }) { file ->
                        FileCard(
                            file = file,
                            selected = file.uri.toString() in state.selected,
                            generated = file.uri.toString() in blocked,
                            task = state.tasks[file.uri.toString()],
                            enabled = !state.isRunning,
                            subtitle = if (state.tab == 1) formatSize(file.size) else null,
                            onToggle = { vm.toggleSelect(file.uri.toString()) },
                            onRetry = { vm.retry(file.uri.toString()) },
                            modifier = Modifier.animateItem(
                                fadeInSpec = spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessMediumLow,
                                ),
                                placementSpec = spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessMediumLow,
                                ),
                                fadeOutSpec = tween(90),
                            ),
                        )
                    }
                    item { Spacer(Modifier.height(72.dp)) }
                }
            }
        }
    }

    if (showOutputDialog) {
        OutputDirPicker(
            currentMode = state.outputMode,
            currentTreeName = state.outputDisplay,
            onPickMode = { mode ->
                if (mode == Prefs.OUTPUT_MODE_TREE) {
                    showOutputDialog = false
                    outputPicker.launch(null)
                } else {
                    vm.setOutputMode(mode)
                    showOutputDialog = false
                }
            },
            onDismiss = { showOutputDialog = false },
        )
    }
}

@Composable
private fun CenteredBox(content: @Composable () -> Unit) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}

private fun formatSize(size: Long): String = when {
    size <= 0 -> ""
    size < 1024 -> "${size}B"
    size < 1024 * 1024 -> String.format("%.1fKB", size / 1024.0)
    else -> String.format("%.1fMB", size / 1024.0 / 1024.0)
}

@Composable
private fun BottomBar(
    selectedCount: Int,
    allSelected: Boolean,
    doneCount: Int,
    totalCount: Int,
    overallProgress: Float,
    activeTasks: List<Pair<String, TaskState>>,
    isRunning: Boolean,
    startLabel: String,
    onSelectAll: () -> Unit,
    onClearAll: () -> Unit,
    onStart: () -> Unit,
) {
    var showDetail by remember { mutableStateOf(false) }
    val accent = MonetAccents.current()
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f),
        modifier = Modifier.floatingShadow(
            androidx.compose.foundation.shape.RoundedCornerShape(24.dp, 24.dp, 0.dp, 0.dp),
            spread = 18.dp,
            alpha = 0.22f,
        ),
    ) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // 常驻总进度 + 可折叠详情（有任务时显示）
            if (totalCount > 0) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = activeTasks.isNotEmpty()) { showDetail = !showDetail },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.progress_summary, doneCount, totalCount, (overallProgress * 100).toInt()),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        if (activeTasks.isNotEmpty()) {
                            Text(
                                text = stringResource(R.string.detail_toggle) + if (showDetail) " ▴" else " ▾",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    WavyBar(progress = overallProgress, modifier = Modifier.fillMaxWidth())

                    AnimatedVisibility(
                        visible = showDetail && activeTasks.isNotEmpty(),
                        enter = expandVertically(
                            spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMediumLow,
                            )
                        ) + fadeIn(bouncySpring()),
                        exit = shrinkVertically(
                            spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMediumLow,
                            )
                        ) + fadeOut(),
                    ) {
                        Column(
                            modifier = Modifier
                                .padding(top = 10.dp)
                                .verticalScroll(rememberScrollState())
                                .heightIn(max = 220.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            activeTasks.forEach { (name, st) ->
                                DetailProgressRow(name = name, state = st)
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = { if (allSelected) onClearAll() else onSelectAll() },
                    enabled = !isRunning && (allSelected || selectedCount > 0),
                ) {
                    Text(stringResource(if (allSelected) R.string.clear_all else R.string.select_all))
                }
                Text(
                    text = stringResource(R.string.selected_count, selectedCount),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (isRunning && totalCount > 0) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.converting, doneCount, totalCount),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(12.dp))
                }
                ExtendedFloatingActionButton(
                    onClick = onStart,
                    containerColor = accent.accent,
                    contentColor = accent.onAccent,
                ) {
                    Text(
                        if (isRunning) stringResource(R.string.converting, doneCount, totalCount)
                        else startLabel,
                    )
                }
            }
        }
    }
}

/** 详情面板中的单行：文件名 + 阶段 + 百分比 + 单条进度。 */
@Composable
private fun DetailProgressRow(name: String, state: TaskState) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = name,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stageLabel(state.stage),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "${((state.progress ?: 0f) * 100).toInt()}%",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(4.dp))
        WavyBar(progress = state.progress ?: 0f, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
internal fun stageLabel(stage: TaskStage): String = when (stage) {
    TaskStage.QUEUED -> stringResource(R.string.stage_queued)
    TaskStage.PREPARING -> stringResource(R.string.stage_preparing)
    TaskStage.DECRYPTING -> stringResource(R.string.stage_decrypting)
    TaskStage.TRANSCODING -> stringResource(R.string.stage_transcoding)
    TaskStage.WRITING -> stringResource(R.string.stage_writing)
    TaskStage.DONE -> stringResource(R.string.stage_done)
    TaskStage.FAILED -> stringResource(R.string.stage_failed)
}
