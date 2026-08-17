package com.example.dencm.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

/**
 * 波浪"方便面/毛毛虫"进度条 v2：
 * - 细步进正弦采样 + 圆头描边（消除毛刺）
 * - 填充段主题色水平渐变 + 底部柔和辉光层
 * - 尖端圆头光晕
 * - 爬行相位动画（振幅 2dp、波长 26dp，柔和）
 */
@Composable
fun WavyBar(
    progress: Float,
    modifier: Modifier = Modifier,
    fillColor: Color? = null,
    glowColor: Color? = null,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
) {
    val accent = MonetAccents.current()
    val fill = fillColor ?: accent.accent
    val glow = glowColor ?: accent.accentGlow
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = bouncySpring(),
        label = "wavyProgress",
    )

    // 波浪爬行只在 0 < 进度 < 100 时动画：0/100 时静止，省动画资源也不"干扭"
    val crawling = animatedProgress > 0f && animatedProgress < 1f
    val phase = if (crawling) {
        val transition = rememberInfiniteTransition(label = "wavy")
        val ph by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart),
            label = "wavyPhase",
        )
        ph
    } else {
        0f
    }

    Canvas(modifier = modifier.fillMaxWidth().height(12.dp)) {
        val w = size.width
        val h = size.height
        val baseY = h / 2f
        val ampPx = 2.0f * density
        val wavePx = 26f * density
        val p = animatedProgress
        val fillX = w * p
        val tau = (2.0 * PI).toFloat()
        val strokeW = 5f * density

        fun sinePath(xStart: Float, xEnd: Float): Path {
            val path = Path()
            val steps = maxOf(8, ((xEnd - xStart) / (wavePx / 14f)).toInt())
            for (i in 0..steps) {
                val x = xStart + (xEnd - xStart) * i / steps
                val y = baseY + ampPx * sin(phase + x / wavePx * tau)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            return path
        }

        // 轨道（浅色细线）
        if (fillX < w) {
            drawPath(sinePath(fillX, w), color = trackColor, style = Stroke(width = strokeW * 0.8f, cap = StrokeCap.Round))
        }

        if (fillX > 0f) {
            // 辉光底层
            drawPath(
                sinePath(0f, fillX),
                color = glow.copy(alpha = 0.30f),
                style = Stroke(width = strokeW * 2.2f, cap = StrokeCap.Round),
            )
            // 渐变主体
            drawPath(
                sinePath(0f, fillX),
                brush = Brush.horizontalGradient(
                    colors = listOf(fill.copy(alpha = 0.85f), fill, glow),
                    startX = 0f,
                    endX = fillX.coerceAtLeast(wavePx),
                ),
                style = Stroke(width = strokeW, cap = StrokeCap.Round),
            )
            // 尖端光晕 + 圆头
            val tipX = fillX.coerceIn(0f, w)
            val tipY = baseY + ampPx * sin(phase + tipX / wavePx * tau)
            val tip = Offset(tipX, tipY)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(glow.copy(alpha = 0.55f), glow.copy(alpha = 0f)),
                    center = tip,
                    radius = strokeW * 2.6f,
                ),
                radius = strokeW * 2.6f,
                center = tip,
            )
            drawCircle(color = fill, radius = strokeW * 0.75f, center = tip)
            drawCircle(color = Color.White.copy(alpha = 0.8f), radius = strokeW * 0.32f, center = tip)
        }
    }
}
