package com.pillbox.feature.period

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.pillbox.core.designsystem.component.YearMonthPickerButton
import com.pillbox.core.designsystem.component.YearMonthPickerDialog
import com.pillbox.core.designsystem.theme.PillboxColor
import java.time.LocalDate
import java.time.YearMonth

/** 不预选今天。每次只展开一个月，跨月切换时清空不可见的选择。 */
@Composable
internal fun EndDatePicker(
    start: LocalDate,
    today: LocalDate,
    onDismiss: () -> Unit,
    onConfirm: (LocalDate) -> Boolean,
) {
    val first = YearMonth.from(start)
    val last = YearMonth.from(today)
    var month by remember(start, today) { mutableStateOf(last) }
    var selected by remember(month) { mutableStateOf<LocalDate?>(null) }
    var failed by remember(month) { mutableStateOf(false) }
    var choosingMonth by remember(month) { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(24.dp), color = PillboxColor.Surface) {
            Column(
                Modifier.testTag("end-check-picker").verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("选择实际结束日", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ month = month.minusMonths(1) }, Modifier.size(48.dp).testTag("end-check-prev"), enabled = month > first) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "结束日上个月")
                    }
                    if (LocalDensity.current.fontScale > 1.4f) {
                        TextButton(
                            onClick = { choosingMonth = true },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics {
                                contentDescription = "选择结束年月，${month.year} 年 ${month.monthValue} 月"
                                liveRegion = LiveRegionMode.Polite
                            },
                        ) {
                            Text("${month.year}年\n${month.monthValue}月", textAlign = TextAlign.Center)
                        }
                    } else {
                        YearMonthPickerButton(month, { month = it }, Modifier.weight(1f),
                            minimum = first, maximum = last, actionLabel = "选择结束年月")
                    }
                    IconButton({ month = month.plusMonths(1) }, Modifier.size(48.dp).testTag("end-check-next"), enabled = month < last) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "结束日下个月")
                    }
                }
                val from = if (month == first) start.dayOfMonth else 1
                val to = if (month == last) today.dayOfMonth else month.lengthOfMonth()
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val count = if (maxWidth >= 192.dp && LocalDensity.current.fontScale <= 1.3f) 4 else 2
                    Column(Modifier.selectableGroup()) {
                        (from..to).chunked(count).forEach { days ->
                            Row(Modifier.fillMaxWidth()) {
                                days.forEach { day ->
                                    val date = month.atDay(day)
                                    val active = selected == date
                                    Box(
                                        Modifier.weight(1f).testTag("end-check-day-$date")
                                            .clip(RoundedCornerShape(18.dp))
                                            .background(if (active) PillboxColor.JournalRose else Color.Transparent)
                                            .selectable(active, role = Role.RadioButton) { selected = date; failed = false }
                                            .semantics { contentDescription = formatFullDay(date) }
                                            .heightIn(min = 48.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text("$day", color = if (active) PillboxColor.OnAccent else PillboxColor.JournalInk)
                                    }
                                }
                                if (days.size < count) Spacer(Modifier.weight((count - days.size).toFloat()))
                            }
                        }
                    }
                }
                Text(selected?.let {
                    if (LocalDensity.current.fontScale > 1.4f) "结束日\n" + formatFullDay(it).replace(" ", "")
                    else "结束日 · " + formatFullDay(it)
                } ?: "只记录你确认的日期。")
                if (failed) Text("未保存，请重试或返回核对记录。", color = MaterialTheme.colorScheme.error)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onDismiss, Modifier.testTag("end-check-cancel-date").heightIn(min = 48.dp)) { Text("取消") }
                    TextButton(
                        { selected?.let { failed = !onConfirm(it) } },
                        Modifier.testTag("end-check-save").heightIn(min = 48.dp),
                        enabled = selected != null,
                    ) { Text("保存结束日") }
                }
            }
        }
    }
    if (choosingMonth) {
        YearMonthPickerDialog(month, first, last, onDismiss = { choosingMonth = false }) {
            month = it
            choosingMonth = false
        }
    }
}
