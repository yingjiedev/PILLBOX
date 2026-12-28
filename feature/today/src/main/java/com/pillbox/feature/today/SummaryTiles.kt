package com.pillbox.feature.today

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.focus.FocusPreset
import com.pillbox.core.model.focus.FocusTodaySummary
import com.pillbox.core.model.focus.FocusWeekSummary
import com.pillbox.core.model.focus.RunningState
import com.pillbox.core.model.period.PeriodTodaySummary
import com.pillbox.core.model.today.canStart

@Composable
internal fun SummaryTiles(
    period: PeriodTodaySummary?,
    focus: FocusTodaySummary?,
    onOpenPeriod: () -> Unit,
    onOpenFocus: () -> Unit,
    onStartFocus: () -> Unit,
) {
    if (period == null && focus == null) return
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = with(LocalDensity.current) { maxWidth < 342.sp.toDp() }
        if (stacked || period == null || focus == null) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                period?.let { PeriodTile(it, onOpenPeriod, Modifier.fillMaxWidth()) }
                focus?.let { FocusTile(it, onOpenFocus, onStartFocus, Modifier.fillMaxWidth()) }
            }
        } else {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PeriodTile(period, onOpenPeriod, Modifier.weight(1f).fillMaxHeight())
                FocusTile(focus, onOpenFocus, onStartFocus, Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

@Composable
private fun SummaryTile(
    label: String,
    icon: ImageVector,
    tint: Color,
    surface: Color,
    onOpen: () -> Unit,
    modifier: Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = MaterialTheme.shapes.large
    Column(
        modifier.clip(shape)
            .ribbonBackground(surface)
            .border(1.dp, Color.White, shape)
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 2.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, null, Modifier.size(23.dp), tint = tint)
            Text(label, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium)
            Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = PillboxColor.OnSurfaceVariant)
        }
        content()
    }
}

/** 两道浅色曲线从右下角延伸，文字区保持接近白色。 */
private fun Modifier.ribbonBackground(tint: Color) = drawWithCache {
    val w = size.width
    val h = size.height
    fun wave(start: Float, end: Float) = Path().apply {
        moveTo(w * start, h)
        cubicTo(w * .72f, h * .97f, w * .68f, h * (end + .10f), w, h * end)
        lineTo(w, h)
        close()
    }
    val back = wave(.16f, .50f)
    val front = wave(.32f, .74f)
    val base = Brush.linearGradient(listOf(Color.White, Color.White, tint.copy(alpha = .22f)))
    onDrawBehind {
        drawRect(base)
        drawPath(back, tint.copy(alpha = .42f))
        drawPath(front, tint.copy(alpha = .80f))
    }
}

@Composable
private fun StatValue(text: String) {
    val numberSize = if (text.length > 6) 22.sp else 38.sp
    Text(
        buildAnnotatedString {
            Regex("[0-9]+|[^0-9]+").findAll(text).forEach { part ->
                if (part.value.first().isDigit()) {
                    withStyle(SpanStyle(fontSize = numberSize, fontWeight = FontWeight.Bold)) { append(part.value) }
                } else {
                    append(part.value)
                }
            }
        },
        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Medium, fontSize = 18.sp),
        lineHeight = if (text.length > 6) 30.sp else 40.sp,
        modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
private fun PeriodTile(summary: PeriodTodaySummary, onOpen: () -> Unit, modifier: Modifier) {
    val (label, value, detail) = when (summary) {
        PeriodTodaySummary.NoRecord -> Triple("最近出血", "无记录", "记录经期")
        is PeriodTodaySummary.Bleeding -> Triple("正在出血", "第 ${summary.dayIndex} 天", "自 ${summary.startedOn}")
        is PeriodTodaySummary.LastEnded -> {
            val first = summary.startDate
            val last = summary.endDate
            val dates = when {
                first == last -> "${first.monthValue}月${first.dayOfMonth}日"
                first.month == last.month && first.year == last.year ->
                    "${first.monthValue}月${first.dayOfMonth}日–${last.dayOfMonth}日"
                else -> "$first 至 $last"
            }
            Triple("最近出血", "${summary.durationDays} 天", dates)
        }
    }
    SummaryTile(label, Icons.Outlined.WaterDrop, PillboxColor.Period, PillboxColor.PeriodContainer, onOpen, modifier) {
        StatValue(value)
        Text(
            detail,
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            style = MaterialTheme.typography.bodyLarge, color = PillboxColor.OnSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FocusTile(summary: FocusTodaySummary, onOpen: () -> Unit, onStart: () -> Unit, modifier: Modifier) {
    SummaryTile("今日专注", Icons.Outlined.Timer, PillboxColor.Focus, PillboxColor.FocusContainer, onOpen, modifier) {
        StatValue(formatDuration(summary.totalSeconds))
        val action = when {
            summary.canStart -> "开始专注"
            summary.running?.state == RunningState.PAUSED -> "已暂停"
            else -> "进行中"
        }
        FlowRow(
            Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp)
                .then(if (summary.canStart) Modifier.clickable(role = Role.Button, onClick = onStart) else Modifier),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.Center,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(action, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = PillboxColor.Focus)
            if (summary.canStart) {
                Text("· ${FocusPreset.QUICK_START_SECONDS / 60} 分钟", style = MaterialTheme.typography.bodySmall, color = PillboxColor.Focus)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FocusDetails(summary: FocusTodaySummary, week: FocusWeekSummary) {
    val weekly = if (week.isEmpty) {
        "本周还没有完成的专注记录"
    } else {
        "本周累计 ${formatDuration(week.totalSeconds)} · ${week.sessionCount} 段"
    }
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("已完成 ${summary.sessionCount} 段会话", style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant)
        Text(weekly, style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant)
        summary.carryOver?.let {
            Text("上一段 ${formatDuration(it.activeSeconds)} 已计入昨日", style = MaterialTheme.typography.bodyMedium)
        }
    }
}


/** 把秒数格式化为「小时 分钟」或「分钟」。 */
fun formatDuration(seconds: Int): String {
    val totalMinutes = seconds / 60
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours > 0 && minutes > 0 -> "$hours 小时 $minutes 分钟"
        hours > 0 -> "$hours 小时"
        else -> "$minutes 分钟"
    }
}
