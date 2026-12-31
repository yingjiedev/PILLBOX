package com.pillbox.feature.medbox

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.medbox.PillSlot
import com.pillbox.core.model.medbox.PillboxView
import com.pillbox.core.model.reminder.ReminderSettings
import java.time.LocalDate
import java.time.format.DateTimeFormatter

internal val clockFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

internal fun LocalDate.recordLabel(today: LocalDate): String =
    if (year == today.year) "${monthValue}月${dayOfMonth}日" else "${year}年${monthValue}月${dayOfMonth}日"

@Composable
internal fun MedboxHeader(
    today: LocalDate,
    titleAction: (@Composable () -> Unit)?,
    onCalendar: () -> Unit,
    onNext: (() -> Unit)?,
) {
    Column(Modifier.fillMaxWidth().padding(start = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "药盒", Modifier.semantics { heading() },
                color = PillboxColor.OnSurface, fontSize = 30.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold,
            )
            titleAction?.invoke()
            Spacer(Modifier.weight(1f))
            if (onNext != null) {
                IconButton(onClick = onNext, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.Add, "确认下一板", Modifier.size(26.dp))
                }
            }
            IconButton(onClick = onCalendar, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.CalendarToday, "服药日历", Modifier.size(26.dp), tint = PillboxColor.OnSurface)
            }
        }
        Text(
            "${today.recordLabel(today)}  周${"一二三四五六日"[today.dayOfWeek.value - 1]}",
            Modifier.padding(top = 1.dp), color = PillboxColor.JournalInk, fontSize = 18.sp, lineHeight = 26.sp,
        )
    }
}

@Composable
internal fun BoardOverview(
    view: PillboxView,
    today: LocalDate,
    onOpenDate: (LocalDate) -> Unit,
    onShowRecords: () -> Unit,
    onReminder: (() -> Unit)?,
    reminderState: ReminderUiState?,
    onMark: ((LocalDate) -> String?)?,
) {
    val board = view.board ?: return
    val current = view.todaySlot?.takeIf { view.isCurrent }
    Column(Modifier.fillMaxWidth()) {
        val slot = view.slots.firstOrNull { it.date == today }
        if (slot != null) {
            MedboxSleeve(
                view.slots, slot,
                Modifier.padding(horizontal = 6.dp)
                    .clickable(role = Role.Button, onClickLabel = "查看服药记录") { onOpenDate(slot.date) }
                    .clearAndSetSemantics {
                        contentDescription = "优思悦，今天第 ${slot.index} 粒，${slot.kind.label}，${slot.status(today)}"
                    },
            )
            Spacer(Modifier.height(15.dp))
        }
        if (view.isCurrent) {
            if (current != null && current.boardId != board.id) {
                // 已确认新板但今天仍归上一板，让打卡入口明确指向上一板的最后一粒。
                TextButton(
                    onClick = { onOpenDate(current.date) },
                    modifier = Modifier.heightIn(min = 48.dp).clearAndSetSemantics {
                        contentDescription = "今天 · 上一板 · 第 ${current.index} 粒 · ${current.status(today)}，${current.date}，${current.kind.label}"
                    },
                ) { Text("今天 · 上一板第 ${current.index} 粒 · ${current.kind.label}") }
            }
            TodayDose(
                current, today, view.reminderSettings, reminderState, onReminder,
                onMark = onMark, onOpenDate = onOpenDate,
            )
            HorizontalDivider(
                Modifier.padding(start = 8.dp, end = 8.dp, bottom = 4.dp),
                thickness = .7.dp, color = PillboxColor.Accent.copy(alpha = .45f),
            )
        }
        BoardRecords(view, today, onOpenDate, onShowRecords)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TodayDose(
    slot: PillSlot?,
    today: LocalDate,
    settings: ReminderSettings,
    reminderState: ReminderUiState?,
    onReminder: (() -> Unit)?,
    onMark: ((LocalDate) -> String?)?,
    onOpenDate: (LocalDate) -> Unit,
) {
    var error by remember(slot) { mutableStateOf<String?>(null) }
    val actual = slot?.log?.actualTime()
    val active = settings.enabled && settings.time != null
    val warning = reminderState?.warning?.takeIf { active }
    val failed = active && reminderState?.canRetry == true
    val info: @Composable () -> Unit = {
        Column {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (slot == null) "当前药板今天没有计划" else "今天${slot.status(today)}",
                    color = PillboxColor.OnSurface, fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 26.sp,
                )
                if (actual != null) {
                    val date = actual.toLocalDate()
                    val prefix = if (date == today) "" else date.recordLabel(today) + " "
                    Text(prefix + actual.format(clockFormat), color = PillboxColor.JournalInk, fontSize = 14.sp)
                }
            }
            if (onReminder != null) {
                val time = settings.time?.format(clockFormat)
                val label = when {
                    time == null -> "未设置提醒"
                    warning != null -> "设定时间  $time"
                    active -> "$time · 提醒已开启"
                    else -> "$time · 提醒已关闭"
                }
                Row(
                    Modifier.clickable(role = Role.Button, onClickLabel = "设置服药提醒", onClick = onReminder)
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        if (active) Icons.Outlined.Notifications else Icons.Outlined.NotificationsOff,
                        null, Modifier.size(18.dp), tint = PillboxColor.Accent,
                    )
                    Text(label, color = PillboxColor.OnSurfaceVariant, fontSize = 13.sp, lineHeight = 18.sp)
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 8.dp, end = 6.dp)) {
        val stacked = with(LocalDensity.current) { maxWidth < 297.sp.toDp() }
        val action: @Composable () -> Unit = {
            if (slot != null && slot.editable && onMark != null) {
                Button(
                    onClick = {
                        if (actual == null) error = onMark(slot.date) else onOpenDate(slot.date)
                    },
                    modifier = Modifier.then(
                        if (stacked) Modifier.fillMaxWidth() else Modifier.width(maxWidth * .466f),
                    ).heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = PillboxColor.JournalRose),
                    shape = RoundedCornerShape(11.dp),
                    contentPadding = PaddingValues(6.dp),
                ) {
                    Icon(if (actual == null) Icons.Outlined.Check else Icons.Outlined.Edit, null, Modifier.size(22.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (actual == null) "标记已服用" else "更正记录", fontSize = 16.sp, lineHeight = 22.sp)
                }
            }
        }
        if (stacked) {
            Column {
                info()
                action()
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 4.dp)) { info() }
                action()
            }
        }
    }
    if (warning != null && onReminder != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (failed) "时间已保存，提醒未安排" else warning,
                Modifier.weight(1f).clickable(role = Role.Button, onClick = onReminder)
                    .heightIn(min = 48.dp).padding(vertical = 10.dp),
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium,
            )
            if (failed) {
                TextButton(onClick = { reminderState?.retry() }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("重试")
                }
            }
        }
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}
