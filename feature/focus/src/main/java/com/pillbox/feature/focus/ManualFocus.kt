package com.pillbox.feature.focus

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.R as DesignR
import com.pillbox.core.designsystem.component.LocalDayPicker
import com.pillbox.core.designsystem.component.PillboxButton
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.RecordId
import com.pillbox.core.model.focus.FocusTag
import com.pillbox.core.model.focus.FocusTagStore
import com.pillbox.core.model.focus.MANUAL_FOCUS_MINUTES
import java.time.LocalDate

private fun LocalDate.label() = "${year}年${monthValue}月${dayOfMonth}日"

@Composable
internal fun ManualFocusButton(source: String, date: LocalDate, onOpen: () -> Unit) {
    TextButton(
        onClick = onOpen,
        modifier = Modifier.heightIn(min = 48.dp).testTag("manual-open-$source")
            .semantics { contentDescription = "手动补记，${date.label()}" },
    ) {
        Icon(Icons.Outlined.Add, null, Modifier.size(20.dp), tint = PillboxColor.Accent)
        Text("手动补记", Modifier.padding(start = 4.dp), color = PillboxColor.Accent)
    }
}

/** 只保留当前表单的草稿。提交被接收后由专注存储负责落盘和重试。 */
@Composable
internal fun ManualFocusForm(
    initialDate: LocalDate,
    today: LocalDate,
    onCancel: () -> Unit,
    tags: List<FocusTag>,
    tagStore: FocusTagStore,
    onSave: (requestId: String, date: LocalDate, minutes: Int, tagId: String?) -> String?,
    onSaved: (LocalDate) -> Unit,
) {
    val requestId = remember(initialDate) { RecordId.newId() }
    var date by remember(requestId) { mutableStateOf(initialDate) }
    var picking by remember(requestId) { mutableStateOf<LocalDate?>(null) }
    var tagId by remember(requestId) { mutableStateOf<String?>(null) }
    var input by remember(requestId) { mutableStateOf(DEFAULT_MINUTES.toString()) }
    var failure by remember(requestId) { mutableStateOf<String?>(null) }
    val minutes = input.toIntOrNull()?.takeIf { input.all(Char::isDigit) }
    val valid = minutes != null && minutes in MANUAL_FOCUS_MINUTES
    val focus = LocalFocusManager.current
    val form = remember { BringIntoViewRequester() }
    LaunchedEffect(requestId) {
        withFrameNanos { }
        form.bringIntoView()
    }

    Column(
        Modifier.fillMaxWidth().testTag("manual-form").bringIntoViewRequester(form)
            .background(Color.White.copy(alpha = .85f), MaterialTheme.shapes.medium)
            .padding(horizontal = 14.dp).padding(bottom = 14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("手动补记", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            TextButton(
                onClick = {
                    focus.clearFocus()
                    onCancel()
                },
                modifier = Modifier.heightIn(min = 48.dp).testTag("manual-cancel"),
            ) { Text("取消", color = PillboxColor.OnSurfaceMuted) }
        }
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("manual-date")
                .clickable(role = Role.Button, onClickLabel = "选择计入日期") {
                    focus.clearFocus()
                    picking = date
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val weekday = "一二三四五六日"[date.dayOfWeek.value - 1]
            Text(
                "计入 ${date.label()} · 周$weekday",
                Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.bodyMedium,
                color = PillboxColor.OnSurfaceVariant,
            )
            Icon(Icons.Outlined.KeyboardArrowDown, null, Modifier.size(20.dp), tint = PillboxColor.OnSurfaceMuted)
        }
        ManualPresets(minutes) {
            focus.clearFocus()
            input = it.toString()
            failure = null
        }
        OutlinedTextField(
            value = input,
            onValueChange = {
                input = it
                failure = null
            },
            modifier = Modifier.fillMaxWidth().testTag("manual-minutes"),
            label = { Text("专注时长") },
            suffix = { Text("分钟") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            singleLine = true,
            isError = !valid,
        )
        FocusTagPicker("manual", tags, tagStore, tagId) {
            tagId = it
            failure = null
        }
        val error = when {
            !valid -> "请输入 1 至 ${MANUAL_FOCUS_MINUTES.last} 之间的整数分钟。"
            date > today -> "归属日期不能晚于今天。"
            else -> failure
        }
        if (error != null) {
            Text(
                error,
                Modifier.padding(top = 8.dp).testTag("manual-error").semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Text(
            "只添加记录，不启动计时。", Modifier.padding(vertical = 10.dp),
            style = MaterialTheme.typography.bodySmall, color = PillboxColor.OnSurfaceMuted,
        )
        PillboxButton(
            text = "保存补记",
            onClick = {
                if (minutes != null && valid && date <= today) {
                    focus.clearFocus()
                    failure = onSave(requestId, date, minutes, tags.resolveTag(tagId)?.id)
                    if (failure == null) onSaved(date)
                }
            },
            modifier = Modifier.fillMaxWidth().testTag("manual-save"),
            enabled = valid && date <= today,
        )
    }
    picking?.let { draft ->
        AlertDialog(
            onDismissRequest = { picking = null },
            title = { Text("选择计入日期", style = MaterialTheme.typography.titleLarge) },
            text = {
                LocalDayPicker(
                    selected = draft,
                    lastDate = today,
                    actionLabel = "选择年月",
                    onSelect = { picking = it },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        date = draft
                        picking = null
                        failure = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("manual-date-confirm"),
                    enabled = draft <= today,
                ) { Text("选用日期") }
            },
            dismissButton = {
                TextButton(onClick = { picking = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text("取消") }
            },
        )
    }
}

@Composable
private fun ManualPresets(value: Int?, onSelect: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val itemWidth = with(LocalDensity.current) { 62.sp.toDp() }
        val columns = when {
            maxWidth >= itemWidth * 4 -> 4
            maxWidth >= itemWidth * 2 -> 2
            else -> 1
        }
        Column(Modifier.fillMaxWidth().selectableGroup().padding(vertical = 4.dp)) {
            PRESET_MINUTES.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { minutes ->
                        val active = value == minutes
                        Box(
                            Modifier.weight(1f).heightIn(min = 48.dp).clip(CircleShape)
                                .testTag("manual-preset-$minutes")
                                .selectable(active, role = Role.RadioButton) { onSelect(minutes) },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (active) {
                                Image(
                                    painterResource(DesignR.drawable.journal_wash), null,
                                    Modifier.fillMaxWidth().height(20.dp).align(Alignment.BottomCenter).padding(bottom = 3.dp),
                                    alpha = .72f, contentScale = ContentScale.FillBounds,
                                )
                            }
                            Text(
                                "$minutes 分钟",
                                color = if (active) PillboxColor.JournalRose else PillboxColor.OnSurfaceVariant,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                fontSize = 15.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}
