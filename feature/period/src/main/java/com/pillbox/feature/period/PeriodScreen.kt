package com.pillbox.feature.period

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxHeader
import com.pillbox.core.designsystem.component.PillboxStatusChip
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.period.BleedingPeriod
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * 经期页。
 *
 * 经期模块拥有出血区间与症状快记的状态，页面在此读取并写入。
 * 月历与状态快记的实现见 Issue #7 与 #8。
 */
@Composable
fun PeriodScreen(
    periods: List<BleedingPeriod>,
    month: LocalDate,
    today: LocalDate,
    modifier: Modifier = Modifier,
) {
    val bleedingDates = periods.flatMap { it.dates(asOf = today) }.toSet()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PillboxHeader(
            title = "经期",
            subtitle = "${month.year} 年 ${month.monthValue} 月",
            trailing = {
                PillboxStatusChip(
                    text = if (periods.isEmpty()) "无记录" else "${periods.size} 段",
                    containerColor = PillboxColor.PeriodContainer,
                    contentColor = PillboxColor.Period,
                )
            },
        )

        PillboxCard {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MonthCalendar(month = month, today = today, bleedingDates = bleedingDates)
                Text(
                    text = "按真实星期与月长生成的月历。已记录出血用圆点表示，并提供读屏说明。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PillboxColor.OnSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 月历。
 *
 * 按真实星期与月长生成：首行补齐上月留白，月末补齐下月留白。
 * 表头以周一开头，因此留白数为 `dayOfWeek.value - 1`（周一为 0）。
 */
@Composable
private fun MonthCalendar(month: LocalDate, today: LocalDate, bleedingDates: Set<LocalDate>) {
    val firstDay = month.withDayOfMonth(1)
    val leadingBlanks = firstDay.dayOfWeek.value - 1
    val daysInMonth = month.lengthOfMonth()

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(modifier = Modifier.fillMaxWidth()) {
            DayOfWeek.entries.forEach { day ->
                Text(
                    text = day.getDisplayName(TextStyle.SHORT, Locale.CHINA).takeLast(1),
                    style = MaterialTheme.typography.labelMedium,
                    color = PillboxColor.OnSurfaceMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        val cells = leadingBlanks + daysInMonth
        val rows = (cells + 6) / 7
        for (row in 0 until rows) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                for (column in 0 until 7) {
                    val cellIndex = row * 7 + column
                    val dayNumber = cellIndex - leadingBlanks + 1
                    if (dayNumber < 1 || dayNumber > daysInMonth) {
                        Box(modifier = Modifier.weight(1f).aspectRatio(1f))
                    } else {
                        val date = month.withDayOfMonth(dayNumber)
                        CalendarCell(
                            date = date,
                            isToday = date == today,
                            isBleeding = date in bleedingDates,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

/** 月历中的一格。 */
@Composable
private fun CalendarCell(
    date: LocalDate,
    isToday: Boolean,
    isBleeding: Boolean,
    modifier: Modifier = Modifier,
) {
    val description = buildString {
        append("${date.monthValue} 月 ${date.dayOfMonth} 日")
        if (isToday) append("，今天")
        if (isBleeding) append("，已记录出血")
    }

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(
                    when {
                        isBleeding -> PillboxColor.PeriodContainer
                        isToday -> PillboxColor.AccentContainer
                        else -> androidx.compose.ui.graphics.Color.Transparent
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = date.dayOfMonth.toString(),
                style = MaterialTheme.typography.bodyMedium,
                color = when {
                    isBleeding -> PillboxColor.Period
                    isToday -> PillboxColor.OnAccentContainer
                    else -> PillboxColor.OnSurface
                },
                textAlign = TextAlign.Center,
            )
        }
        if (isBleeding) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(PillboxColor.Period),
            )
        }
    }
}
