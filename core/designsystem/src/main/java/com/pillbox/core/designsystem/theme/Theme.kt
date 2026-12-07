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

/** 圆角卡片形状。 */
val PillboxShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/**
 * 字号全部使用 sp，系统字体缩放设置可以生效。
 * 不使用固定高度包裹文字，避免大字号时截断。
 */
val PillboxTypography = Typography(
    displaySmall = TextStyle(
        fontSize = 32.sp,
        lineHeight = 40.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    headlineMedium = TextStyle(
        fontSize = 24.sp,
        lineHeight = 32.sp,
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
        fontWeight = FontWeight.Medium,
    ),
    bodyLarge = TextStyle(
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelLarge = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Medium,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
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
    outline = PillboxColor.Outline,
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
