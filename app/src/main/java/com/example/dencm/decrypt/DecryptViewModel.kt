package com.example.dencm.decrypt

import android.net.Uri
import android.os.Process
import androidx.lifecycle.AndroidViewModel
import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicInteger

/**
 * 状态中枢 + 任务编排。
 * 线程模型（用户定稿）：转换时一首歌一个线程，
 * 池大小 = min(勾选数, Runtime.getRuntime().availableProcessors()) —— 上限物理核心数。
 * 状态只经 StateFlow.update 更新（worker 线程直写安全），UI（M5）只消费。
 */
class DecryptViewModel(application: Application) : AndroidViewModel(application) {

    data class UiState(
        val sourceUri: Uri? = null,
        val sourceName: String = "",
        val files: List<NcmFile> = emptyList(),
        /** 直接转移列表（非 ncm 音频） */
        val others: List<NcmFile> = emptyList(),
        val selected: Set<String> = emptySet(),                 // uri.toString()
        val tasks: Map<String, TaskState> = emptyMap(),         // uri.toString() -> state
        val outputMode: Int = Prefs.OUTPUT_MODE_MEDIA,
        val outputTreeUri: Uri? = null,
        val outputDisplay: String = "",
        val format: OutputFormat = OutputFormat.FLAC,
        val isRunning: Boolean = false,
        val scanning: Boolean = false,
        /** 目标输出目录中已存在生成物的文件（uri 键）→ 标红禁选 */
        val generatedKeys: Set<String> = emptySet(),
        /** 已转移文件（uri 键）→ 标红禁选 */
        val generatedOtherKeys: Set<String> = emptySet(),
        /** 当前页签：0=NCM 转换 1=直接转移 */
        val tab: Int = 0,
    ) {
        val doneCount: Int get() = tasks.values.count { it.stage == TaskStage.DONE }
        val failedCount: Int get() = tasks.values.count { it.stage == TaskStage.FAILED }
        val finishedCount: Int get() = doneCount + failedCount

        /** 总进度：所有已开始任务的进度均值（0..1）。 */
        val overallProgress: Float
            get() {
                val started = tasks.values.mapNotNull { it.progress }
                return if (started.isEmpty()) 0f else started.sum() / started.size
            }
    }

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 32)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var pool: ExecutorService? = null
    private val activeCount = AtomicInteger(0)
    private var runTotal = 0

    init {
        val ctx = getApplication<Application>()
        val srcUri = Prefs.getSourceTreeUri(ctx)
        val outTree = Prefs.getOutputTreeUri(ctx)
        _ui.value = UiState(
            sourceUri = srcUri,
            sourceName = srcUri?.let { OutputSaver.displayTreeName(ctx, it) }.orEmpty(),
            outputMode = Prefs.getOutputMode(ctx),
            outputTreeUri = outTree,
            outputDisplay = computeOutputDisplay(ctx, Prefs.getOutputMode(ctx), outTree),
            format = Prefs.getTargetFormat(ctx),
        )
        srcUri?.let { loadFolder(it) }
    }

    // ------------------------------------------------------------------ 文件夹

    fun loadFolder(uri: Uri) {
        if (_ui.value.isRunning) return
        val ctx = getApplication<Application>()
        Prefs.persistTreePermission(ctx, uri)
        Prefs.setSourceTreeUri(ctx, uri)
        _ui.update { it.copy(sourceUri = uri, sourceName = OutputSaver.displayTreeName(ctx, uri), files = emptyList(), selected = emptySet(), tasks = emptyMap(), scanning = true) }
        scope.launch(Dispatchers.IO) {
            val scanned = runCatching { NcmScanner.scan(ctx, uri) }.getOrElse {
                _ui.update { s -> s.copy(scanning = false) }
                _events.tryEmit("读取文件夹失败，请确认已授权")
                return@launch
            }
            _ui.update { it.copy(files = scanned.ncm, others = scanned.others, scanning = false) }
            // 后台补元数据（4 并发，列表即时可用）
            fillMeta(scanned.ncm)
            recomputeGenerated()
        }
    }

    /** 切换页签并清空选择。 */
    fun setTab(tab: Int) {
        if (_ui.value.isRunning) return
        _ui.update { it.copy(tab = tab, selected = emptySet()) }
    }

    /** 回测：目标输出目录中已存在生成物的文件集合。 */
    private fun candidateNames(file: NcmFile, format: OutputFormat): List<String> = when (format) {
        OutputFormat.FLAC -> listOf("${file.baseName}.flac")
        OutputFormat.WAV -> listOf("${file.baseName}.wav")
        OutputFormat.MP3 -> listOf("${file.baseName}.mp3")
        OutputFormat.ORIGINAL -> when (file.meta?.format?.lowercase()) {
            "flac" -> listOf("${file.baseName}.flac")
            "mp3" -> listOf("${file.baseName}.mp3")
            else -> listOf("${file.baseName}.flac", "${file.baseName}.mp3") // 元数据未知时查两个候选
        }
    }

    private fun recomputeGenerated() {
        val s = _ui.value
        if (s.files.isEmpty() && s.others.isEmpty()) {
            _ui.update { it.copy(generatedKeys = emptySet(), generatedOtherKeys = emptySet()) }
            return
        }
        val ctx = getApplication<Application>()
        val format = s.format
        val target = currentTarget()
        val ncmFiles = s.files
        val otherFiles = s.others
        scope.launch(Dispatchers.IO) {
            val existing = runCatching { OutputSaver.existingNames(ctx, target) }.getOrElse { emptySet() }
            val keys = ncmFiles
                .filter { f -> candidateNames(f, format).any { it in existing } }
                .map { it.uri.toString() }
                .toSet()
            val otherKeys = otherFiles
                .filter { f -> f.name in existing }
                .map { it.uri.toString() }
                .toSet()
            _ui.update { it.copy(generatedKeys = keys, generatedOtherKeys = otherKeys) }
        }
    }

    /** 懒加载元数据：2MB 头部拷贝 → readMeta → 回填列表。 */
    private fun fillMeta(files: List<NcmFile>) {
        val ctx = getApplication<Application>()
        val metaDir = File(ctx.cacheDir, "ncm/meta").apply { mkdirs() }
        scope.launch(Dispatchers.IO.limitedParallelism(4)) {
            for (file in files) {
                if (file.meta != null) continue
                val meta = NcmScanner.readMetaFromHead(ctx, file.uri, file.size, metaDir)
                _ui.update { s ->
                    s.copy(files = s.files.map { if (it.uri.toString() == file.uri.toString()) it.copy(meta = meta) else it })
                }
            }
            // 元数据补齐后重算（ORIGINAL 格式的命名依赖 meta）
            recomputeGenerated()
        }
    }

    // ------------------------------------------------------------------ 选择

    fun toggleSelect(key: String) {
        if (_ui.value.isRunning) return
        if (key in _ui.value.generatedKeys || key in _ui.value.generatedOtherKeys) return // 已生成/已转移：禁止勾选
        _ui.update { s ->
            s.copy(selected = if (key in s.selected) s.selected - key else s.selected + key)
        }
    }

    fun selectAll() {
        if (_ui.value.isRunning) return
        _ui.update { s ->
            val list = if (s.tab == 0) s.files else s.others
            val blocked = if (s.tab == 0) s.generatedKeys else s.generatedOtherKeys
            s.copy(selected = list.map { it.uri.toString() }.filter { it !in blocked }.toSet())
        }
    }

    fun clearSelection() {
        if (_ui.value.isRunning) return
        _ui.update { it.copy(selected = emptySet()) }
    }

    // ------------------------------------------------------------------ 输出设置

    fun setOutputMode(mode: Int) {
        if (_ui.value.isRunning) return
        val ctx = getApplication<Application>()
        Prefs.setOutputMode(ctx, mode)
        _ui.update { it.copy(outputMode = mode, outputDisplay = computeOutputDisplay(ctx, mode, it.outputTreeUri)) }
        recomputeGenerated()
    }

    fun setOutputTree(uri: Uri) {
        if (_ui.value.isRunning) return
        val ctx = getApplication<Application>()
        Prefs.persistTreePermission(ctx, uri)
        Prefs.setOutputTreeUri(ctx, uri)
        // 选择自定义目录时必须同步切到"自定义目录"模式（否则实际仍写源文件夹）
        Prefs.setOutputMode(ctx, Prefs.OUTPUT_MODE_TREE)
        _ui.update { it.copy(outputTreeUri = uri, outputMode = Prefs.OUTPUT_MODE_TREE, outputDisplay = computeOutputDisplay(ctx, Prefs.OUTPUT_MODE_TREE, uri)) }
        recomputeGenerated()
    }

    fun setFormat(format: OutputFormat) {
        if (_ui.value.isRunning) return
        Prefs.setTargetFormat(getApplication(), format)
        _ui.update { it.copy(format = format) }
        recomputeGenerated()
    }

    private fun computeOutputDisplay(ctx: android.content.Context, mode: Int, treeUri: Uri?): String = when (mode) {
        Prefs.OUTPUT_MODE_SOURCE -> "源文件夹"
        Prefs.OUTPUT_MODE_TREE -> treeUri?.let { OutputSaver.displayTreeName(ctx, it) } ?: "自定义目录"
        else -> "下载/Music"
    }

    private fun currentTarget(): OutputTarget = when (_ui.value.outputMode) {
        Prefs.OUTPUT_MODE_SOURCE -> _ui.value.sourceUri?.let { OutputTarget.Tree(it) } ?: OutputTarget.MediaStoreMusic
        Prefs.OUTPUT_MODE_TREE -> _ui.value.outputTreeUri?.let { OutputTarget.Tree(it) } ?: OutputTarget.MediaStoreMusic
        else -> OutputTarget.MediaStoreMusic
    }

    // ------------------------------------------------------------------ 转换

    fun start() {
        val state = _ui.value
        if (state.isRunning) return
        if (state.scanning) return
        val list = if (state.tab == 0) state.files else state.others
        val blocked = if (state.tab == 0) state.generatedKeys else state.generatedOtherKeys
        val chosen = list.filter {
            it.uri.toString() in state.selected && it.uri.toString() !in blocked
        }
        if (chosen.isEmpty()) {
            _events.tryEmit("请先勾选要处理的歌曲")
            return
        }
        val cores = Runtime.getRuntime().availableProcessors()
        val size = minOf(chosen.size, cores)
        val executor = Executors.newFixedThreadPool(size, ThreadFactory { r ->
            Thread(r, "ncm-worker").apply { priority = Process.THREAD_PRIORITY_BACKGROUND }
        })
        pool = executor

        runTotal = chosen.size
        activeCount.set(0) // 每批次清零（否则第二批数量更少时会提前判"完成"）
        val target = currentTarget()
        val fmt = state.format
        val isTransfer = state.tab == 1
        _ui.update {
            it.copy(
                isRunning = true,
                tasks = chosen.associate { f -> f.uri.toString() to TaskState.QUEUED },
            )
        }
        chosen.forEach { file ->
            val key = file.uri.toString()
            executor.submit {
                if (isTransfer) runCopyTask(file, target) else runTask(file, target, fmt)
                val left = activeCount.incrementAndGet()
                if (left >= runTotal) {
                    scope.launch(Dispatchers.Main.immediate) { onRunFinished() }
                }
            }
        }
    }

    private fun onRunFinished() {
        val s = _ui.value
        val msg = buildString {
            append("完成 ${s.doneCount}/${runTotal}")
            if (s.failedCount > 0) append("，失败 ${s.failedCount} 首（可在列表点重试）")
        }
        _ui.update { it.copy(isRunning = false) }
        _events.tryEmit(msg)
    }

    fun retry(key: String) {
        if (_ui.value.isRunning) return
        val ncmFile = _ui.value.files.find { it.uri.toString() == key }
        val otherFile = _ui.value.others.find { it.uri.toString() == key }
        val file = ncmFile ?: otherFile ?: return
        val executor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "ncm-retry").apply { priority = Process.THREAD_PRIORITY_BACKGROUND }
        }
        val target = currentTarget()
        val fmt = _ui.value.format
        _ui.update { s -> s.copy(tasks = s.tasks + (key to TaskState.QUEUED)) }
        executor.submit {
            if (ncmFile != null) runTask(ncmFile, target, fmt) else runCopyTask(otherFile!!, target)
            scope.launch(Dispatchers.Main.immediate) {
                val done = _ui.value.tasks[key]
                _events.tryEmit(
                    if (done?.stage == TaskStage.DONE) "重试成功" else "重试失败：${done?.message ?: "未知"}"
                )
            }
        }
        executor.shutdown()
    }

    /** 直接转移（非 ncm 音频）：拷贝 → 直写输出目录。无原生参与。 */
    private fun runCopyTask(file: NcmFile, target: OutputTarget) {
        val key = file.uri.toString()
        val dir = TempFiles.taskDir(getApplication(), "xfer_" + key.hashCode().toUInt().toString(16))
        fun update(stage: TaskStage, msg: String? = null, out: String? = null, progress: Float? = null) {
            _ui.update { s -> s.copy(tasks = s.tasks + (key to TaskState(stage, msg, out, progress))) }
        }
        try {
            update(TaskStage.PREPARING, progress = StageWeights.PREPARING)
            val src = File(dir, file.name)
            if (!TempFiles.copyFromUri(getApplication(), file.uri, src, file.size)) {
                throw IOException("读取源文件失败(已拷贝 ${src.length()}B / 应 ${file.size}B)")
            }
            update(TaskStage.WRITING, progress = StageWeights.WRITING)
            val ext = file.name.substringAfterLast('.', "").lowercase()
            val savedPath = OutputSaver.save(getApplication(), src, target, file.name, OutputSaver.mimeFor(ext))
            update(TaskStage.DONE, out = savedPath, progress = 1f)
            _ui.update { s -> s.copy(generatedOtherKeys = s.generatedOtherKeys + key) }
        } catch (e: Exception) {
            update(TaskStage.FAILED, msg = e.message ?: "失败")
        } finally {
            TempFiles.cleanupTaskDir(dir)
        }
    }

    /** 单文件完整链路（worker 线程）。 */
    private fun runTask(file: NcmFile, target: OutputTarget, format: OutputFormat) {
        val key = file.uri.toString()
        val dir = TempFiles.taskDir(getApplication(), key.hashCode().toUInt().toString(16))
        fun update(stage: TaskStage, msg: String? = null, out: String? = null, progress: Float? = null) {
            _ui.update { s -> s.copy(tasks = s.tasks + (key to TaskState(stage, msg, out, progress))) }
        }
        try {
            update(TaskStage.PREPARING, progress = StageWeights.PREPARING)
            // 用原文件名做缓存名：lib 的 Dump 按"输入文件名换扩展名"命名产物，
            // findDecrypted 才能按原名找到（保持原名语义也一致）
            val src = File(dir, file.name)
            if (!TempFiles.copyFromUri(getApplication(), file.uri, src, file.size)) {
                throw IOException("读取源文件失败(已拷贝 ${src.length()}B / 应 ${file.size}B)")
            }
            // 全量文件上读元数据（精确，含封面）
            val meta = NativeBridge.readMeta(src.absolutePath)

            update(TaskStage.DECRYPTING, progress = StageWeights.DECRYPT_START)
            val decryptSpan = StageWeights.DECRYPT_END - StageWeights.DECRYPT_START
            val rc = NativeBridge.decrypt(src.absolutePath, dir.absolutePath) { f ->
                update(TaskStage.DECRYPTING, progress = StageWeights.DECRYPT_START + f * decryptSpan)
            }
            if (rc != 0) throw IOException("解密失败(${ErrorMessages.of(rc)}) 源=${src.length()}B")
            val decrypted = findDecrypted(dir, file.baseName)
                ?: throw IOException("解密产物缺失")

            update(TaskStage.TRANSCODING, progress = StageWeights.TRANSCODE_START)
            val transcodeSpan = StageWeights.TRANSCODE_END - StageWeights.TRANSCODE_START
            val outFile = File(dir, "converted")
            val rc2 = NativeBridge.convert(
                input = decrypted.absolutePath,
                output = outFile.absolutePath,
                target = format.code,
                title = meta?.title.orEmpty(),
                artist = meta?.artist.orEmpty(),
                album = meta?.album.orEmpty(),
                cover = meta?.cover,
                callback = { f ->
                    update(TaskStage.TRANSCODING, progress = StageWeights.TRANSCODE_START + f * transcodeSpan)
                },
            )
            if (rc2 != 0) throw IOException(ErrorMessages.of(rc2))

            update(TaskStage.WRITING, progress = StageWeights.WRITING)
            val ext = outputExt(format, meta)
            val fileName = "${file.baseName}.$ext"
            val savedPath = runCatching {
                OutputSaver.save(getApplication(), outFile, target, fileName, OutputSaver.mimeFor(ext))
            }.getOrElse { e ->
                // 授权失效时自动降级默认目录，避免整批失败
                if (target is OutputTarget.Tree) {
                    OutputSaver.save(getApplication(), outFile, OutputTarget.MediaStoreMusic, fileName, OutputSaver.mimeFor(ext))
                } else {
                    throw e
                }
            }
            update(TaskStage.DONE, out = savedPath, progress = 1f)
            // 生成成功：立即标记为已生成（回测集合增量更新，防重复转换）
            _ui.update { s -> s.copy(generatedKeys = s.generatedKeys + key) }
        } catch (e: Exception) {
            update(TaskStage.FAILED, msg = e.message ?: "失败")
        } finally {
            TempFiles.cleanupTaskDir(dir)
        }
    }

    private fun outputExt(format: OutputFormat, meta: NcmMeta?): String = when (format) {
        OutputFormat.FLAC -> "flac"
        OutputFormat.WAV -> "wav"
        OutputFormat.MP3 -> "mp3"
        OutputFormat.ORIGINAL -> when (meta?.format?.lowercase()) {
            "flac" -> "flac"
            else -> "mp3"
        }
    }

    /** lib 以"目录"方式输出：产物名为 源名.mp3/flac，按两个候选找。 */
    private fun findDecrypted(dir: File, baseName: String): File? {
        val mp3 = File(dir, "$baseName.mp3")
        if (mp3.exists()) return mp3
        val flac = File(dir, "$baseName.flac")
        if (flac.exists()) return flac
        return null
    }

    override fun onCleared() {
        pool?.shutdownNow()
        super.onCleared()
    }
}
