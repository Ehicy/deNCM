package com.example.dencm.decrypt

/** 单文件任务状态机（M18：不再展示单曲进度，progress/StageWeights 已移除）。 */
enum class TaskStage { QUEUED, PREPARING, DECRYPTING, TRANSCODING, WRITING, DONE, FAILED }

data class TaskState(
    val stage: TaskStage,
    val message: String? = null,     // 失败原因
    val outputPath: String? = null,  // 完成后的输出位置
) {
    companion object {
        val QUEUED = TaskState(TaskStage.QUEUED)
    }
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
