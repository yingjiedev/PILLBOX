package com.pillbox.feature.medbox

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.theme.PillboxColor
import java.time.LocalTime
import kotlin.math.abs

/** 只在确认时提交。切换输入方式时，将当前选中的值传给另一种编辑器。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReminderTimeDialog(
    initial: LocalTime,
    enableAfter: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (LocalTime) -> Unit,
) {
    var typing by rememberSaveable { mutableStateOf(false) }
    var hour by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(digits(initial.hour)) }
    var minute by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(digits(initial.minute)) }
    val hours = if (typing) null else rememberLazyListState(24 * 100 + hour.text.toInt())
    val minutes = if (typing) null else rememberLazyListState(60 * 100 + minute.text.toInt())
    val hourValue = hours?.centerIndex()?.rem(24) ?: hour.text.toIntOrNull()?.takeIf { it in 0..23 }
    val minuteValue = minutes?.centerIndex()?.rem(60) ?: minute.text.toIntOrNull()?.takeIf { it in 0..59 }
    val scrolling = hours?.isScrollInProgress == true || minutes?.isScrollInProgress == true
    val error = when {
        hourValue == null -> "小时请输入 00 至 23"
        minuteValue == null -> "分钟请输入 00 至 59"
        else -> null
    }
    val valid = error == null && !scrolling

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetGesturesEnabled = false,
        dragHandle = null,
        containerColor = PillboxColor.Surface,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text("服药提醒时间", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                TextButton(
                    onClick = {
                        if (hourValue != null && minuteValue != null) {
                            hour = digits(hourValue)
                            minute = digits(minuteValue)
                            typing = !typing
                        }
                    },
                    enabled = error == null,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(
                        if (typing) Icons.Outlined.Schedule else Icons.Outlined.Keyboard,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(if (typing) "滚轮选择" else "键盘输入", Modifier.padding(start = 6.dp))
                }
            }
            if (hours != null && minutes != null) {
                TimeWheels(hours, minutes)
            } else {
                val hourFocus = remember { FocusRequester() }
                val minuteFocus = remember { FocusRequester() }
                LaunchedEffect(Unit) { hourFocus.requestFocus() }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TimePart("小时", hour, { hour = it }, Modifier.weight(1f).focusRequester(hourFocus), minuteFocus)
                    Text(":", style = MaterialTheme.typography.headlineLarge, color = PillboxColor.Accent)
                    TimePart("分钟", minute, { minute = it }, Modifier.weight(1f).focusRequester(minuteFocus))
                }
                Text(
                    text = error ?: "24 小时制",
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (error == null) PillboxColor.OnSurfaceVariant else MaterialTheme.colorScheme.error,
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TextButton(onClick = onDismiss, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                    Text("取消", style = MaterialTheme.typography.bodyLarge)
                }
                Button(
                    onClick = {
                        if (hourValue != null && minuteValue != null) onConfirm(LocalTime.of(hourValue, minuteValue))
                    },
                    enabled = valid,
                    modifier = Modifier.weight(2f).heightIn(min = 52.dp),
                    contentPadding = PaddingValues(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PillboxColor.Action,
                        contentColor = PillboxColor.OnAction,
                    ),
                ) {
                    Text(if (enableAfter) "保存并开启" else "保存时间", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
private fun TimeWheels(hours: LazyListState, minutes: LazyListState) {
    val lineHeight = MaterialTheme.typography.headlineLarge.lineHeight
    val rowHeight = with(LocalDensity.current) { maxOf(52.dp, lineHeight.toDp() + 8.dp).roundToPx().toDp() }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            Modifier.fillMaxWidth().height(rowHeight)
                .background(PillboxColor.AccentContainer, MaterialTheme.shapes.medium),
        )
        Row(Modifier.fillMaxWidth(0.74f), verticalAlignment = Alignment.CenterVertically) {
            TimeWheel("时", 24, hours, rowHeight, Modifier.weight(1f))
            Text(":", style = MaterialTheme.typography.headlineLarge, color = PillboxColor.OnAction)
            TimeWheel("分", 60, minutes, rowHeight, Modifier.weight(1f))
        }
    }
}

/** 吸附和键盘收起时可能有像素舍入，始终按最靠近高亮带中心的一行读值。 */
@Composable
private fun LazyListState.centerIndex(): Int {
    val index by remember(this) {
        derivedStateOf {
            val layout = layoutInfo
            val center = (layout.viewportStartOffset + layout.viewportEndOffset) / 2
            layout.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - center) }?.index
                ?: firstVisibleItemIndex
        }
    }
    return index
}

@Composable
private fun TimeWheel(label: String, count: Int, state: LazyListState, rowHeight: Dp, modifier: Modifier) {
    val center = state.centerIndex()
    // 首尾各留两行，重复序列允许从 00 向上选 59。
    LazyColumn(
        modifier = modifier.height(rowHeight * 5),
        state = state,
        contentPadding = PaddingValues(vertical = rowHeight * 2),
        flingBehavior = rememberSnapFlingBehavior(state),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        items(count * 201) { index ->
            val value = index % count
            val active = index == center
            Box(
                modifier = Modifier.fillMaxWidth().height(rowHeight)
                    .selectable(selected = active, role = Role.RadioButton) {
                        state.requestScrollToItem(index)
                    }
                    .semantics { contentDescription = "$value$label" },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    value.toString().padStart(2, '0'),
                    style = if (active) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.headlineMedium,
                    color = when (abs(index - center)) {
                        0 -> PillboxColor.OnAction
                        1 -> PillboxColor.OnSurfaceVariant
                        else -> PillboxColor.OnSurfaceMuted
                    },
                )
            }
        }
    }
}

private fun digits(value: Int) = TextFieldValue(value.toString().padStart(2, '0'), TextRange(2))

@Composable
private fun TimePart(
    label: String,
    value: TextFieldValue,
    onChange: (TextFieldValue) -> Unit,
    modifier: Modifier,
    next: FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = MaterialTheme.shapes.medium
    // 点击时输入框会先定位光标，待焦点切换完成后再选中原有的两位数。
    LaunchedEffect(focused) {
        val end = value.text.length
        val selection = if (focused) TextRange(0, end) else TextRange(end)
        if (value.selection != selection) onChange(value.copy(selection = selection))
    }
    BasicTextField(
        value = value,
        onValueChange = { if (it.text.length <= 2 && it.text.all(Char::isDigit)) onChange(it) },
        modifier = modifier
            .semantics { contentDescription = label }
            .onFocusChanged { focused = it.isFocused }
            .background(if (focused) PillboxColor.AccentContainer else PillboxColor.Background, shape)
            .border(if (focused) 2.dp else 1.dp, if (focused) PillboxColor.Accent else PillboxColor.Divider, shape)
            .padding(vertical = 10.dp),
        textStyle = MaterialTheme.typography.displaySmall.copy(
            color = PillboxColor.OnAction,
            textAlign = TextAlign.Center,
        ),
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Number,
            imeAction = if (next == null) ImeAction.Done else ImeAction.Next,
        ),
        keyboardActions = KeyboardActions(onNext = { next?.requestFocus() }),
        cursorBrush = SolidColor(PillboxColor.Accent),
        decorationBox = { input ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                input()
                Text(label, style = MaterialTheme.typography.labelMedium, color = PillboxColor.OnSurfaceVariant)
            }
        },
    )
}
