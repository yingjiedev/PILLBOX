package com.pillbox.feature.focus

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.focus.FocusDayStat
import com.pillbox.core.model.focus.FocusWeekSummary
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun formatReviewDuration(seconds: Int) = if (seconds == 0) "0 秒" else formatDuration(seconds)

private val reviewDay = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA)
private val reviewYearDay = DateTimeFormatter.ofPattern("yyyy年M月d日", Locale.CHINA)

@Composable
internal fun ReviewWeek(
    week: FocusWeekSummary,
    today: LocalDate,
    dates: List<LocalDate>,
    selected: LocalDate?,
    onWeek: (LocalDate) -> Unit,
    onSelect: (LocalDate) -> Unit,
    filtered: Boolean,
    details: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        val start = week.weekStart
        val end = week.weekEnd
        val format = if (start.year == today.year) reviewDay else reviewYearDay
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            IconButton(modifier = Modifier.size(48.dp), enabled = start > LocalDate.of(1, 1, 1), onClick = { onWeek(start.minusWeeks(1)) }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "上一周")
            }
            Text(
                text = "${start.format(format)} – ${end.format(format)}",
                modifier = Modifier.weight(1f, fill = false).padding(horizontal = 8.dp),
                style = if (start.year != today.year) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            IconButton(enabled = end < today, onClick = { onWeek(start.plusWeeks(1)) }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "下一周")
            }
        }
        ReviewTotal(week.totalSeconds, week.sessionCount, week.days.count { it.sessionCount > 0 }, monthly = false, filtered = filtered)
        val maximum = week.days.maxOfOrNull { it.totalSeconds } ?: 0
        val divider = PillboxColor.OnSurfaceMuted.copy(alpha = .16f)
        HorizontalDivider(color = divider)
        for (day in week.days) {
            val expanded = day.date == selected
            WeekDay(
                day = day,
                maximum = maximum,
                future = day.date > today && day.date !in dates,
                hasRecord = day.date in dates,
                expanded = expanded,
                onClick = { onSelect(day.date) },
            )
            if (expanded) {
                Column(
                    Modifier.fillMaxWidth().padding(bottom = 10.dp)
                        .background(PillboxColor.AccentContainer.copy(alpha = .65f), RoundedCornerShape(12.dp))
                        .padding(start = 16.dp),
                ) { details() }
            }
            HorizontalDivider(color = divider)
        }
    }
}

@Composable
internal fun ReviewTotal(seconds: Int, sessions: Int, days: Int, monthly: Boolean, filtered: Boolean) {
    if (sessions == 0) {
        Text(
            when {
                filtered && monthly -> "这个月没有符合筛选条件的已完成记录。"
                filtered -> "这一周没有符合筛选条件的已完成记录。"
                monthly -> "这个月还没有完成的专注记录。"
                else -> "这一周还没有完成的专注记录。"
            },
            modifier = Modifier.padding(vertical = 14.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = PillboxColor.OnSurfaceVariant,
        )
        return
    }
    val duration = formatReviewDuration(seconds)
    val prefix = if (monthly) "月累计" else "本周累计"
    val count = "$sessions 段 · $days 天"
    val size = if (monthly || duration.length > 6) 36.sp else 48.sp
    val value = buildAnnotatedString {
        duration.split(" ").forEachIndexed { index, part ->
            if (index != 0) append(" ")
            if (part.first().isDigit()) {
                withStyle(SpanStyle(fontSize = size, fontWeight = FontWeight.Bold)) { append(part) }
            } else append(part)
        }
    }
    val measure = rememberTextMeasurer()
    val valueStyle = MaterialTheme.typography.titleMedium.copy(lineHeight = size * 1.15f)
    val countStyle = MaterialTheme.typography.bodyLarge
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
            .clearAndSetSemantics { contentDescription = "$prefix $duration，$sessions 段，活跃 $days 天" },
    ) {
        val textWidth = measure.measure(value, valueStyle).size.width + measure.measure(count, countStyle).size.width
        val available = maxWidth - with(LocalDensity.current) { textWidth.toDp() } - 1.dp
        // 用实际字宽决定能否并排，避免时长较长时分隔线单独掉到下一行。
        if (available >= 24.dp && LocalDensity.current.fontScale <= 1.4f) {
            val gap = minOf((available - 2.dp) / 2, if (monthly) 16.dp else 52.dp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(value, style = valueStyle, color = PillboxColor.OnSurface)
                Spacer(
                    Modifier.padding(horizontal = gap).width(1.dp).height(28.dp)
                        .background(PillboxColor.OnSurfaceMuted.copy(alpha = .2f)),
                )
                Text(count, color = PillboxColor.OnSurfaceVariant, style = countStyle)
            }
        } else {
            Column {
                Text(value, style = valueStyle, color = PillboxColor.OnSurface)
                Text(count, style = countStyle, color = PillboxColor.OnSurfaceVariant)
            }
        }
    }
}

@Composable
private fun WeekDay(
    day: FocusDayStat,
    maximum: Int,
    future: Boolean,
    hasRecord: Boolean,
    expanded: Boolean,
    onClick: () -> Unit,
) {
    val date = day.date
    val dayName = "周" + "一二三四五六日"[date.dayOfWeek.value - 1]
    val time = when {
        day.sessionCount == 0 -> "—"
        else -> formatReviewDuration(day.totalSeconds)
    }
    val color = when {
        expanded -> PillboxColor.JournalRose
        future -> PillboxColor.OnSurfaceMuted.copy(alpha = .55f)
        else -> PillboxColor.OnSurfaceVariant
    }
    val style = MaterialTheme.typography.bodyLarge.copy(
        fontFeatureSettings = "tnum",
        fontWeight = if (expanded) FontWeight.Bold else FontWeight.Normal,
        color = color,
    )
    BoxWithConstraints(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .selectable(expanded, enabled = !future, role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = date.format(reviewYearDay)
                val value = when {
                    future -> "未来日期"
                    day.sessionCount > 0 -> "$time，${day.sessionCount} 段"
                    hasRecord -> "有记录，尚无已完成的专注"
                    else -> "无记录"
                }
                stateDescription = "$dayName，$value，" + if (expanded) "已展开" else "已收起"
            },
        contentAlignment = Alignment.Center,
    ) {
        val scale = LocalDensity.current
        // 以整周最长时长预留统一的数字列，大字号时将进度条移到下一行。
        val timeWidth = with(scale) { 16.sp.toDp() * if (maximum >= 3600) 7f else 4f }
        val labelWidth = with(scale) { 16.sp.toDp() * 4.5f + 12.dp }
        val stacked = maxWidth < labelWidth + timeWidth + 100.dp
        val bar: @Composable (Modifier) -> Unit = { modifier ->
            Box(modifier.height(7.dp).background(Color(0xFFF5E2EF), CircleShape)) {
                if (day.totalSeconds > 0) {
                    Spacer(
                        Modifier.fillMaxWidth(day.totalSeconds.toFloat() / maximum).height(7.dp)
                            .background(if (expanded) PillboxColor.JournalRose else Color(0xFFBE7A9F), CircleShape),
                    )
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(if (stacked) Modifier else Modifier.width(labelWidth)) {
                    Text(dayName, style = style)
                    Text("${date.dayOfMonth}日", Modifier.padding(start = 10.dp), style = style)
                }
                if (!stacked) bar(Modifier.weight(1f).padding(start = 8.dp, end = 10.dp))
                Text(
                    time,
                    modifier = if (stacked) Modifier.weight(1f) else Modifier.width(timeWidth),
                    style = style,
                    textAlign = TextAlign.End,
                )
                Box(Modifier.width(26.dp), contentAlignment = Alignment.CenterEnd) {
                    if (!future) {
                        Icon(
                            if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = color,
                        )
                    }
                }
            }
            if (stacked) bar(Modifier.fillMaxWidth().padding(top = 6.dp))
        }
    }
}
