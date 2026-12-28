package com.pillbox.core.designsystem.theme

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/** 浅色操作区配深色文字，记录状态同时用文案和形状区分。 */
object PillboxColor {
    val BackgroundTop = Color(0xFFFFF9FC)
    val BackgroundBottom = Color(0xFFF0F2FF)
    val BackgroundGlow = Color(0x50F8DEED)
    val Background = Color(0xFFF9F6FB)
    val Surface = Color.White
    val Outline = Color(0xFFEFEAF1)
    val Divider = Color(0xFFE9E5EF)
    val OnSurface = Color(0xFF211522)
    val OnSurfaceVariant = Color(0xFF534957)
    val OnSurfaceMuted = Color(0xFF665966)

    val Accent = Color(0xFF824363)
    val OnAccent = Color.White
    val AccentContainer = Color(0xFFFBE5EF)
    val OnAccentContainer = Color(0xFF783457)
    val Action = Color(0xFFEACFE5)
    val OnAction = Color(0xFF411D34)
    val Track = Color(0xFFE6E2EF)
    val Progress = Color(0xFFD7A1C4)
    val HeroStart = Color(0xFFFBE9F2)

    val Period = Color(0xFF99456E)
    val PeriodContainer = Color(0xFFFBE5F0)
    val PeriodOnContainer = Color(0xFF81365D)
    val Focus = Color(0xFF3656AF)
    val FocusContainer = Color(0xFFE3E9FF)
    val FocusAction = Color(0xFFD0D9FF)
    val OnFocusAction = Color(0xFF182851)

    val TileRose = Color(0xFFFDEBF1)
    val TileSand = Color(0xFFFDF4DF)
    val TileMint = Color(0xFFE7F5EE)
    val TileLilac = Color(0xFFEFEDFA)
}

object PillboxGradient {
    val background = Brush.verticalGradient(
        colors = listOf(PillboxColor.BackgroundTop, PillboxColor.BackgroundBottom),
    )
    val glow = Brush.radialGradient(
        colors = listOf(PillboxColor.BackgroundGlow, Color.Transparent),
        center = Offset.Zero,
        radius = 900f,
    )
}
