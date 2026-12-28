package com.pillbox.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.theme.PillboxColor
import java.time.YearMonth

val FirstPickerMonth: YearMonth = YearMonth.of(1, 1)
val LastPickerMonth: YearMonth = YearMonth.of(9999, 12)

/** 回顾卡的直接跳转与相邻翻月使用同一上限，当前月由调用方的本地时钟提供。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReviewMonthNavigation(
    value: YearMonth,
    currentMonth: YearMonth,
    onSelect: (YearMonth) -> Unit,
    actionLabel: String,
    maximum: YearMonth = LastPickerMonth,
) {
    YearMonthPickerButton(value, onSelect, maximum = maximum, actionLabel = actionLabel)
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(
            onClick = { onSelect(value.minusMonths(1)) },
            enabled = value > FirstPickerMonth,
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text("上个月") }
        TextButton(
            onClick = { onSelect(currentMonth) },
            enabled = value != currentMonth && currentMonth <= maximum,
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text("回到本月") }
        TextButton(
            onClick = { onSelect(value.plusMonths(1)) },
            enabled = value < maximum,
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text("下个月") }
    }
}

/**
 * 浏览月份由调用方持有，只有确认才触发 [onSelect]。
 * 经期月历和快记入口共享同一个 value 和回调，专注额外传 maximum = 本月。
 */
@Composable
fun YearMonthPickerButton(
    value: YearMonth,
    onSelect: (YearMonth) -> Unit,
    modifier: Modifier = Modifier,
    minimum: YearMonth = FirstPickerMonth,
    maximum: YearMonth = LastPickerMonth,
    actionLabel: String = "选择年月",
) {
    var open by rememberSaveable(value, minimum, maximum) { mutableStateOf(false) }
    val label = "${value.year} 年 ${value.monthValue} 月"
    TextButton(
        onClick = { open = true },
        modifier = modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics {
            contentDescription = "$actionLabel，$label"
            liveRegion = LiveRegionMode.Polite
        },
        colors = ButtonDefaults.textButtonColors(contentColor = PillboxColor.OnSurface),
    ) {
        Text(
            text = if (LocalDensity.current.fontScale > 1.4f) label.replace(" ", "") else label,
            modifier = Modifier.weight(1f, fill = false),
            style = if (LocalDensity.current.fontScale > 1.4f) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Icon(Icons.Default.ArrowDropDown, contentDescription = null)
    }
    if (open) {
        YearMonthPickerDialog(
            value = value,
            minimum = minimum,
            maximum = maximum,
            onDismiss = { open = false },
            onConfirm = {
                open = false
                onSelect(it)
            },
        )
    }
}

/** 外部已有月份入口时可单独使用。取消、返回、点按外部都只丢弃草稿。 */
@Composable
fun YearMonthPickerDialog(
    value: YearMonth,
    minimum: YearMonth = FirstPickerMonth,
    maximum: YearMonth = LastPickerMonth,
    onDismiss: () -> Unit,
    onConfirm: (YearMonth) -> Unit,
) {
    require(minimum >= FirstPickerMonth && minimum <= maximum && maximum <= LastPickerMonth)
    val start = value.coerceIn(minimum, maximum)
    var yearText by rememberSaveable(start) { mutableStateOf(start.year.toString()) }
    var month by rememberSaveable(start) { mutableIntStateOf(start.monthValue) }
    var submitted by remember(start) { mutableStateOf(false) }
    val year = yearText.toIntOrNull()?.takeIf { it in minimum.year..maximum.year }
    val candidate = year?.let { YearMonth.of(it, month) }?.takeIf { it in minimum..maximum }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PillboxColor.Surface,
        title = { Text("选择年月", style = MaterialTheme.typography.titleLarge) },
        text = {
            val focus = LocalFocusManager.current
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        modifier = Modifier.size(48.dp),
                        onClick = { year?.let { yearText = (it - 1).toString() } },
                        enabled = year != null && year > minimum.year,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "上一年")
                    }
                    OutlinedTextField(
                        value = yearText,
                        onValueChange = { input ->
                            if (input.length <= 4 && input.all { it in '0'..'9' }) yearText = input
                        },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text("年份") },
                        isError = year == null,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(textAlign = TextAlign.Center),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                    )
                    IconButton(
                        modifier = Modifier.size(48.dp),
                        onClick = { year?.let { yearText = (it + 1).toString() } },
                        enabled = year != null && year < maximum.year,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "下一年")
                    }
                }
                if (candidate == null) {
                    Text(
                        text = if (year == null) "年份范围 ${minimum.year}–${maximum.year} 年" else "请选择可用月份",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                MonthGrid(year, minimum, maximum, candidate) {
                    month = it
                    focus.clearFocus()
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("取消") }
        },
        confirmButton = {
            Button(
                enabled = candidate != null && !submitted,
                onClick = {
                    if (candidate != null && !submitted) {
                        submitted = true
                        onConfirm(candidate)
                    }
                },
                modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = PillboxColor.Action,
                    contentColor = PillboxColor.OnAction,
                ),
            ) { Text("确定") }
        },
    )
}

@Composable
private fun MonthGrid(
    year: Int?,
    minimum: YearMonth,
    maximum: YearMonth,
    selected: YearMonth?,
    onSelect: (Int) -> Unit,
) {
    val shape = MaterialTheme.shapes.small
    val style = MaterialTheme.typography.bodyLarge
    val cellWidth = with(LocalDensity.current) { style.fontSize.toDp() * 2.6f }.coerceAtLeast(48.dp)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = when {
            maxWidth >= cellWidth * 3 + 8.dp -> 3
            maxWidth >= cellWidth * 2 + 4.dp -> 2
            else -> 1
        }
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(12 / columns) { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    repeat(columns) { column ->
                        val number = row * columns + column + 1
                        val date = year?.let { YearMonth.of(it, number) }
                        val enabled = date != null && date in minimum..maximum
                        val active = enabled && date == selected
                        Box(
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                .clip(shape)
                                .background(if (active) PillboxColor.AccentContainer else Color.Transparent)
                                .then(if (active) Modifier.border(1.dp, PillboxColor.OnAccentContainer, shape) else Modifier)
                                .selectable(active, enabled = enabled, role = Role.RadioButton) { onSelect(number) }
                                .semantics {
                                    if (year != null) contentDescription = "$year 年 $number 月"
                                }
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "${number}月",
                                style = style,
                                color = when {
                                    !enabled -> PillboxColor.OnSurface.copy(alpha = 0.38f)
                                    active -> PillboxColor.OnAccentContainer
                                    else -> PillboxColor.OnSurface
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
