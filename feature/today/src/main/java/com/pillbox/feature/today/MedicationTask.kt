package com.pillbox.feature.today

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.component.BoardProgressBar
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.medbox.MedicationGuidance
import com.pillbox.core.model.medbox.PillboxThumbnail
import com.pillbox.core.model.today.MedicationOverview
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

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
        accessory = if (dose != null && dose.canEdit) {
            { ReminderButton(dose, warning, onOpenReminder) }
        } else null,
        summary = {
            when (medication) {
                MedicationOverview.NotConfigured -> Text("优思悦 · 28 粒")
                MedicationOverview.NoPlanToday -> Text("今天没有计划")
                is MedicationOverview.Scheduled -> {
                    Text("优思悦 · 第 ${medication.pillIndex} 粒")
                    Text(medication.pillKind.label, Modifier.padding(top = 6.dp))
                }
            }
        },
    ) { stacked ->
        when {
            dose == null -> TaskAction(
                if (medication == MedicationOverview.NotConfigured) "创建药板" else "去药盒",
                onOpen, primary = true,
            )
            dose.canMark -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                TaskAction("标记已服用", onMarkTaken, primary = true)
                // 打卡后的撤销在下一行，避免连续两次点击将刚写入的记录撤销。
                Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                    Text("未记录", style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant)
                }
            }
            dose.takenAt != null -> TakenDose(dose, stacked, onUndo)
            else -> Text("未记录 · 仅可回看", color = PillboxColor.OnSurfaceVariant)
        }
    }
    if (warning != null && dose?.reminderTime != null) {
        Column(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "检查提醒设置", onClick = onOpenReminder)
                .heightIn(min = 48.dp).padding(vertical = 4.dp),
        ) {
            Text("设定时间  ${dose.reminderTime?.format(ReminderClock)}")
            Text(warning, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
    }
}

private val UndoRecord = ImageVector.Builder("UndoRecord", 20.dp, 20.dp, 24f, 24f, autoMirror = true).apply {
    path(
        stroke = SolidColor(Color.Black), strokeLineWidth = 1.7f,
        strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
    ) {
        moveTo(9f, 4f)
        lineTo(4f, 9f)
        lineTo(9f, 14f)
        moveTo(4f, 9f)
        horizontalLineTo(15f)
        curveTo(22f, 9f, 22f, 20f, 15f, 20f)
        horizontalLineTo(11f)
    }
}.build()

private val ReminderClock = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA)

@Composable
private fun ReminderButton(dose: MedicationOverview.Scheduled, warning: String?, onOpen: () -> Unit) {
    val saved = dose.savedReminderTime?.format(ReminderClock)
    val enabled = dose.reminderTime != null
    val active = enabled && warning == null
    val state = when {
        saved == null -> "未设置提醒"
        !enabled -> "提醒已关闭，$saved"
        warning != null -> "提醒已开启，$saved，$warning"
        else -> "提醒已开启，$saved"
    }
    IconButton(
        onClick = onOpen,
        modifier = Modifier.size(48.dp).semantics {
            contentDescription = "设置服药提醒"
            stateDescription = state
        },
    ) {
        Icon(
            if (active) Icons.Outlined.NotificationsActive else Icons.Outlined.NotificationsOff,
            contentDescription = null,
            modifier = Modifier.padding(top = 12.dp).size(20.dp),
            tint = if (active) PillboxColor.JournalRose else PillboxColor.OnSurfaceMuted,
        )
    }
}

@Composable
private fun TakenDose(dose: MedicationOverview.Scheduled, stacked: Boolean, onUndo: () -> Unit) {
    val alignment = if (stacked) Alignment.Start else Alignment.End
    Column(Modifier.fillMaxWidth(), horizontalAlignment = alignment) {
        Column(
            Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            horizontalAlignment = alignment,
        ) {
            Row(
                Modifier.heightIn(min = 48.dp).padding(top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(Icons.Outlined.CheckCircle, null, Modifier.size(18.dp), tint = PillboxColor.JournalRose)
                Text(
                    "已服用", Modifier.width(IntrinsicSize.Max),
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                    color = PillboxColor.JournalRose,
                )
            }
            Text(
                dose.takenLabel(), Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp, lineHeight = 17.sp),
                color = PillboxColor.JournalInk,
                textAlign = if (stacked) TextAlign.Start else TextAlign.End,
            )
        }
        if (dose.canUndo) {
            TaskAction("撤销记录", onUndo, UndoRecord, alignEnd = true)
        }
    }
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

/** 计划日与服用日分别保留，以记录当时的本地偏移还原时间。 */
private fun MedicationOverview.Scheduled.takenLabel(): String {
    val actual = requireNotNull(takenAt).atOffset(ZoneOffset.ofTotalSeconds(offsetMinutes * 60))
    val pattern = when {
        actual.toLocalDate() == planDate -> "HH:mm"
        actual.year == planDate.year -> "M月d日 HH:mm"
        else -> "uuuu年M月d日 HH:mm"
    }
    return actual.format(DateTimeFormatter.ofPattern(pattern, Locale.CHINA))
}
