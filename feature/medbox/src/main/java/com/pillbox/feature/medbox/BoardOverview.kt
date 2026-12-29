package com.pillbox.feature.medbox

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.component.BoardProgressBar
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxPrimaryButton
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.medbox.PillKind
import com.pillbox.core.model.medbox.PillSlot
import com.pillbox.core.model.medbox.PillboxView
import com.pillbox.core.model.reminder.dailyReminderLabel
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val clockFormat = DateTimeFormatter.ofPattern("HH:mm")

@Composable
internal fun BoardOverview(
    view: PillboxView,
    today: LocalDate,
    onOpenDate: (LocalDate) -> Unit,
    onShowBoard: () -> Unit,
    onReminder: (() -> Unit)?,
    reminderState: ReminderUiState?,
    onMark: ((LocalDate) -> String?)?,
) {
    val board = view.board ?: return
    val count = view.slots.count { it.log != null }
    val current = view.todaySlot?.takeIf { view.isCurrent }
    val recent = view.slots.filter { it.date <= today && it.date != current?.date }
        .takeLast(if (current == null) 3 else 2).asReversed()
    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val separator = if (LocalDensity.current.fontScale > 1.4f) " –\n" else " – "
        Text("${board.startDate.recordLabel(today)}$separator${board.endDate.recordLabel(today)}",
            color = PillboxColor.OnSurfaceVariant)
        Text(
            buildAnnotatedString {
                append("本板已服 ")
                withStyle(SpanStyle(fontSize = 26.sp)) { append(count.toString()) }
                append(" / ${board.pillCount} 粒")
            },
            style = MaterialTheme.typography.titleMedium.copy(lineHeight = 32.sp),
            modifier = Modifier.clearAndSetSemantics {
                contentDescription = "本板共 ${board.pillCount} 粒，已服用 $count 粒"
            },
        )
        key(board.id) { BoardProgressBar(count, board.pillCount) }
        if (view.isCurrent && current == null) Text("当前药板今天没有计划")
    }
    if (current != null || recent.isNotEmpty()) {
        PillboxCard {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(12.dp)) {
                val stacked = with(LocalDensity.current) { fontScale > 1.25f || maxWidth < 300.sp.toDp() }
                Column {
                    current?.let { slot ->
                        TimelineRow(slot, today, stacked, slot.boardId != board.id, onMark) { onOpenDate(slot.date) }
                    }
                    recent.forEach { slot ->
                        TimelineRow(slot, today, stacked, false, null) { onOpenDate(slot.date) }
                    }
                    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onShowBoard)
                        .heightIn(min = 48.dp).padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("查看全部记录", style = MaterialTheme.typography.titleMedium, color = PillboxColor.Accent)
                        Icon(Icons.Outlined.ChevronRight, null)
                    }
                }
            }
        }
    }
    if (view.isCurrent && onReminder != null) {
        val settings = view.reminderSettings
        val activeTime = settings.time?.takeIf { settings.enabled }
        val warning = reminderState?.warning?.takeIf { activeTime != null }
        val failed = activeTime != null && reminderState?.canRetry == true
        PillboxCard {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = "设置服药提醒", onClick = onReminder)
                    .heightIn(min = 60.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Notifications, null, tint = PillboxColor.Accent)
                    Column(Modifier.weight(1f)) {
                        if (settings.time != null && warning == null) {
                            Text("每日提醒", style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant)
                        }
                        Text(
                            if (warning != null) "设定时间  ${activeTime?.format(clockFormat)}"
                            else dailyReminderLabel(settings.time, settings.enabled),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (warning != null) Text(if (failed) "时间已保存，提醒未安排" else warning,
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    }
                    if (!failed) Icon(Icons.Outlined.ChevronRight, null)
                }
                if (failed) {
                    TextButton(onClick = { reminderState?.retry() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("重试") }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TimelineRow(
    slot: PillSlot,
    today: LocalDate,
    stacked: Boolean,
    previous: Boolean,
    onMark: ((LocalDate) -> String?)?,
    onClick: () -> Unit,
) {
    val current = slot.date == today
    val actual = slot.log?.actualTime()
    val time = actual?.let {
        val prefix = if (it.toLocalDate() == slot.date) "" else it.toLocalDate().recordLabel(today) + " "
        prefix + it.format(clockFormat)
    }
    val status = slot.status(today)
    val marker = when {
        current && previous -> "今天 · 上一板"
        current -> "今天"
        slot.date == today.minusDays(1) -> "昨天"
        else -> null
    }
    val action = when {
        !slot.editable -> "查看"
        actual != null -> "更正"
        !current -> "补记"
        else -> "查看"
    }
    val label = if (current) "$marker · 第 ${slot.index} 粒 · $status" else
        "服药记录，${slot.date}，第 ${slot.index} 粒，${slot.kind.label}，" +
            if (actual == null) status else "已服用，实际时间 ${actual.toLocalDate()} ${actual.format(clockFormat)}"
    var error by remember(slot) { mutableStateOf<String?>(null) }
    val dateWidth = if (stacked) 0.dp else 66.dp
    val contentStart = dateWidth + 28.dp
    Box(Modifier.fillMaxWidth().drawBehind {
        val x = (dateWidth + 12.dp).toPx()
        drawLine(PillboxColor.Action, Offset(x, if (current) 26.dp.toPx() else 0f),
            Offset(x, size.height), 2.dp.toPx())
    }) {
        if (current) {
            Box(Modifier.matchParentSize().padding(start = contentStart, top = 4.dp, bottom = 4.dp)
                .background(PillboxColor.PeriodContainer.copy(alpha = .5f), MaterialTheme.shapes.medium))
        }
        Column(Modifier.fillMaxWidth()) {
            // 日期和内容共用一个详情入口。打卡按钮是独立的触控和读屏目标。
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "${action}服药记录", onClick = onClick)
                .clearAndSetSemantics {
                    val description = if (current) {
                        "$label，${slot.date}，${slot.kind.label}" + (time?.let { "，实际时间 $it" } ?: "")
                    } else label
                    contentDescription = if (slot.editable) description else "$description，只读"
                }
                .heightIn(min = 56.dp).padding(vertical = if (current) 16.dp else 10.dp)) {
                if (!stacked) {
                    Column(Modifier.width(dateWidth)) {
                        marker?.let { Text(it, style = MaterialTheme.typography.titleMedium,
                            color = if (current) PillboxColor.Accent else PillboxColor.OnSurface) }
                        Text(slot.date.recordLabel(today), style = MaterialTheme.typography.bodySmall)
                    }
                }
                Box(Modifier.width(24.dp)) {
                    Icon(when {
                        actual != null -> Icons.Filled.CheckCircle
                        current -> Icons.Outlined.RadioButtonChecked
                        else -> Icons.Outlined.RadioButtonUnchecked
                    }, null, Modifier.size(20.dp).align(Alignment.TopCenter)
                        .background(Color.White, CircleShape), tint = PillboxColor.Accent)
                }
                Row(Modifier.weight(1f).padding(start = 4.dp).padding(horizontal = if (current) 12.dp else 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (stacked) Text(listOfNotNull(marker, slot.date.recordLabel(today)).joinToString(" · "))
                        Text("第 ${slot.index} 粒" + if (current) " · ${slot.kind.label}" else "",
                            style = MaterialTheme.typography.titleMedium)
                        Text(if (current) "优思悦" else "优思悦 · ${slot.kind.label}",
                            style = MaterialTheme.typography.bodySmall, color = PillboxColor.OnSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                            Text(status, Modifier.border(1.dp, PillboxColor.Accent, CircleShape)
                                .padding(8.dp, 2.dp), style = MaterialTheme.typography.labelMedium, color = PillboxColor.Accent)
                            if (time != null) Text(time, style = MaterialTheme.typography.bodyMedium)
                            if (!slot.editable) Text("只读", style = MaterialTheme.typography.bodySmall, color = PillboxColor.OnSurfaceMuted)
                        }
                        if (stacked) TimelineAction(action, Modifier.align(Alignment.End))
                    }
                    if (!stacked) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            if (current) BoardIllustration(slot.kind == PillKind.PLACEBO)
                            TimelineAction(action)
                        }
                    }
                }
            }
            if (current && actual == null && onMark != null && slot.editable) {
                Column(Modifier.padding(start = contentStart + 12.dp, end = 12.dp, bottom = 16.dp)) {
                    PillboxPrimaryButton("标记已服用", { error = onMark(slot.date) })
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
}

@Composable
private fun TimelineAction(label: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = PillboxColor.Accent)
        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = PillboxColor.Accent)
    }
}

private fun LocalDate.recordLabel(today: LocalDate): String =
    if (year == today.year) "${monthValue}月${dayOfMonth}日" else "${year}年${monthValue}月${dayOfMonth}日"

/** 仅药盒页使用。 */
@Composable
private fun BoardIllustration(placebo: Boolean) {
    Canvas(Modifier.size(54.dp)) {
        val r = size.minDimension * .38f
        val light = center - Offset(r * .34f, r * .45f)
        drawCircle(
            Brush.radialGradient(listOf(Color(0x4FD77A91), Color.Transparent), center, r * 1.37f),
            radius = r * 1.37f, center = center + Offset(0f, 8.dp.toPx()),
        )
        drawCircle(
            Brush.radialGradient(if (placebo) listOf(Color.White, PillboxColor.Outline) else listOf(Color.White, Color(0xFFFFDDEA), Color(0xFFF19AB6), Color(0xFFFFE8F4)), light, r * 1.5f),
            radius = r,
        )
        drawCircle(Color.White.copy(alpha = .9f), r, style = Stroke(width = 1.dp.toPx()))
        val groove = Offset(.56f * r, -.71f * r)
        drawLine(Color(0x66D06582), center - groove, center + groove, 3.dp.toPx(), StrokeCap.Round)
        val shine = Offset(1.3.dp.toPx(), 1.dp.toPx())
        drawLine(Color.White.copy(alpha = .8f), center - groove + shine, center + groove + shine, 1.dp.toPx(), StrokeCap.Round)
    }
}
