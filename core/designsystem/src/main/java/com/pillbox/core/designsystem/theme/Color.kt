package com.pillbox.core.designsystem.theme

import androidx.compose.ui.graphics.Color

/**
 * PILLBOX 配色。
 *
 * 方向：浅色背景 + 暖色服药强调色。
 * 颜色只用于辅助识别，状态区分同时依赖文字与形状。
 */
object PillboxColor {

    /** 页面底色：极浅暖灰。 */
    val Background = Color(0xFFFDF8F4)

    /** 卡片底色：近白。 */
    val Surface = Color(0xFFFFFFFF)

    /** 卡片描边。 */
    val Outline = Color(0xFFEDE3DA)

    /** 主文字。 */
    val OnSurface = Color(0xFF2A2320)

    /** 次级文字。 */
    val OnSurfaceVariant = Color(0xFF6F635C)

    /** 暖色服药强调色。 */
    val Accent = Color(0xFFD97D3F)

    /** 强调色上的文字。 */
    val OnAccent = Color(0xFFFFFFFF)

    /** 强调色的浅色底，用于卡片强调区。 */
    val AccentContainer = Color(0xFFFBE9DC)

    /** 强调容器上的文字。 */
    val OnAccentContainer = Color(0xFF7A3F13)

    /** 经期相关的柔和色。 */
    val Period = Color(0xFFB4577C)

    /** 经期相关的浅色底。 */
    val PeriodContainer = Color(0xFFFAE4EC)

    /** 经期浅色底上的正文，对 PeriodContainer 的对比度高于 4.5:1。 */
    val PeriodOnContainer = Color(0xFF8A3355)

    /** 专注相关的冷静色。 */
    val Focus = Color(0xFF3F6F8F)

    /** 专注相关的浅色底。 */
    val FocusContainer = Color(0xFFE2EEF5)

    /** 未选中文字。 */
    val OnSurfaceMuted = Color(0xFF8A7E76)

    /** 分隔线。 */
    val Divider = Color(0xFFF0E7DF)
}
