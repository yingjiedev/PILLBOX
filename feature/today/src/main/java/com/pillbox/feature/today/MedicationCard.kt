package com.pillbox.feature.today

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.component.BoardProgressBar
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.medbox.MedicationGuidance
import com.pillbox.core.model.medbox.PillboxThumbnail
import com.pillbox.core.model.today.MedicationOverview
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun MedicationCard(
    medication: MedicationOverview,
    onMarkTaken: () -> Unit,
    onUndo: () -> Unit,
    onOpenMedbox: () -> Unit,
    onOpenDate: (LocalDate) -> Unit,
    reminderWarning: String?,
    onOpenReminder: () -> Unit,
) {
    Column {
        BoxWithConstraints(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
                .background(PillboxColor.HeroStart)
                .border(1.dp, Color.White, MaterialTheme.shapes.large),
        ) {
            val illustrated = with(LocalDensity.current) { maxWidth >= 306.sp.toDp() }
            if (illustrated) {
                Image(
                    painterResource(R.drawable.today_butterfly),
                    contentDescription = null,
                    modifier = Modifier.matchParentSize(),
                    contentScale = ContentScale.FillWidth,
                    alignment = Alignment.TopCenter,
                    alpha = .86f,
                )
            }
            val minHeight = if (illustrated) (maxWidth / 1.7f).coerceIn(206.dp, 285.dp) else 0.dp
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(min = minHeight)
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                if (medication is MedicationOverview.Scheduled) {
                    DoseSummary(medication, reminderWarning, onOpenReminder, Modifier.padding(bottom = 14.dp))
                    when {
                        medication.canMark -> Action("标记已服用", onMarkTaken)
                        medication.takenAt != null -> TakenTime(medication, onUndo)
                        else -> Text("这一天的记录只能回看，不能再修改。", color = PillboxColor.OnSurfaceVariant)
                    }
                } else {
                    val setup = medication == MedicationOverview.NotConfigured
                    Column(
                        Modifier.padding(bottom = 14.dp)
                            .fillMaxWidth(if (illustrated) .53f else 1f),
                        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                    ) {
                        Text(if (setup) "优思悦 · 28 粒" else "优思悦", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (setup) "还没有设置药板" else "今天没有计划",
                            style = MaterialTheme.typography.headlineMedium,
                        )
                    }
                    if (setup) {
                        Text("经期和专注可独立使用", style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant)
                    }
                    Action(if (setup) "去设置药板" else "去药盒", onOpenMedbox)
                }
            }
        }

        medication.backfillDate?.let { date ->
            val label = date.format(DateTimeFormatter.ofPattern("uuuu 年 M 月 d 日", Locale.CHINA))
            TextButton(
                onClick = { onOpenDate(date) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text("${label}未记录，去补记", textAlign = TextAlign.Center) }
            Text(
                MedicationGuidance.TEXT,
                style = MaterialTheme.typography.bodySmall,
                color = PillboxColor.OnSurfaceMuted,
                modifier = Modifier.padding(horizontal = 10.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DoseSummary(
    dose: MedicationOverview.Scheduled,
    reminderWarning: String?,
    onOpenReminder: () -> Unit,
    modifier: Modifier,
) {
    Column(
        modifier = modifier.padding(start = 4.dp, top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Text("优思悦 · ${dose.pillKind.label}", style = MaterialTheme.typography.titleMedium)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                buildAnnotatedString {
                    append("第 ")
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = 49.sp)) {
                        append(dose.pillIndex.toString())
                    }
                    append(" 粒")
                },
                style = MaterialTheme.typography.titleLarge.copy(lineHeight = 50.sp),
            )
            Text(
                if (dose.takenAt != null) "已服用" else "未记录",
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        val warning = reminderWarning.takeIf { dose.reminderTime != null }
        Row(
            modifier = if (warning == null) Modifier else Modifier
                .clickable(role = Role.Button, onClickLabel = "设置服药提醒", onClick = onOpenReminder)
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(Icons.Outlined.Notifications, null, Modifier.size(23.dp), tint = PillboxColor.Period)
            Column {
                if (warning == null) {
                    Text(reminderText(dose.reminderTime), style = MaterialTheme.typography.bodyLarge)
                } else {
                    Text("设定时间  ${dose.reminderTime?.format(DateTimeFormatter.ofPattern("HH:mm"))}", style = MaterialTheme.typography.bodyLarge)
                    Text(warning, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun Action(label: String, onClick: () -> Unit) {
    Text(
        label,
        modifier = Modifier.fillMaxWidth().clip(CircleShape)
            .background(PillboxColor.Action).border(1.dp, Color.White, CircleShape)
            .clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        style = MaterialTheme.typography.titleMedium,
        fontSize = 20.sp,
        textAlign = TextAlign.Center,
        color = PillboxColor.OnAction,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TakenTime(dose: MedicationOverview.Scheduled, onUndo: () -> Unit) {
    // 确认结果占用原按钮的高度，撤销单独靠右，避免双击中部立即撤销。
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        TakenReceipt(dose)
        if (dose.canUndo) {
            TextButton(onClick = onUndo, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("撤销记录")
            }
        }
    }
}

@Composable
private fun TakenReceipt(dose: MedicationOverview.Scheduled) {
    Row(
        Modifier.background(Color.White.copy(alpha = .78f), CircleShape)
            .heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        Icon(Icons.Outlined.CheckCircle, null, tint = PillboxColor.OnAccentContainer)
        Text(
            "已于 ${formatClock(requireNotNull(dose.takenAt), dose.offsetMinutes)} 服用",
            style = MaterialTheme.typography.titleMedium,
            color = PillboxColor.OnAction,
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
