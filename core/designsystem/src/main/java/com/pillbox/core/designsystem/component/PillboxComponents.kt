package com.pillbox.core.designsystem.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.theme.PillboxColor
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

val PageHeaderTopInset = 4.dp

private val pageDateFormat = DateTimeFormatter.ofPattern("M月d日  E", Locale.CHINA)

fun LocalDate.pageDateLabel(): String = format(pageDateFormat)

/** 四个主页面共用标题行高。即使没有右侧按钮，也与 48 dp 的操作区居中对齐。 */
@Composable
fun PillboxPageTitle(title: String, modifier: Modifier = Modifier) {
    Box(modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
        Text(
            text = title,
            modifier = Modifier.width(IntrinsicSize.Max).semantics { heading() },
            style = MaterialTheme.typography.headlineLarge,
            color = PillboxColor.OnSurface,
        )
    }
}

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
                PillboxPageTitle(title)
                titleAction?.invoke()
            }
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyLarge,
                    color = PillboxColor.OnSurfaceVariant,
                )
            }
        }
        trailing?.invoke()
    }
}

/** 浮层使用轻微投影。 */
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
                listOf(if (journal) Color(0x36F6C9DB) else PillboxColor.BackgroundGlow, Color.Transparent),
                center = Offset(w * (if (journal) .30f else .86f), h * .13f),
                radius = (w * .86f).coerceAtLeast(1f),
            )
            // 页头淡粉色晕染沿对角线展开，给左侧深色日期保留浅底。
            val bloom = if (journal) List(6) { i ->
                Brush.radialGradient(
                    listOf(Color(0x15F399BD), Color.Transparent),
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

enum class PillboxButtonStyle { Primary, Secondary, Text }

/** 48 dp 是可见按钮的最小高度。宽度由页面决定，文字放大时允许换行。 */
@Composable
fun PillboxButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    style: PillboxButtonStyle = PillboxButtonStyle.Primary,
    trailingIcon: ImageVector? = null,
) {
    val background = when (style) {
        PillboxButtonStyle.Primary -> PillboxColor.Accent
        PillboxButtonStyle.Secondary -> PillboxColor.AccentContainer
        PillboxButtonStyle.Text -> Color.Transparent
    }
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 48.dp),
        shape = MaterialTheme.shapes.small,
        elevation = null,
        colors = ButtonDefaults.buttonColors(
            containerColor = background,
            contentColor = if (style == PillboxButtonStyle.Primary) PillboxColor.OnAccent else PillboxColor.Accent,
        ),
        contentPadding = PaddingValues(
            horizontal = if (style == PillboxButtonStyle.Text) 0.dp else 12.dp,
            vertical = 8.dp,
        ),
    ) {
        Text(text, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
        if (trailingIcon != null) Icon(trailingIcon, null, Modifier.padding(start = 4.dp).size(20.dp))
    }
}

@Composable
fun PillboxPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    PillboxButton(text, onClick, modifier.fillMaxWidth(), enabled)
}

@Composable
fun PillboxSecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    PillboxButton(text, onClick, modifier.fillMaxWidth(), style = PillboxButtonStyle.Secondary)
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
