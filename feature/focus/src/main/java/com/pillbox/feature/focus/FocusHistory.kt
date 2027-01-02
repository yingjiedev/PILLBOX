package com.pillbox.feature.focus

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.CalendarDateField
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.focus.FocusSessionEdit
import com.pillbox.core.model.focus.FocusStatus
import com.pillbox.core.model.focus.FocusTag
import com.pillbox.core.model.focus.FocusTagStore
import com.pillbox.core.model.focus.RunningSession
import java.time.LocalDate

@Composable
internal fun ReviewSessions(
    sessions: List<FocusSession>,
    tags: List<FocusTag>,
    running: RunningSession?,
    monthly: Boolean,
    firstSession: BringIntoViewRequester,
    onEdit: (FocusSession) -> Unit,
    onDelete: (FocusSession) -> Unit,
) {
    val first = Modifier.bringIntoViewRequester(firstSession)
    if (sessions.isEmpty()) {
        Text(
            "这一天没有专注记录",
            first.padding(vertical = 12.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = PillboxColor.OnSurfaceMuted,
        )
    }
    sessions.forEachIndexed { index, session ->
        key(session.id) {
            if (index > 0) HorizontalDivider(color = PillboxColor.Divider)
            ReviewSession(
                session = session,
                tag = tags.resolveTag(session.tagId),
                seconds = running?.takeIf { it.id == session.id }?.elapsedSeconds ?: session.activeSeconds,
                monthly = monthly,
                onEdit = { onEdit(session) },
                onDelete = { onDelete(session) },
                modifier = if (index == 0) first else Modifier,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewSession(
    session: FocusSession,
    tag: FocusTag?,
    seconds: Int,
    monthly: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val start = session.displayStartedAt?.let { formatClock(it, session.offsetMinutes) }
    val end = session.displayEndedAt?.let { formatClock(it, session.offsetMinutes) }
    val range = if (start == null) "手动补记" else "$start – ${end ?: "—"}"
    val duration = formatElapsed(seconds)
    val targetSeconds = session.targetSeconds
    val target = targetSeconds?.let { "目标 ${formatDuration(it)}" }
    val style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum")
    val completed = session.status == FocusStatus.COMPLETED
    val status = when {
        !completed -> statusText(session)
        targetSeconds == null || seconds == targetSeconds -> null
        seconds < targetSeconds -> "提前结束"
        else -> "已达目标"
    }
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier.weight(1f).padding(vertical = 6.dp)
                .then(if (session.manual) Modifier.testTag("manual-review-record") else Modifier)
                .semantics(mergeDescendants = true) {
                    contentDescription = listOfNotNull(
                        range, duration, target, status ?: "已完成", tag?.let { "标签，${it.name}" },
                    ).joinToString("，")
                },
        ) {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (monthly && !session.manual) {
                        Icon(
                            Icons.Outlined.Timer, null,
                            Modifier.padding(end = 8.dp).size(18.dp), tint = PillboxColor.JournalAction,
                        )
                    }
                    Text(
                        if (start != null && (end == null || end == start)) "$start 开始" else range,
                        style = style, color = PillboxColor.JournalInk,
                    )
                }
                Text(duration, style = style, color = PillboxColor.OnSurfaceVariant)
            }
            if (status != null || tag != null) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    if (tag != null) SessionTagLabel(tag, "tag-review-${session.id}")
                    if (status != null) {
                        Text(status, style = MaterialTheme.typography.bodySmall, color = PillboxColor.OnSurfaceMuted)
                        if (target != null) {
                            Text(target, style = MaterialTheme.typography.bodySmall, color = PillboxColor.OnSurfaceMuted)
                        }
                    }
                }
            }
        }
        if (session.status != FocusStatus.RUNNING) {
            var open by remember { mutableStateOf(false) }
            Box {
                Box(
                    Modifier.size(48.dp).clip(CircleShape)
                        .then(if (session.manual) Modifier.testTag("manual-menu") else Modifier)
                        .clickable(role = Role.Button) { open = true },
                    contentAlignment = Alignment.Center,
                ) {
                    val label = if (session.manual) "更多操作，$range，$duration" else "更多操作，$range"
                    Icon(Icons.Default.MoreHoriz, label, tint = PillboxColor.OnSurfaceVariant)
                }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    if (completed) {
                        DropdownMenuItem(
                            text = { Text(if (session.manual) "更正手动补记" else "更正") },
                            onClick = {
                                open = false
                                onEdit()
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = {
                            Text(if (session.manual) "删除手动补记" else "删除", color = MaterialTheme.colorScheme.error)
                        },
                        onClick = {
                            open = false
                            onDelete()
                        },
                    )
                }
            }
        }
    }
}

/**
 * 更正会话的对话框。
 *
 * 可改归属日、累计时长和标签。运行中与已取消的会话没有更正入口。
 */
@Composable
fun SessionEditorDialog(
    session: FocusSession,
    maxDate: LocalDate,
    tags: List<FocusTag>,
    tagStore: FocusTagStore,
    onClose: () -> Unit,
    onSave: (FocusSessionEdit) -> Unit,
) {
    var tagId by rememberSaveable(session.id) { mutableStateOf(session.tagId) }
    var dateText by rememberSaveable(session.id) { mutableStateOf(session.date.toString()) }
    // 时长按分钟取整显示；用户没改这一项时保留原有秒数，不把不足一分钟的余数抹掉。
    val originalMinutes = session.activeSeconds / 60
    var minutesText by rememberSaveable(session.id) {
        mutableStateOf(originalMinutes.toString())
    }
    var error by rememberSaveable(session.id) { mutableStateOf<String?>(null) }
    val date = runCatching { LocalDate.parse(dateText.trim()) }.getOrNull()
    val minutes = minutesText.toIntOrNull()

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (session.manual) "更正手动补记" else "更正会话") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("原记录 · ${session.date} · ${formatDuration(session.activeSeconds)}")
                CalendarDateField(
                    label = "计入哪一天",
                    value = dateText,
                    fallback = minOf(session.date, maxDate),
                    maximum = maxDate,
                    onValueChange = {
                        dateText = it
                        error = null
                    },
                )
                OutlinedTextField(
                    value = minutesText,
                    onValueChange = {
                        minutesText = it.filter { ch -> ch.isDigit() }.take(4)
                        error = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("专注时长") },
                    suffix = { Text("分钟") },
                    supportingText = { Text("1–" + MAX_EDIT_MINUTES + " 分钟") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
                FocusTagPicker("edit", tags, tagStore, tagId) { tagId = it }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                error = when {
                    date == null -> "请输入有效日期，格式为 YYYY-MM-DD。"
                    date > maxDate -> "归属日期不能晚于今天。"
                    // 未改动时长时保留原值，不足一分钟的会话也能只改归属日。
                    minutes == null -> "请输入 1 至 " + MAX_EDIT_MINUTES + " 之间的时长。"
                    minutes == originalMinutes -> null
                    minutes !in 1..MAX_EDIT_MINUTES ->
                        "请输入 1 至 " + MAX_EDIT_MINUTES + " 之间的时长。"
                    else -> null
                }
                if (error == null) {
                    onSave(
                        FocusSessionEdit(
                            id = session.id,
                            date = date!!,
                            tagId = tags.resolveTag(tagId)?.id,
                            changeTag = true,
                            activeSeconds = if (minutes == originalMinutes) {
                                session.activeSeconds
                            } else {
                                minutes!! * 60
                            },
                        ),
                    )
                }
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("取消") } },
    )
}

/** 删除会话的确认对话框。 */
@Composable
fun DeleteSessionDialog(
    session: FocusSession,
    onClose: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (session.manual) "删除这条手动补记" else "删除这段会话") },
        text = {
            val message = if (session.manual) {
                "${session.date} · 手动补记 ${formatDuration(session.activeSeconds)}。删除后将从日、周和月统计中扣除，且无法撤销。"
            } else {
                "删除后这段会话不再计入日、周和月统计，且无法撤销。"
            }
            Text(message, Modifier.verticalScroll(rememberScrollState()))
        },
        confirmButton = {
            // 确认按钮与列表里的「删除」入口用不同文案，避免读屏与点击时混淆。
            TextButton(onClick = {
                onConfirm()
                onClose()
            }) { Text("确认删除") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("取消") } },
    )
}

private const val MAX_EDIT_MINUTES = 1440
