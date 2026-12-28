package com.pillbox.core.designsystem.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.theme.PillboxColor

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

/** 整个窗口共用底色，状态栏、内容和底栏之间没有接缝。 */
@Composable
fun PillboxPageBackground(
    modifier: Modifier = Modifier,
    focus: Boolean = false,
    content: @Composable () -> Unit,
) {
    Box(
        modifier.fillMaxSize().drawWithCache {
            val w = size.width
            val h = minOf(size.height * .42f, 350.dp.toPx())
            val wash = Brush.verticalGradient(
                0f to if (focus) Color(0xFFE8ECFF) else PillboxColor.BackgroundTop,
                .54f to if (focus) Color(0xFFF6F7FF) else PillboxColor.Background,
                1f to PillboxColor.BackgroundBottom,
            )
            val glow = Brush.radialGradient(
                listOf(if (focus) Color(0xAACAD2FF) else PillboxColor.BackgroundGlow, Color.Transparent),
                center = Offset(w * .86f, h * .13f),
                radius = (w * .86f).coerceAtLeast(1f),
            )
            val fold = Path().apply {
                moveTo(0f, h * .51f)
                cubicTo(.46f * w, h * .06f, .54f * w, h * .67f, w, h * .14f)
                cubicTo(.57f * w, h * .89f, .46f * w, h * .08f, 0f, h * .51f)
            }
            onDrawBehind {
                drawRect(wash)
                drawRect(glow)
                drawPath(fold, Color.White.copy(alpha = .24f))
                drawPath(fold, Color.White.copy(alpha = .52f), style = Stroke(.7.dp.toPx()))
            }
        },
    ) { content() }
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
    PillboxCard(modifier = modifier, elevation = 1.dp) {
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
                    .heightIn(min = 48.dp)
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
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** 主按钮。 */
@Composable
fun PillboxPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = PillboxColor.Action,
    contentColor: Color = PillboxColor.OnAction,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(CircleShape)
            .then(
                if (enabled) {
                    Modifier
                        .background(containerColor)
                        .clickable(role = Role.Button, onClick = onClick)
                } else {
                    Modifier.background(PillboxColor.Outline)
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = if (enabled) contentColor else PillboxColor.OnSurfaceMuted,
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
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .background(PillboxColor.Background)
            .clickable(role = Role.Button, onClick = onClick)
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

/** 刻度表示总时长，深色刻度和游标随计时进度移动。 */
@Composable
fun PillboxTimerRing(
    progress: Float,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(modifier = modifier.size(268.dp), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = size.minDimension / 2 - 10.dp.toPx()
            val fraction = progress.coerceIn(0f, 1f)
            repeat(60) { tick ->
                val length = if (tick % 5 == 0) 12.dp.toPx() else 8.dp.toPx()
                rotate(tick * 6f) {
                    val top = Offset(center.x, center.y - radius)
                    drawLine(
                        color = if (tick < fraction * 60) PillboxColor.Focus else Color(0xFF8598EC),
                        start = top,
                        end = top.copy(y = top.y + length),
                        strokeWidth = if (tick % 5 == 0) 2.5.dp.toPx() else 1.5.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
            }
            rotate(fraction * 360f) {
                val point = Offset(center.x, center.y - radius + 5.dp.toPx())
                drawCircle(PillboxColor.FocusContainer, 12.dp.toPx(), point)
                drawCircle(PillboxColor.Focus, 8.dp.toPx(), point)
                drawCircle(PillboxColor.FocusAction, 5.dp.toPx(), point)
            }
        }
        content()
    }
}

@Composable
fun BoardProgressBar(taken: Int, total: Int) {
    val fraction = animateFloatAsState(taken.toFloat() / total, tween(240), label = "已记录进度")
    Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(PillboxColor.Track)) {
        Box(
            Modifier.fillMaxWidth(fraction.value).height(8.dp)
                .background(PillboxColor.Progress, CircleShape),
        )
    }
}
