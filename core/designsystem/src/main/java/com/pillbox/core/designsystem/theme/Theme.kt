package com.pillbox.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 圆角卡片形状：设计稿以 28dp 大圆角为主。 */
val PillboxShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/**
 * 字号全部使用 sp，系统字体缩放设置可以生效。
 * 不使用固定高度包裹文字，避免大字号时截断。
 */
val PillboxTypography = Typography(
    // 计时读数：设计稿里最大的元素。
    displayLarge = TextStyle(
        fontSize = 60.sp,
        lineHeight = 64.sp,
        fontWeight = FontWeight.Light,
    ),
    // 药片粒序等强调数字。
    displayMedium = TextStyle(
        fontSize = 44.sp,
        lineHeight = 48.sp,
        fontWeight = FontWeight.Bold,
    ),
    displaySmall = TextStyle(
        fontSize = 34.sp,
        lineHeight = 40.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    // 页面大标题。
    headlineLarge = TextStyle(
        fontSize = 28.sp,
        lineHeight = 36.sp,
        fontWeight = FontWeight.Bold,
    ),
    headlineMedium = TextStyle(
        fontSize = 22.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleMedium = TextStyle(
        fontSize = 17.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    bodyLarge = TextStyle(
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelLarge = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
    ),
)

private val PillboxColorScheme = lightColorScheme(
    primary = PillboxColor.Accent,
    onPrimary = PillboxColor.OnAccent,
    primaryContainer = PillboxColor.AccentContainer,
    onPrimaryContainer = PillboxColor.OnAccentContainer,
    secondary = PillboxColor.Period,
    onSecondary = PillboxColor.OnAccent,
    secondaryContainer = PillboxColor.PeriodContainer,
    onSecondaryContainer = PillboxColor.OnAccentContainer,
    tertiary = PillboxColor.Focus,
    onTertiary = PillboxColor.OnAccent,
    tertiaryContainer = PillboxColor.FocusContainer,
    onTertiaryContainer = PillboxColor.OnAccentContainer,
    background = PillboxColor.Background,
    onBackground = PillboxColor.OnSurface,
    surface = PillboxColor.Surface,
    onSurface = PillboxColor.OnSurface,
    surfaceVariant = PillboxColor.Background,
    onSurfaceVariant = PillboxColor.OnSurfaceVariant,
    outline = PillboxColor.ControlOutline,
    surfaceContainerHigh = PillboxColor.Surface,
    surfaceContainerHighest = PillboxColor.Track,
    outlineVariant = PillboxColor.Divider,
)

/**
 * PILLBOX 主题。
 *
 * 首版只提供浅色主题：App 面向日常查看记录的场景，
 * 浅色背景在强光下的可读性更稳定。
 */
@Composable
fun PillboxTheme(
    @Suppress("UNUSED_PARAMETER") darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = PillboxColorScheme,
        typography = PillboxTypography,
        shapes = PillboxShapes,
        content = content,
    )
}
