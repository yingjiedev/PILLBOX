package com.pillbox.feature.medbox

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.component.PillboxButton
import com.pillbox.core.designsystem.component.PillboxButtonStyle
import com.pillbox.core.designsystem.component.SevenColumnGrid
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.medbox.PillKind
import com.pillbox.core.model.medbox.PillSlot
import com.pillbox.core.model.medbox.PillboxView
import java.time.LocalDate

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BoardRecords(
    view: PillboxView,
    today: LocalDate,
    onOpenDate: (LocalDate) -> Unit,
    onShowRecords: () -> Unit,
) {
    val board = view.board ?: return
    val count = view.slots.count { it.log != null }
    Column(Modifier.fillMaxWidth().padding(bottom = 28.dp)) {
        FlowRow(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (view.isCurrent) "本板记录" else "已结束的药板",
                Modifier.semantics { heading() }, color = PillboxColor.OnSurface,
                style = MaterialTheme.typography.titleLarge,
            )
            PillboxButton(
                "全部记录", onShowRecords, style = PillboxButtonStyle.Text,
                trailingIcon = Icons.Outlined.ChevronRight,
            )
        }
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val separator = if (LocalDensity.current.fontScale > 1.5f) " –\n" else " – "
            Text(
                "${board.startDate.recordLabel(today)}$separator${board.endDate.recordLabel(today)}",
                color = PillboxColor.JournalInk, fontSize = 13.sp, lineHeight = 21.sp,
            )
            Text(
                "已服 $count / ${board.plannedCount} 粒",
                Modifier.clearAndSetSemantics { contentDescription = "本板共 ${board.plannedCount} 粒，已服用 $count 粒" },
                color = PillboxColor.JournalInk, fontSize = 13.sp, lineHeight = 21.sp,
            )
        }
        Spacer(Modifier.size(6.dp))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cellSize = with(LocalDensity.current) { (30.sp.toDp() + 14.dp).coerceAtLeast(48.dp) }
            if (board.plannedCount < 7) {
                FlowRow(Modifier.fillMaxWidth()) {
                    view.slots.forEach { slot ->
                        RecordCell(slot, today, Modifier.size(cellSize)) { onOpenDate(slot.date) }
                    }
                }
                return@BoxWithConstraints
            }
            // 窄屏优先保留七个完整触控区域，宽度有余量时与纸套两侧对齐。
            val inset = ((maxWidth - cellSize * 7) / 2).coerceIn(0.dp, 6.dp)
            Box(Modifier.padding(horizontal = inset)) {
                SevenColumnGrid(
                    minCellWidth = cellSize,
                    selectedColumn = board.indexOf(today)?.let { (it - 1) % 7 },
                ) {
                    Column {
                        view.slots.chunked(7).forEachIndexed { row, slots ->
                            Row(Modifier.fillMaxWidth().drawBehind {
                                if (row > 0) {
                                    drawLine(
                                        PillboxColor.Accent.copy(alpha = .56f), Offset.Zero, Offset(size.width, 0f),
                                        1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(1.dp.toPx(), 3.dp.toPx())),
                                    )
                                }
                            }) {
                                slots.forEach { slot ->
                                    RecordCell(slot, today, Modifier.weight(1f).heightIn(min = cellSize)) { onOpenDate(slot.date) }
                                }
                                repeat(7 - slots.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }
        FlowRow(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(28.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val active = minOf(board.activeCount, board.plannedCount)
            PillKey(if (active == 1) "第 1 粒  活性片" else "1–$active 粒  活性片", active = true)
            if (board.plannedCount > active) {
                val label = if (active + 1 == board.plannedCount) "第 ${active + 1}" else "${active + 1}–${board.plannedCount}"
                PillKey("$label 粒  安慰剂", active = false)
            }
        }
    }
}

@Composable
private fun RecordCell(slot: PillSlot, today: LocalDate, modifier: Modifier, onClick: () -> Unit) {
    val current = slot.date == today
    val actual = slot.log?.actualTime()
    val unrecorded = slot.date < today && !slot.recorded
    val action = when {
        !slot.editable -> "查看服药记录"
        slot.recorded -> "更正服药记录"
        unrecorded -> "补记服药记录"
        else -> "查看服药记录"
    }
    Box(
        modifier.clickable(role = Role.Button, onClickLabel = action, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = buildString {
                    append("第 ${slot.index} 粒，${slot.date}，${slot.kind.label}，${slot.status(today)}")
                    if (actual != null) append("，实际时间 ${actual.toLocalDate()} ${actual.format(clockFormat)}")
                    if (!slot.editable && slot.date <= today) append("，只读")
                }
                if (current) stateDescription = "今天"
            }
            .drawBehind {
                val r = size.minDimension * .36f
                if (current) {
                    drawCircle(PillboxColor.JournalRose, r, style = Stroke(1.8.dp.toPx()))
                    drawCircle(PillboxColor.JournalSelection, r - 3.dp.toPx())
                    drawCircle(PillboxColor.JournalRose.copy(alpha = .45f), r - 3.dp.toPx(), style = Stroke(1.dp.toPx()))
                }
                if (actual != null) drawCircle(PillboxColor.Recorded, r * .76f)
                if (slot.notTaken) drawCircle(PillboxColor.JournalSelection, r * .76f)
                if (unrecorded) {
                    drawCircle(PillboxColor.OnSurfaceMuted, r * .84f, style = Stroke(
                        1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx())),
                    ))
                }
                if (slot.kind == PillKind.PLACEBO) {
                    val y = center.y + if (current) r + 3.dp.toPx() else r * .84f
                    drawLine(PillboxColor.OnSurfaceMuted, Offset(center.x - r * .7f, y), Offset(center.x + r * .7f, y), 1.6.dp.toPx())
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (actual != null) {
            Icon(Icons.Outlined.Check, null, Modifier.size(19.dp), tint = Color.White)
        } else if (slot.notTaken) {
            Icon(Icons.Outlined.Remove, null, Modifier.size(22.dp), tint = PillboxColor.Accent)
        } else {
            Text(
                slot.index.toString(), fontFamily = FontFamily.Serif, fontSize = 20.sp, lineHeight = 25.sp,
                color = if (current) PillboxColor.JournalRose else PillboxColor.OnSurface,
            )
        }
    }
}

@Composable
private fun PillKey(label: String, active: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            label, color = PillboxColor.OnSurfaceVariant, style = MaterialTheme.typography.bodySmall,
            textDecoration = if (active) TextDecoration.None else TextDecoration.Underline,
        )
    }
}
