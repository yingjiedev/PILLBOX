package com.pillbox.feature.today

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.component.LastPickerMonth
import com.pillbox.core.designsystem.component.LocalDayPicker
import com.pillbox.core.designsystem.component.SevenColumnGrid
import com.pillbox.core.designsystem.component.weekdayRangeLabel
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.medbox.PillboxThumbnail
import com.pillbox.core.model.medbox.PillboxThumbnailState
import java.time.DayOfWeek
import java.time.LocalDate

@Composable
internal fun WeekDates(today: LocalDate, board: PillboxThumbnail?, onOpenDate: (LocalDate) -> Unit) {
    val monday = today.with(DayOfWeek.MONDAY)
    val diameter = with(LocalDensity.current) { maxOf(32.dp, 26.sp.toDp() + 6.dp) }
    val dayWidth = maxOf(48.dp, diameter + 4.dp)
    SevenColumnGrid(
        minCellWidth = dayWidth, selectedColumn = today.dayOfWeek.value - 1,
        columnRangeLabel = ::weekdayRangeLabel,
    ) {
        Row(Modifier.fillMaxWidth()) {
            repeat(7) { index ->
                val day = monday.plusDays(index.toLong())
                val weekday = "一二三四五六日"[index]
                val current = day == today
                Column(
                    Modifier.weight(1f).clip(MaterialTheme.shapes.medium)
                        .clickable(role = Role.Button, onClickLabel = "查看当日药盒") { onOpenDate(day) }
                        .semantics {
                            selected = current
                            board?.doseDescription(day)?.let { stateDescription = it }
                            contentDescription = "${day.year}年${day.monthValue}月${day.dayOfMonth}日，周$weekday" +
                                if (current) "，今天" else ""
                        }.heightIn(min = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        weekday.toString(), Modifier.clearAndSetSemantics {},
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp, lineHeight = 16.sp),
                        color = PillboxColor.OnSurface,
                    )
                    Box(
                        Modifier.size(diameter)
                            .then(if (current) Modifier.background(PillboxColor.JournalRose, CircleShape) else Modifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            day.dayOfMonth.toString(), Modifier.clearAndSetSemantics {},
                            style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Serif, fontSize = 16.sp),
                            color = if (current) PillboxColor.OnAccent else PillboxColor.OnSurface,
                        )
                    }
                }
            }
        }
    }
}

/** 选择的是本地计划日。窄屏按可用宽度减少列数，每个日期保留完整的触控范围。 */
@Composable
internal fun ChooseDate(
    today: LocalDate,
    board: PillboxThumbnail?,
    backfill: Boolean = false,
    onDismiss: () -> Unit,
    onSelect: (LocalDate) -> Unit,
) {
    val lastDate = if (backfill) today.minusDays(1) else LastPickerMonth.atEndOfMonth()
    var draft by rememberSaveable(today, backfill) {
        mutableStateOf(if (backfill) board?.latestMissingDateBefore(today) ?: lastDate else today)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PillboxColor.Surface,
        title = { Text(if (backfill) "选择补记日期" else "选择服药日期", style = MaterialTheme.typography.titleLarge) },
        text = {
            LocalDayPicker(
                selected = draft,
                lastDate = lastDate,
                actionLabel = "选择服药年月",
                onSelect = { draft = it },
                describe = { board?.doseDescription(it) },
            ) {
                if (backfill) {
                    val status = board?.doseDescription(draft) ?: "前往药盒查看"
                    Text("仅可补记昨天及以前", style = MaterialTheme.typography.bodySmall, color = PillboxColor.OnSurfaceMuted)
                    Text(
                        "${draft.monthValue} 月 ${draft.dayOfMonth} 日 · $status",
                        Modifier.padding(vertical = 6.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = PillboxColor.OnSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSelect(draft) },
                modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = PillboxColor.Action,
                    contentColor = PillboxColor.OnAction,
                ),
            ) {
                val recorded = backfill && board?.slots?.any {
                    it.date == draft && it.writable && it.state == PillboxThumbnailState.TAKEN
                } == true
                Text(if (recorded) "查看或更正" else "查看药盒")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("取消") }
        },
    )
}

private fun PillboxThumbnail.doseDescription(date: LocalDate): String? {
    val slot = slots.firstOrNull { it.date == date } ?: return null
    val status = when (slot.state) {
        PillboxThumbnailState.TAKEN -> "已服用"
        PillboxThumbnailState.NOT_RECORDED -> "未记录"
        PillboxThumbnailState.PLANNED -> "计划中"
    }
    val access = if (!slot.writable && slot.state != PillboxThumbnailState.PLANNED) "，只读" else ""
    return "第 ${slot.index} 粒，$status$access"
}
