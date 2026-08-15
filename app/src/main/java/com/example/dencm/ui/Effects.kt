package com.example.dencm.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 视觉修饰符库（M16 质感升级定稿）：
 * - softShadow / floatingShadow：多色低透明度柔和投影，制造卡片/按钮"浮在屏幕上"的层次感
 * - glassPanel：顶部高光渐变毛玻璃面板（用户定稿：**不做**边缘高亮描边，柔和过渡）
 * - bouncyClickable / bouncySpring：非线性弹簧 Q 弹按压（0.96 回弹，保留 MD3 波纹）
 * 颜色全部取自 MaterialTheme / MonetAccents，深浅色与壁纸取色自适应。
 */

/** 柔和投影（多色低透明度，层次感） */
fun Modifier.softShadow(elevation: Dp, shape: Shape, alpha: Float = 0.20f): Modifier =
    this.shadow(
        elevation = elevation,
        shape = shape,
        clip = false,
        ambientColor = Color.Black.copy(alpha = alpha * 0.55f),
        spotColor = Color.Black.copy(alpha = alpha),
    )

/** 悬浮投影：紧实深影 + 大面积柔影双层叠加 = 明显"浮在屏幕上" */
fun Modifier.floatingShadow(shape: Shape, spread: Dp = 20.dp, alpha: Float = 0.30f): Modifier =
    this.shadow(
        elevation = spread,
        shape = shape,
        clip = false,
        ambientColor = Color.Black.copy(alpha = alpha * 0.45f),
        spotColor = Color.Black.copy(alpha = alpha),
    ).shadow(
        elevation = 5.dp,
        shape = shape,
        clip = false,
        ambientColor = Color.Black.copy(alpha = 0.10f),
        spotColor = Color.Black.copy(alpha = 0.22f),
    )

/**
 * 毛玻璃面板（无描边版）：顶部高光渐变柔和过渡到半透明基底，
 * 配合悬浮投影产生通透感，不做生硬的边缘描边。
 */
fun Modifier.glassPanel(
    shape: Shape,
    base: Color,
    baseAlpha: Float = 0.80f,
    topSheen: Float = 0.18f,
): Modifier = this.background(
    Brush.verticalGradient(
        colors = listOf(
            Color.White.copy(alpha = topSheen),
            base.copy(alpha = baseAlpha),
        ),
    ),
    shape,
)

/**
 * Q 弹按压：按压时以弹簧动画缩到 0.96（MediumBouncy 回弹），
 * 保留 MD3 波纹指示。
 */
@Composable
fun Modifier.bouncyClickable(enabled: Boolean = true, onClick: () -> Unit): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "pressScale",
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }.clickable(
        interactionSource = interactionSource,
        indication = LocalIndication.current,
        enabled = enabled,
        onClick = onClick,
    )
}

/** Q 弹弹簧参数（供 enter/exit 过渡共用） */
fun bouncySpring(): SpringSpec<Float> = spring(
    dampingRatio = Spring.DampingRatioMediumBouncy,
    stiffness = Spring.StiffnessMediumLow,
)
