package com.example.dencm.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.isSystemInDarkTheme

/**
 * 莫奈强调色：深色模式取"亮"的主题色、浅色模式取"暗"的主题色，
 * 供按钮/分段选中泛光/进度条/发光尖端等强调元素统一取用。
 * 全部由壁纸取色（dynamicColorScheme）派生，随壁纸变化。
 */
@Stable
data class MonetAccents(
    /** 主强调色（深色=亮、浅色=暗） */
    val accent: Color,
    /** 次强调/辉光色（同色系稍偏移，用于渐变与光晕） */
    val accentGlow: Color,
    /** 中亮（onAccent 背景上的内容色） */
    val onAccent: Color,
) {
    companion object {
        @Composable
        fun current(): MonetAccents {
            val scheme = androidx.compose.material3.MaterialTheme.colorScheme
            val isDark = isSystemInDarkTheme()
            return remember(isDark, scheme.primary, scheme.inversePrimary, scheme.tertiary) {
                if (isDark) {
                    // 深色：取亮色（inversePrimary 是动态亮色；primary 作明亮辉光）
                    MonetAccents(
                        accent = scheme.inversePrimary,
                        accentGlow = scheme.primary,
                        onAccent = scheme.onPrimaryContainer,
                    )
                } else {
                    // 浅色：取暗色（primary 饱和；tertiary 作辉光渐变）
                    MonetAccents(
                        accent = scheme.primary,
                        accentGlow = scheme.tertiary,
                        onAccent = scheme.onPrimary,
                    )
                }
            }
        }
    }
}
