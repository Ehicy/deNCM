package com.example.dencm.ui.theme

import androidx.compose.ui.graphics.Color

// 模板降级配色：仅当设备 < Android 12 或关闭动态取色时使用。
// Android 12+ 实际颜色由壁纸动态取色决定（见 Theme.kt），强调色统一走 ui/MonetAccents.kt。
val Purple80 = Color(0xFFD0BCFF)
val PurpleGrey80 = Color(0xFFCCC2DC)
val Pink80 = Color(0xFFEFB8C8)

val Purple40 = Color(0xFF6650a4)
val PurpleGrey40 = Color(0xFF625b71)
val Pink40 = Color(0xFF7D5260)