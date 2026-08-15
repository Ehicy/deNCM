package com.example.dencm.decrypt

/** 单文件任务状态机。 */
enum class TaskStage { QUEUED, PREPARING, DECRYPTING, TRANSCODING, WRITING, DONE, FAILED }

data class TaskState(
    val stage: TaskStage,
    val message: String? = null,     // 失败原因 / 输出位置
    val outputPath: String? = null,
    val progress: Float? = null,     // 0..1 单文件阶段加权进度；null=尚未开始
) {
    companion object {
        val QUEUED = TaskState(TaskStage.QUEUED)
    }
}

/** 单文件总进度的阶段权重（见 docs/plan-m7-progress.md）：准备 0–5%、解密 5–45%、转码 45–95%、写入 95%。 */
object StageWeights {
    const val PREPARING = 0.02f
    const val DECRYPT_START = 0.05f
    const val DECRYPT_END = 0.45f
    const val TRANSCODE_START = 0.45f
    const val TRANSCODE_END = 0.95f
    const val WRITING = 0.95f
}

/** 错误码 → 中文消息。 */
object ErrorMessages {
    fun of(code: Int): String = when (code) {
        0 -> "成功"
        -1 -> "参数错误"
        -3 -> "不是有效的 NCM 文件"
        -4 -> "原生层异常"
        -5 -> "未知异常"
        -10 -> "解码器初始化失败"
        -11 -> "解码失败"
        -12 -> "编码失败"
        -13 -> "文件读写失败"
        -14 -> "标签写入失败"
        -15 -> "无法识别的音频格式"
        -16 -> "解码器无输出"
        1 -> "lib 返回错误"
        else -> "未知错误($code)"
    }
}
