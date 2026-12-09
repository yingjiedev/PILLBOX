package com.pillbox.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.designsystem.theme.PillboxGradient

/**
 * 页面标题。
 *
 * 设计稿使用 30sp 粗标题与一行浅色说明，右侧放圆形操作入口。
 */
@Composable
fun PillboxPageHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineLarge,
                color = PillboxColor.OnSurface,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurfaceVariant,
                )
            }
        }
        trailing?.invoke()
    }
}

/**
 * 页面背景：粉白渐变 + 左上角柔光。
 *
 * 所有页面共用一层背景，卡片与悬浮底栏直接叠在上面。
 */
@Composable
fun PillboxPageBackground(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(PillboxGradient.background),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(PillboxGradient.glow),
        )
        content()
    }
}

/** 服药 Hero 卡：渐变底、大号数字与药片插画。 */
@Composable
fun PillboxHeroCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(PillboxGradient.hero),
    ) {
        // 丝绸暗纹：只作装饰，不参与语义树，读屏内容仍由内容列提供。
        androidx.compose.foundation.Canvas(modifier = Modifier.matchParentSize()) {
            val wave = androidx.compose.ui.graphics.Path().apply {
                moveTo(0f, size.height * 0.72f)
                quadraticBezierTo(
                    size.width * 0.45f,
                    size.height * 0.22f,
                    size.width,
                    size.height * 0.58f,
                )
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }
            drawPath(path = wave, color = Color.White.copy(alpha = 0.32f))
        }
        Column(
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            content = content,
        )
    }
}

/** 数据瓦片：标签、可选强调点与一个大号数值。 */
@Composable
fun PillboxStatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    footnote: String? = null,
    dotColor: Color = PillboxColor.AccentContainer,
) {
    PillboxCard(modifier = modifier, elevation = 8.dp) {
        Column(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurfaceVariant,
                )
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                color = PillboxColor.OnSurface,
            )
            if (footnote != null) {
                Text(
                    text = footnote,
                    style = MaterialTheme.typography.bodySmall,
                    color = PillboxColor.OnSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 分段器。
 *
 * 选中项用实心白胶囊 + 文字加粗表达，同时写入选中语义，不只靠颜色。
 */
@Composable
fun PillboxSegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(PillboxColor.Outline.copy(alpha = 0.6f))
            .padding(4.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { index, option ->
            val selected = index == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .clip(CircleShape)
                    .background(if (selected) Color.White else Color.Transparent)
                    .selectable(
                        selected = selected,
                        role = Role.Tab,
                        onClick = { onSelect(index) },
                    )
                    .semantics { this.selected = selected }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = option,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    color = if (selected) PillboxColor.OnSurface else PillboxColor.OnSurfaceMuted,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** 主按钮：珊瑚粉渐变胶囊。 */
@Composable
fun PillboxPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(CircleShape)
            .then(
                if (enabled) {
                    Modifier
                        .background(PillboxGradient.cta)
                        .clickable(onClick = onClick)
                } else {
                    Modifier.background(PillboxColor.Outline)
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = if (enabled) Color.White else PillboxColor.OnSurfaceMuted,
        )
    }
}

/** 二级按钮：描边胶囊，用于「去设置」「去药盒」这类跳转。 */
@Composable
fun PillboxSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(CircleShape)
            .background(PillboxColor.Background)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = PillboxColor.OnAccentContainer,
        )
    }
}

/**
 * 圆环计时。
 *
 * 进度由 [progress] 控制（0f–1f），中间显示计时读数与说明。
 * 圆环用渐变色，中心文字用深色，避免浅粉底上看不清。
 */
@Composable
fun PillboxTimerRing(
    progress: Float,
    modifier: Modifier = Modifier,
    trackColor: Color = PillboxColor.FocusContainer,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier.size(268.dp),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 22.dp.toPx()
            val inset = stroke / 2 + 6.dp.toPx()
            val diameter = size.minDimension - inset * 2
            val topLeft = Offset(
                x = (size.width - diameter) / 2,
                y = (size.height - diameter) / 2,
            )
            val arcSize = androidx.compose.ui.geometry.Size(diameter, diameter)

            drawArc(
                color = trackColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = stroke,
                    cap = androidx.compose.ui.graphics.StrokeCap.Round,
                ),
            )

            // 进度弧：至少留一小段，避免 0 进度时圆环完全消失。
            val sweep = (progress.coerceIn(0f, 1f) * 360f).coerceAtLeast(6f)
            drawArc(
                brush = PillboxGradient.ring,
                startAngle = -90f,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = stroke,
                    cap = androidx.compose.ui.graphics.StrokeCap.Round,
                ),
            )
        }
        content()
    }
}

/**
 * 药片插画。
 *
 * 设计稿用一颗半透明粉色圆片；这里用径向渐变、高光与分割线画出，
 * 只作装饰，读屏由外层文字提供。
 */
@Composable
fun PillboxIllustration(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(104.dp)
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        Color(0xCCFFFFFF),
                        Color(0x99F9AFA8),
                        Color(0x66F36C5F),
                    ),
                    center = Offset(0.35f, 0.3f),
                ),
            ),
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(84.dp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        colors = listOf(Color(0x66FFFFFF), Color(0x33FFFFFF)),
                        start = Offset.Zero,
                        end = Offset(84f, 84f),
                    ),
                ),
        )
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(width = 84.dp, height = 2.dp)
                .background(Color(0x55FFFFFF))
                .rotate(45f),
        )
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 26.dp, top = 22.dp)
                .size(16.dp)
                .clip(CircleShape)
                .background(Color(0x55FFFFFF)),
        )
    }
}
