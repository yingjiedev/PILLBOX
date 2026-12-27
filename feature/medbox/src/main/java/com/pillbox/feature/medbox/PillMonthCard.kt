package com.pillbox.feature.medbox

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.SevenColumnGrid
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.medbox.PillMonthReview
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PillMonthCard(
    review: PillMonthReview,
    onMonth: (YearMonth?) -> Unit,
    onSelect: (LocalDate) -> Unit,
) {
    val month = review.month
    var expanded by rememberSaveable { mutableStateOf(false) }
    PillboxCard {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("药盒月度回顾", style = MaterialTheme.typography.titleMedium)
            Text(
                "${month.year} 年 ${month.monthValue} 月",
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.titleLarge,
            )
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(
                    modifier = Modifier.heightIn(min = 48.dp),
                    onClick = { onMonth(month.minusMonths(1)) },
                    enabled = month > YearMonth.of(1, 1),
                ) {
                    Text("上个月")
                }
                TextButton(
                    modifier = Modifier.heightIn(min = 48.dp),
                    onClick = { onMonth(null) },
                    enabled = month != YearMonth.from(review.today),
                ) {
                    Text("回到本月")
                }
                TextButton(
                    modifier = Modifier.heightIn(min = 48.dp),
                    onClick = { onMonth(month.plusMonths(1)) },
                    enabled = month < YearMonth.of(9999, 12),
                ) {
                    Text("下个月")
                }
            }
            if (review.slots.isEmpty()) {
                Text("这个月没有服药计划。")
            } else {
                Text("已记录 ${review.recordedDays} 天 · 未记录 ${review.unrecordedDays} 天")
                Text("未来计划 ${review.futureDays} 天")
                Text(
                    "按计划日期统计到今天，未记录不代表漏服。",
                    style = MaterialTheme.typography.bodySmall,
                    color = PillboxColor.OnSurfaceVariant,
                )
                TextButton(onClick = { expanded = !expanded }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (expanded) "收起计划日历" else "查看计划日历")
                }
                if (expanded) {
                    PillCalendar(review, onSelect)
                    Text(
                        "点有计划的日期查看药片详情。",
                        style = MaterialTheme.typography.bodySmall,
                        color = PillboxColor.OnSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun PillCalendar(review: PillMonthReview, onSelect: (LocalDate) -> Unit) {
    val month = review.month
    val offset = month.atDay(1).dayOfWeek.value - 1
    val byDay = review.slots.associateBy { it.date.dayOfMonth }
    val style = MaterialTheme.typography.labelSmall
    val cellWidth = with(LocalDensity.current) { style.fontSize.toDp() * 3.6f }
    SevenColumnGrid(minCellWidth = cellWidth) {
        Row(Modifier.fillMaxWidth()) {
            "一二三四五六日".forEach {
                Text(it.toString(), Modifier.weight(1f), textAlign = TextAlign.Center, style = style)
            }
        }
        repeat((offset + month.lengthOfMonth() + 6) / 7) { week ->
            Row(Modifier.fillMaxWidth()) {
                repeat(7) { column ->
                    val day = 7 * week + column + 1 - offset
                    val slot = byDay[day]
                    if (slot == null) {
                        Box(Modifier.weight(1f).heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                            if (day in 1..month.lengthOfMonth()) {
                                Text(day.toString(), Modifier.clearAndSetSemantics {}, color = PillboxColor.OnSurfaceMuted)
                            }
                        }
                    } else {
                        val status = slot.status(review.today)
                        val color = if (slot.log != null) PillboxColor.AccentContainer else PillboxColor.Surface
                        Column(
                            Modifier.weight(1f).heightIn(min = 48.dp)
                                .clip(MaterialTheme.shapes.small).background(color)
                                .clickable(role = Role.Button) { onSelect(slot.date) }
                                .clearAndSetSemantics {
                                    contentDescription = "计划日 ${slot.date}，${slot.kind.label}，第 ${slot.index} 粒，$status"
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(day.toString(), style = MaterialTheme.typography.bodyMedium)
                            Text(status, style = style)
                        }
                    }
                }
            }
        }
    }
}
