package com.pillbox.feature.medbox

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.medbox.PillSlot
import com.pillbox.core.model.medbox.PillboxView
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
    reminderWarning: String?,
) {
    val board = view.board ?: return
    val count = view.slots.count { it.log != null }
    val reminder = view.reminderSettings.time?.takeIf { view.reminderSettings.enabled }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (view.isCurrent) {
            val action = if (onReminder == null) Modifier else Modifier
                .clickable(role = Role.Button, onClickLabel = "设置服药提醒", onClick = onReminder)
                .heightIn(min = 48.dp)
            Row(
                modifier = Modifier.fillMaxWidth().then(action),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Outlined.Notifications, null, tint = PillboxColor.Period)
                Column(Modifier.weight(1f)) {
                    if (reminder != null && reminderWarning != null) {
                        Text("设定时间  ${reminder.format(clockFormat)}")
                        Text(reminderWarning, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    } else {
                        Text(if (reminder == null) "未设置每日提醒" else "每日提醒  ${reminder.format(clockFormat)}")
                    }
                }
                if (onReminder != null) Icon(Icons.Outlined.ChevronRight, null, tint = PillboxColor.OnSurfaceVariant)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("优思悦", style = MaterialTheme.typography.headlineMedium)
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(fontSize = 46.sp)) { append(count.toString()) }
                        append(" / ${board.pillCount} 粒")
                    },
                    style = MaterialTheme.typography.titleLarge.copy(lineHeight = 54.sp),
                    modifier = Modifier.clearAndSetSemantics {
                        contentDescription = "本板共 ${board.pillCount} 粒，已服用 $count 粒"
                    },
                )
            }
            if (LocalDensity.current.fontScale <= 1.3f) BoardIllustration()
        }
        key(board.id) { BoardProgressBar(count, board.pillCount) }
        val slot = view.todaySlot
        if (view.isCurrent && slot != null) {
            val label = if (slot.boardId == board.id) "今天" else "今天 · 上一板"
            Text(
                "$label · 第 ${slot.index} 粒 · ${slot.status(today)}",
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .clickable(role = Role.Button) { onOpenDate(slot.date) }
                    .padding(vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = PillboxColor.OnSurfaceVariant,
            )
        } else if (view.isCurrent) {
            Text("当前药板今天没有计划", color = PillboxColor.OnSurfaceVariant)
        }
    }
    val recent = view.slots.filter { it.date <= today }.takeLast(3).asReversed()
    if (recent.isNotEmpty()) {
        PillboxCard {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 6.dp)) {
                Text("服药记录", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(vertical = 8.dp))
                recent.forEach { slot ->
                    RecentRecord(slot, today) { onOpenDate(slot.date) }
                    HorizontalDivider(color = PillboxColor.Divider)
                }
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onShowBoard)
                        .heightIn(min = 52.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("查看药板", style = MaterialTheme.typography.titleMedium)
                    Icon(Icons.Outlined.ChevronRight, null, tint = PillboxColor.OnSurfaceMuted)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecentRecord(slot: PillSlot, today: LocalDate, onClick: () -> Unit) {
    val actual = slot.log?.actualTime()
    val time = actual?.format(clockFormat)
    val label = if (actual != null && actual.toLocalDate() != slot.date) {
        "${actual.toLocalDate().recordLabel(today)} $time"
    } else time ?: slot.status(today)
    FlowRow(
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = "服药记录，${slot.date}，第 ${slot.index} 粒，${slot.kind.label}，" +
                    if (actual == null) slot.status(today) else "已服用，实际时间 ${actual.toLocalDate()} $time"
            }
            .heightIn(min = 48.dp).padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(slot.date.recordLabel(today))
        Text("第 ${slot.index} 粒")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, Modifier.weight(1f, fill = false), color = PillboxColor.OnSurfaceVariant)
            Icon(
                if (actual == null) Icons.Outlined.RadioButtonUnchecked else Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = if (actual == null) PillboxColor.OnSurfaceMuted else Color(0xFF26805A),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

private fun LocalDate.recordLabel(today: LocalDate): String =
    if (year == today.year) "${monthValue}月${dayOfMonth}日" else "${year}年${monthValue}月${dayOfMonth}日"

/** 仅药盒页使用。 */
@Composable
private fun BoardIllustration() {
    Canvas(Modifier.size(104.dp)) {
        val r = size.minDimension * .38f
        val light = center - Offset(r * .34f, r * .45f)
        drawCircle(
            Brush.radialGradient(listOf(Color(0x4FD77A91), Color.Transparent), center, r * 1.37f),
            radius = r * 1.37f, center = center + Offset(0f, 8.dp.toPx()),
        )
        drawCircle(
            Brush.radialGradient(listOf(Color.White, Color(0xFFFFDDEA), Color(0xFFF19AB6), Color(0xFFFFE8F4)), light, r * 1.5f),
            radius = r,
        )
        drawCircle(Color.White.copy(alpha = .9f), r, style = Stroke(width = 1.dp.toPx()))
        val groove = Offset(.56f * r, -.71f * r)
        drawLine(Color(0x66D06582), center - groove, center + groove, 3.dp.toPx(), StrokeCap.Round)
        val shine = Offset(1.3.dp.toPx(), 1.dp.toPx())
        drawLine(Color.White.copy(alpha = .8f), center - groove + shine, center + groove + shine, 1.dp.toPx(), StrokeCap.Round)
    }
}
