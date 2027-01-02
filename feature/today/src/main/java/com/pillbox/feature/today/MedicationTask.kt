package com.pillbox.feature.today

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material3.HorizontalDivider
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
import com.pillbox.core.designsystem.component.BoardProgressBar
import com.pillbox.core.designsystem.component.EntrySymbol
import com.pillbox.core.designsystem.component.LightButtonStyle
import com.pillbox.core.designsystem.component.PillboxLightButton
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.medbox.MedicationGuidance
import com.pillbox.core.model.medbox.PillboxThumbnail
import com.pillbox.core.model.today.MedicationOverview
import java.time.LocalDate
import java.time.ZoneOffset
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
    nextReminder: LocalDate?,
    onOpenReminder: () -> Unit,
    onOpenRecord: () -> Unit,
) {
    val dose = medication as? MedicationOverview.Scheduled
    val warning = reminderWarning.takeIf { dose?.reminderTime != null }
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        TaskTitle(
            EntrySymbol.Medbox, "药盒",
            Modifier.clickable(role = Role.Button, onClickLabel = "打开药盒", onClick = onOpen),
        )
        if (dose != null && dose.canEdit) ReminderButton(dose, warning, nextReminder, onOpenReminder)
    }
    HorizontalDivider(color = PillboxColor.Divider.copy(alpha = .65f))
    FlowRow(
        Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier.clickable(role = Role.Button, onClickLabel = "打开药盒", onClick = onOpen)
                .heightIn(min = 48.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text("优思悦", style = MaterialTheme.typography.titleMedium, color = PillboxColor.OnSurface)
            val detail = when (medication) {
                MedicationOverview.NotConfigured -> "28 粒"
                MedicationOverview.NoPlanToday -> "今天没有计划"
                is MedicationOverview.Scheduled -> "第 ${medication.pillIndex} 粒 · ${medication.pillKind.label}"
            }
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant)
        }
        when {
            dose == null -> Unit
            dose.canUndo -> TaskLink("撤销记录", onUndo, UndoRecord)
            dose.canMark -> Row(
                Modifier.clickable(role = Role.Button, onClickLabel = "查看今天的记录选项", onClick = onOpenRecord)
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("今日未记录", style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant)
            }
            dose.takenAt == null -> Text(if (dose.notTaken) "仅可回看" else "未记录 · 仅可回看", style = MaterialTheme.typography.bodyMedium,
                color = PillboxColor.OnSurfaceVariant)
        }
    }
    // 结果占用原打卡按钮的位置，撤销放在上方的药片信息行，避免连续点击撤销刚写入的记录。
    when {
        dose == null || dose.canMark -> {
            val label = when (medication) {
                MedicationOverview.NotConfigured -> "创建药板"
                MedicationOverview.NoPlanToday -> "去药盒"
                is MedicationOverview.Scheduled -> "标记已服用"
            }
            PillboxLightButton(
                label, if (dose == null) onOpen else onMarkTaken,
                style = LightButtonStyle.Card, modifier = Modifier.fillMaxWidth(),
            )
        }
        dose.takenAt != null -> TakenDose(dose)
        dose.notTaken -> Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClickLabel = "查看今日记录", onClick = onOpenRecord)
                .semantics { liveRegion = LiveRegionMode.Polite },
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("未服用", style = MaterialTheme.typography.labelLarge, color = PillboxColor.OnSurface)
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
private fun ReminderButton(
    dose: MedicationOverview.Scheduled,
    warning: String?,
    nextReminder: LocalDate?,
    onOpen: () -> Unit,
) {
    val saved = dose.savedReminderTime?.format(ReminderClock)
    val enabled = dose.reminderTime != null
    val active = enabled && warning == null && nextReminder != null
    val label = when {
        saved == null -> "未设置提醒"
        !enabled -> "提醒已关闭"
        warning != null -> "提醒异常"
        nextReminder == null -> "暂无排期"
        nextReminder == dose.planDate -> saved
        nextReminder.toEpochDay() - dose.planDate.toEpochDay() == 1L -> "明天"
        else -> "${nextReminder.monthValue}月${nextReminder.dayOfMonth}日"
    }
    val state = when {
        saved == null -> "未设置提醒"
        !enabled -> "提醒已关闭，$saved"
        warning != null -> "提醒已开启，$saved，$warning"
        else -> "提醒已开启，$label"
    }
    Row(
        Modifier.clickable(role = Role.Button, onClick = onOpen)
            .semantics {
                contentDescription = "设置服药提醒"
                stateDescription = state
            }.heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val tint = if (active) PillboxColor.JournalRose else PillboxColor.OnSurfaceMuted
        Icon(
            if (active) Icons.Outlined.NotificationsActive else Icons.Outlined.NotificationsOff,
            contentDescription = null, modifier = Modifier.size(20.dp), tint = tint,
        )
        Text(label, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyMedium, color = tint)
        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(20.dp), tint = tint)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TakenDose(dose: MedicationOverview.Scheduled) {
    FlowRow(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.Center,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(Icons.Outlined.CheckCircle, null, Modifier.size(20.dp), tint = PillboxColor.Recorded)
            Text(
                "已服用", Modifier.width(IntrinsicSize.Max),
                style = MaterialTheme.typography.labelLarge, color = PillboxColor.Recorded,
            )
        }
        Text(
            dose.takenLabel(), Modifier.width(IntrinsicSize.Max),
            style = MaterialTheme.typography.bodyMedium, color = PillboxColor.JournalInk,
        )
    }
}

@Composable
internal fun YesterdayHint(date: LocalDate, onView: () -> Unit, onIgnore: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClick = onView)
                .clearAndSetSemantics { contentDescription = "昨天未记录，$date，查看" }
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "昨天未记录", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                color = PillboxColor.OnSurfaceVariant,
            )
            Text("查看", style = MaterialTheme.typography.labelLarge, color = PillboxColor.JournalRose)
        }
        IconButton(onClick = onIgnore, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Outlined.Close, "忽略昨天的提示", Modifier.size(18.dp), tint = PillboxColor.OnSurfaceVariant)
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
    val label = when {
        board.notTakenCount > 0 -> "本板已服用"
        board.todayIndex == null -> "当前药板已记录"
        else -> "本板已记录"
    }
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClickLabel = "查看药板", onClick = onOpenMedbox)
            .semantics {
                contentDescription = "药板缩略图，${board.startDate} 至 ${board.endDate}，" +
                    "共 ${board.pillCount} 粒，活性片 ${board.activeCount} 粒、安慰剂 ${board.placeboCount} 粒，" +
                    "已服用 $taken 粒，" + (if (board.notTakenCount > 0) "未服用 ${board.notTakenCount} 粒，" else "") +
                    "未记录 ${board.unrecordedCount} 粒，计划中 ${board.plannedCount} 粒"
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
