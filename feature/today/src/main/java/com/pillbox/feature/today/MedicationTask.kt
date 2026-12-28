package com.pillbox.feature.today

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.BoardProgressBar
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.medbox.MedicationGuidance
import com.pillbox.core.model.medbox.PillboxThumbnail
import com.pillbox.core.model.today.MedicationOverview
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MedicationTask(
    medication: MedicationOverview,
    onMarkTaken: () -> Unit,
    onUndo: () -> Unit,
    onOpen: () -> Unit,
    reminderWarning: String?,
    onOpenReminder: () -> Unit,
) {
    val dose = medication as? MedicationOverview.Scheduled
    val warning = reminderWarning.takeIf { dose?.reminderTime != null }
    TaskRow(
        Icons.Outlined.MedicalServices, "药盒", onOpen,
        summary = {
            when (medication) {
                MedicationOverview.NotConfigured -> Text("优思悦 · 28 粒")
                MedicationOverview.NoPlanToday -> Text("今天没有计划")
                is MedicationOverview.Scheduled -> {
                    Text("优思悦 · ${medication.pillKind.label}")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("第 ${medication.pillIndex} 粒")
                        if (medication.takenAt == null) Text("未记录")
                    }
                    if (warning == null) Text(reminderText(medication.reminderTime))
                }
            }
        },
    ) {
        when {
            dose == null -> TaskButton(if (medication == MedicationOverview.NotConfigured) "创建药板" else "去药盒", onOpen)
            dose.canMark -> TaskButton("标记已服用", onMarkTaken)
            dose.takenAt != null -> Column(horizontalAlignment = Alignment.End) {
                // 结果占据原按钮的位置。撤销放在下方，避免第二次点按直接撤销。
                Row(
                    Modifier.heightIn(min = 56.dp).semantics(mergeDescendants = true) {
                        liveRegion = LiveRegionMode.Polite
                    },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Outlined.CheckCircle, null, Modifier.size(20.dp), tint = PillboxColor.Accent)
                    Text("已于 ${formatClock(requireNotNull(dose.takenAt), dose.offsetMinutes)} 服用",
                        style = MaterialTheme.typography.titleSmall, color = PillboxColor.Accent)
                }
                if (dose.canUndo) TextButton(onClick = onUndo, modifier = Modifier.heightIn(min = 48.dp)) { Text("撤销记录") }
            }
            else -> Text("仅可回看", color = PillboxColor.OnSurfaceVariant)
        }
    }
    if (warning != null) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpenReminder)
                .heightIn(min = 48.dp).padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Outlined.Notifications, null, tint = PillboxColor.Accent)
            Column {
                Text("设定时间  ${dose?.reminderTime?.format(DateTimeFormatter.ofPattern("HH:mm"))}")
                Text(warning, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun TaskButton(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.heightIn(min = 48.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        colors = ButtonDefaults.buttonColors(containerColor = PillboxColor.Action, contentColor = PillboxColor.OnAction),
    ) { Text(label, style = MaterialTheme.typography.titleMedium) }
}

@Composable
internal fun Backfill(date: LocalDate, onOpenDate: (LocalDate) -> Unit) {
    val label = date.format(DateTimeFormatter.ofPattern("uuuu 年 M 月 d 日", Locale.CHINA))
    Column {
        TextButton(onClick = { onOpenDate(date) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text("${label}未记录，去补记", textAlign = TextAlign.Center)
        }
        Text(
            MedicationGuidance.TEXT,
            style = MaterialTheme.typography.bodySmall,
            color = PillboxColor.OnSurfaceMuted,
            modifier = Modifier.padding(horizontal = 10.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BoardProgress(board: PillboxThumbnail, onOpenMedbox: () -> Unit) {
    val taken = board.takenCount
    val label = if (board.todayIndex == null) "当前药板已记录" else "本板已记录"
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClickLabel = "查看药板", onClick = onOpenMedbox)
            .semantics {
                contentDescription = "药板缩略图，${board.startDate} 至 ${board.endDate}，" +
                    "共 ${board.pillCount} 粒，活性片 ${board.activeCount} 粒、安慰剂 ${board.placeboCount} 粒，" +
                    "已服用 $taken 粒，未记录 ${board.unrecordedCount} 粒，计划中 ${board.plannedCount} 粒"
            }.heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FlowRow(
            Modifier.fillMaxWidth().clearAndSetSemantics {},
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$taken / ${board.pillCount} 粒", style = MaterialTheme.typography.bodyLarge)
                Icon(Icons.Outlined.ChevronRight, null, Modifier.size(20.dp))
            }
        }
        key(board.boardId) { BoardProgressBar(taken, board.pillCount) }
    }
}


private fun reminderText(time: LocalTime?): String =
    if (time == null) "未设置提醒" else "${"%02d:%02d".format(time.hour, time.minute)} 提醒"

/**
 * 按保存的本地偏移格式化时点。
 *
 * 时区变化后仍显示当时的钟点，而不是换算后的时间（约定 §1.4）。
 */
internal fun formatClock(instant: java.time.Instant, offsetMinutes: Int): String {
    val time = java.time.OffsetDateTime.ofInstant(
        instant,
        java.time.ZoneOffset.ofTotalSeconds(offsetMinutes * 60),
    ).toLocalTime()
    // 只显示到分钟：提醒时间也是 HH:mm，不出现秒与毫秒。
    return "%02d:%02d".format(time.hour, time.minute)
}
