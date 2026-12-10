package com.pillbox.core.designsystem.theme

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * PILLBOX 配色。
 *
 * 方向与设计稿一致：粉白底 + 珊瑚粉强调色，大面积留白与柔和投影。
 * 颜色只用于辅助识别，状态区分同时依赖文字与形状。
 */
object PillboxColor {

    /** 页面底色渐变起点：极浅的粉白。 */
    val BackgroundTop = Color(0xFFFFF3F5)

    /** 页面底色渐变终点。 */
    val BackgroundBottom = Color(0xFFFFFBFC)

    /** 左上角柔光，叠在底色上形成设计稿的雾面感。 */
    val BackgroundGlow = Color(0x33F7A9B4)

    /** 页面底色（兼容旧调用）。 */
    val Background = Color(0xFFFFF6F7)

    /** 卡片底色：纯白。 */
    val Surface = Color(0xFFFFFFFF)

    /** 卡片描边：极浅的粉灰，只在需要区分相邻白卡时使用。 */
    val Outline = Color(0xFFF4E8EA)

    /** 主文字。 */
    val OnSurface = Color(0xFF241A1D)

    /** 次级文字。 */
    val OnSurfaceVariant = Color(0xFF7C7074)

    /** 珊瑚粉强调色。 */
    val Accent = Color(0xFFEF7C72)

    /** 强调色上的文字。 */
    val OnAccent = Color(0xFFFFFFFF)

    /** 强调色的浅色底，用于计划中药片、进度底纹。 */
    val AccentContainer = Color(0xFFFBDDD9)

    /** 强调容器上的文字。 */
    val OnAccentContainer = Color(0xFF9E3C34)

    /** 经期相关的柔和粉。 */
    val Period = Color(0xFFF07E76)

    /** 经期相关的浅色底。 */
    val PeriodContainer = Color(0xFFFBE3E0)

    /** 经期浅色底上的正文，对 PeriodContainer 的对比度高于 4.5:1。 */
    val PeriodOnContainer = Color(0xFFA23E38)

    /** 专注相关的玫瑰色。 */
    val Focus = Color(0xFFDE5A6E)

    /** 专注相关的浅色底。 */
    val FocusContainer = Color(0xFFFCE6EA)

    /** 未选中文字。 */
    val OnSurfaceMuted = Color(0xFFAA9DA1)

    /** 分隔线。 */
    val Divider = Color(0xFFF5E9EB)

    /** 快记瓦片：痛经。 */
    val TileRose = Color(0xFFFDEDEA)

    /** 快记瓦片：情绪。 */
    val TileSand = Color(0xFFFDF4DF)

    /** 快记瓦片：精力。 */
    val TileMint = Color(0xFFE7F5EE)

    /** 快记瓦片：睡眠。 */
    val TileLilac = Color(0xFFEFEDFA)

    /** 主按钮渐变起点。 */
    val CtaStart = Color(0xFFF79C92)

    /** 主按钮渐变终点。 */
    val CtaEnd = Color(0xFFED6A5E)

    /** 服药 Hero 卡渐变起点。 */
    val HeroStart = Color(0xFFFCE9E6)

    /** 服药 Hero 卡渐变终点。 */
    val HeroEnd = Color(0xFFF8CFC9)

    /** Hero 卡丝绸暗纹的粉色层。 */
    val HeroWavePink = Color(0xFFFFAEC0)

    /** Hero 卡药片插画的投影色。 */
    val HeroPillShadow = Color(0xFFD27B88)

    /** Hero 卡「已服用」按钮的浅粉底。 */
    val HeroDoneContainer = Color(0xFFF4C2C7)

    /** Hero 卡「已服用」按钮上的文字色。 */
    val HeroDoneOnContainer = Color(0xFF5A353A)
}

/** 常用渐变。 */
object PillboxGradient {

    /** 页面底色：自上而下的粉白过渡。 */
    val background = Brush.verticalGradient(
        colors = listOf(PillboxColor.BackgroundTop, PillboxColor.BackgroundBottom),
    )

    /** 左上角柔光。 */
    val glow = Brush.radialGradient(
        colors = listOf(PillboxColor.BackgroundGlow, Color.Transparent),
        center = Offset(0.15f, 0.02f),
        radius = 900f,
    )

    /** 服药 Hero 卡。 */
    val hero = Brush.linearGradient(
        colors = listOf(PillboxColor.HeroStart, PillboxColor.HeroEnd),
        start = Offset(0f, 0f),
        end = Offset(1200f, 700f),
    )

    /** 主按钮。 */
    val cta = Brush.horizontalGradient(
        colors = listOf(PillboxColor.CtaStart, PillboxColor.CtaEnd),
    )

    /** 专注圆环。 */
    val ring = Brush.sweepGradient(
        colors = listOf(
            Color(0xFFFBD0D6),
            Color(0xFFF28A9A),
            Color(0xFFE8647A),
            Color(0xFFFBD0D6),
        ),
    )
}
