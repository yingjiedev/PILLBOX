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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpOffset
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
    titleAction: (@Composable () -> Unit)? = null,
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineLarge,
                    color = PillboxColor.OnSurface,
                )
                titleAction?.invoke()
            }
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

/** 任务卡与悬浮导航使用同一层柔和的紫色投影。 */
fun Modifier.pillboxShadow(shape: Shape): Modifier = dropShadow(
    shape,
    Shadow(radius = 9.dp, color = PillboxColor.SurfaceShadow, offset = DpOffset(0.dp, 4.dp)),
)

/** 整个窗口共用底色，状态栏、内容和底栏之间没有接缝。 */
@Composable
fun PillboxPageBackground(
    modifier: Modifier = Modifier,
    focus: Boolean = false,
    journal: Boolean = false,
    content: @Composable () -> Unit,
) {
    Box(
        modifier.fillMaxSize().then(if (focus) Modifier.focusSilk() else Modifier.drawWithCache {
            val w = size.width
            val h = minOf(size.height * .42f, 350.dp.toPx())
            val wash = Brush.verticalGradient(
                0f to if (journal) PillboxColor.JournalTop else PillboxColor.BackgroundTop,
                .54f to if (journal) PillboxColor.JournalMiddle else PillboxColor.Background,
                1f to if (journal) PillboxColor.JournalBottom else PillboxColor.BackgroundBottom,
            )
            val glow = Brush.radialGradient(
                listOf(if (journal) Color(0x55FFCAEB) else PillboxColor.BackgroundGlow, Color.Transparent),
                center = Offset(w * (if (journal) .30f else .86f), h * .13f),
                radius = (w * .86f).coerceAtLeast(1f),
            )
            // 页头淡粉色晕染沿对角线展开，给左侧深色日期保留浅底。
            val bloom = if (journal) List(6) { i ->
                Brush.radialGradient(
                    listOf(Color(0x24FF9DD2), Color.Transparent),
                    center = Offset(w * (.04f + .092f * i), h * (.32f - .065f * i)),
                    radius = w * if (i % 2 == 0) .13f else .20f,
                )
            } else emptyList()
            val fold = Path().apply {
                moveTo(0f, h * .51f)
                cubicTo(.46f * w, h * .06f, .54f * w, h * .67f, w, h * .14f)
                cubicTo(.57f * w, h * .89f, .46f * w, h * .08f, 0f, h * .51f)
            }
            onDrawBehind {
                drawRect(wash)
                drawRect(glow)
                bloom.forEach { drawRect(it) }
                if (!journal) {
                    drawPath(fold, Color.White.copy(alpha = .24f))
                    drawPath(fold, Color.White.copy(alpha = .52f), style = Stroke(.7.dp.toPx()))
                }
            }
        }),
    ) {
        CompositionLocalProvider(LocalPageBackdrop provides remember { PageBackdrop() }, content = content)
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
                    Modifier.background(PillboxColor.Outline).semantics(mergeDescendants = true) {
                        role = Role.Button
                        disabled()
                    }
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
