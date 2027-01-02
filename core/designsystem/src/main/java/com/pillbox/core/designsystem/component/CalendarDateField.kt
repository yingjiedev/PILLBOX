package com.pillbox.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.theme.PillboxColor
import java.time.LocalDate
import java.time.YearMonth

/** 编辑时只更新文本草稿，确认表单前不写入记录。 */
@Composable
fun CalendarDateField(
    label: String,
    value: String,
    fallback: LocalDate,
    maximum: LocalDate? = null,
    onValueChange: (String) -> Unit,
) {
    var draft by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    val last = maximum ?: LastPickerMonth.atEndOfMonth()
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        trailingIcon = {
            IconButton(modifier = Modifier.size(48.dp), onClick = {
                val date = runCatching { LocalDate.parse(value.trim()) }.getOrDefault(fallback)
                draft = date.coerceIn(FirstPickerMonth.atDay(1), last)
            }) {
                Icon(Icons.Outlined.DateRange, contentDescription = "选择$label")
            }
        },
        supportingText = { Text(if (maximum == null) "YYYY-MM-DD" else "YYYY-MM-DD · 不晚于 $maximum") },
        singleLine = true,
    )
    CalendarDateDialog(
        title = "选择$label",
        initial = draft ?: return,
        lastDate = last,
        dismissLabel = "返回输入",
        onDismiss = { draft = null },
        onConfirm = {
            onValueChange(it.toString())
            draft = null
        },
    )
}

@Composable
fun CalendarDateDialog(
    title: String,
    initial: LocalDate,
    lastDate: LocalDate = LastPickerMonth.atEndOfMonth(),
    dismissLabel: String = "取消",
    onDismiss: () -> Unit,
    onConfirm: (LocalDate) -> Unit,
) {
    var selected by rememberSaveable(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            LocalDayPicker(
                selected = selected,
                lastDate = lastDate,
                actionLabel = "选择年月",
                onSelect = { selected = it },
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(selected) }) { Text("选用日期") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismissLabel) } },
    )
}

/** 每格携带星期，窄屏按可用宽度排布，所有入口均按本地计划日选择。 */
@Composable
fun LocalDayPicker(
    selected: LocalDate,
    lastDate: LocalDate,
    actionLabel: String,
    onSelect: (LocalDate) -> Unit,
    describe: (LocalDate) -> String? = { null },
    summary: @Composable () -> Unit = {},
) {
    val month = YearMonth.from(selected)
    val grid = rememberLazyGridState()
    LaunchedEffect(month) { grid.scrollToItem(selected.dayOfMonth - 1) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        YearMonthPickerButton(
            value = month,
            maximum = YearMonth.from(lastDate),
            onSelect = { onSelect(it.atDay(selected.dayOfMonth.coerceAtMost(it.lengthOfMonth())).coerceAtMost(lastDate)) },
            actionLabel = actionLabel,
        )
        summary()
        val cellSize = with(LocalDensity.current) { maxOf(48.dp, 26.sp.toDp() + 10.dp) }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(cellSize),
            modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp),
            state = grid,
        ) {
            items(minOf(month.atEndOfMonth(), lastDate).dayOfMonth) { index ->
                val date = month.atDay(index + 1)
                val active = date == selected
                val weekday = "一二三四五六日"[date.dayOfWeek.value - 1]
                Column(
                    modifier = Modifier.heightIn(min = 48.dp).clip(MaterialTheme.shapes.small)
                        .then(if (active) Modifier.background(PillboxColor.Action) else Modifier)
                        .selectable(selected = active, role = Role.RadioButton) { onSelect(date) }
                        .semantics {
                            describe(date)?.let { stateDescription = it }
                            contentDescription = "${date.year}年${date.monthValue}月${date.dayOfMonth}日，星期$weekday"
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        "周$weekday", Modifier.clearAndSetSemantics {},
                        style = MaterialTheme.typography.labelMedium,
                        color = PillboxColor.OnSurfaceVariant,
                    )
                    Text(
                        date.dayOfMonth.toString(), Modifier.clearAndSetSemantics {},
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        color = if (active) PillboxColor.OnAction else PillboxColor.OnSurface,
                    )
                }
            }
        }
    }
}
