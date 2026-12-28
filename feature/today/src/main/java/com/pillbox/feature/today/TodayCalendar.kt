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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.component.LastPickerMonth
import com.pillbox.core.designsystem.component.SevenColumnGrid
import com.pillbox.core.designsystem.component.YearMonthPickerButton
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.medbox.PillboxThumbnail
import com.pillbox.core.model.medbox.PillboxThumbnailState
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

@Composable
internal fun TodayCalendar(
    today: LocalDate,
    board: PillboxThumbnail?,
    onOpenDate: (LocalDate) -> Unit,
    onSettings: () -> Unit,
    onAdd: () -> Unit,
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "今日",
                style = MaterialTheme.typography.headlineLarge,
                color = PillboxColor.OnSurface,
                modifier = Modifier.semantics { heading() },
            )
            Row(
                Modifier.padding(start = 6.dp).weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.clip(CircleShape)
                        .clickable(role = Role.Button) { choosing = true }
                        .semantics { contentDescription = "选择服药日期，${today.year}年${today.monthValue}月" }
                        .heightIn(min = 48.dp).widthIn(min = 48.dp).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${today.monthValue}月",
                        modifier = Modifier.weight(1f, fill = false).clearAndSetSemantics {},
                        style = MaterialTheme.typography.bodyLarge,
                        color = PillboxColor.OnSurfaceVariant,
                    )
                    Icon(Icons.Default.ArrowDropDown, null, Modifier.size(20.dp))
                }
            }
            IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, "设置") }
            IconButton(onClick = onAdd) { Icon(Icons.Outlined.Add, "快速记录", Modifier.size(27.dp)) }
        }
        WeekDates(today, board, onOpenDate)
    }
    if (choosing) {
        ChooseDate(today, board, onDismiss = { choosing = false }) {
            choosing = false
            onOpenDate(it)
        }
    }
}

@Composable
private fun WeekDates(today: LocalDate, board: PillboxThumbnail?, onOpenDate: (LocalDate) -> Unit) {
    val monday = today.with(DayOfWeek.MONDAY)
    val dayWidth = with(LocalDensity.current) { maxOf(48.dp, 25.sp.toDp() + 8.dp) }
    SevenColumnGrid(minCellWidth = dayWidth, selectedColumn = today.dayOfWeek.value - 1) {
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
                        style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant,
                    )
                    Box(
                        Modifier.fillMaxWidth(0.82f).heightIn(min = 32.dp)
                            .then(if (current) Modifier.background(PillboxColor.Action, CircleShape) else Modifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            day.dayOfMonth.toString(), Modifier.clearAndSetSemantics {},
                            style = MaterialTheme.typography.bodyLarge, color = PillboxColor.OnSurface,
                            fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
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
    val month = YearMonth.from(draft)
    val grid = rememberLazyGridState()
    LaunchedEffect(month) { grid.scrollToItem(draft.dayOfMonth - 1) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PillboxColor.Surface,
        title = { Text(if (backfill) "选择补记日期" else "选择服药日期", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                YearMonthPickerButton(
                    value = month,
                    maximum = YearMonth.from(lastDate),
                    onSelect = { draft = it.atDay(draft.dayOfMonth.coerceAtMost(it.lengthOfMonth())).coerceAtMost(lastDate) },
                    actionLabel = "选择服药年月",
                )
                if (backfill) {
                    val status = board?.doseDescription(draft) ?: "前往药盒查看"
                    Text(
                        "${draft.monthValue} 月 ${draft.dayOfMonth} 日 · $status",
                        Modifier.padding(vertical = 6.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = PillboxColor.OnSurfaceVariant,
                    )
                }
                val cellSize = with(LocalDensity.current) { maxOf(48.dp, 24.sp.toDp() + 10.dp) }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(cellSize),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp),
                    state = grid,
                ) {
                    items(minOf(month.atEndOfMonth(), lastDate).dayOfMonth) { index ->
                        val date = month.atDay(index + 1)
                        val active = date == draft
                        val weekday = "一二三四五六日"[date.dayOfWeek.value - 1]
                        Box(
                            modifier = Modifier.heightIn(min = 48.dp).clip(MaterialTheme.shapes.small)
                                .then(if (active) Modifier.background(PillboxColor.Action) else Modifier)
                                .selectable(selected = active, role = Role.RadioButton) { draft = date }
                                .semantics {
                                    board?.doseDescription(date)?.let { stateDescription = it }
                                    contentDescription = "${date.year}年${date.monthValue}月${date.dayOfMonth}日，星期$weekday"
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                date.dayOfMonth.toString(),
                                Modifier.clearAndSetSemantics {},
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                color = if (active) PillboxColor.OnAction else PillboxColor.OnSurface,
                            )
                        }
                    }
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
            ) { Text("查看药盒") }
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
