package com.pillbox.feature.medbox

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.PillboxCard
import com.pillbox.core.designsystem.component.PillboxHeader
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.clock.Clock
import com.pillbox.core.model.medbox.MedicationGuidance
import com.pillbox.core.model.medbox.PillBoard
import com.pillbox.core.model.medbox.PillSlot
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.medbox.PillboxView
import com.pillbox.core.model.reminder.ReminderControl
import java.time.LocalDate
import java.time.format.DateTimeFormatter

internal const val MEDICATION_GUIDANCE = MedicationGuidance.TEXT

@Composable
fun MedboxScreen(
    view: PillboxView,
    module: PillboxService,
    clock: Clock,
    today: LocalDate,
    requestedDate: LocalDate?,
    onOpenDate: (LocalDate) -> Unit,
    onOpenCurrentBoard: () -> Unit,
    modifier: Modifier = Modifier,
    reminder: ReminderControl? = null,
) {
    val board = view.board
    var selectedDate by rememberSaveable(requestedDate) { mutableStateOf(requestedDate?.toString()) }
    var showBoardEditor by rememberSaveable { mutableStateOf(false) }

    // 今天的那一粒可能属于刚换下的上一块板；它不在当前板网格里，但「今天」按钮仍能定位并补记。
    val todaySlot = view.todaySlot
    val selectedSlot = view.slots.firstOrNull { it.date.toString() == selectedDate }
        ?: todaySlot?.takeIf { it.date.toString() == selectedDate }

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PillboxHeader(title = "药盒", subtitle = board.subtitle())
        if (requestedDate != null && !view.hasRequestedDate) {
            Text("$requestedDate 没有服药计划", style = MaterialTheme.typography.bodyMedium)
        }
        if (board == null) {
            PillboxCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("还没有设置药板", style = MaterialTheme.typography.titleMedium)
                    Button(onClick = { showBoardEditor = true }) { Text("建立药板") }
                }
            }
        } else {
            PillboxCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        if (view.isCurrent) "当前药板" else "已结束的药板",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text("${board.startDate} 至 ${board.endDate}", style = MaterialTheme.typography.bodyMedium)
                    if (view.isCurrent) {
                        if (todaySlot != null) {
                            Button(onClick = { selectedDate = todaySlot.date.toString() }) {
                                Text("今天 · 第 ${todaySlot.index} 粒 · ${todaySlot.status(today)}")
                            }
                        } else {
                            Text("当前药板今天没有计划", style = MaterialTheme.typography.bodyMedium)
                        }
                    } else {
                        TextButton(onClick = onOpenCurrentBoard) { Text("返回当前药板") }
                    }
                    PillGrid(view.slots, today, selectedSlot?.date) { selectedDate = it.toString() }
                    if (view.canStartNextBoard) {
                        Button(onClick = { showBoardEditor = true }) { Text("确认下一板") }
                    }
                }
            }
            if (view.history.any { it.id != board.id }) {
                PillboxCard {
                    Column(Modifier.padding(16.dp)) {
                        Text("历史药板", style = MaterialTheme.typography.titleMedium)
                        view.history.filterNot { it.id == board.id }.forEach { historyBoard ->
                            TextButton(onClick = { onOpenDate(historyBoard.startDate) }) {
                                Text("${historyBoard.startDate} 至 ${historyBoard.endDate}")
                            }
                        }
                    }
                }
            }
        }
        Text(MEDICATION_GUIDANCE, style = MaterialTheme.typography.bodySmall, color = PillboxColor.OnSurfaceVariant)
        // 没有药板时提醒不会有任何排期，先让用户建立药板再设置提醒。
        if (board != null) {
            reminder?.let { ReminderCard(control = it) }
        }
    }

    if (showBoardEditor) {
        BoardEditor(
            previous = board,
            today = today,
            module = module,
            onClose = { showBoardEditor = false },
            onSaved = {
                showBoardEditor = false
                selectedDate = null
                if (requestedDate != null) onOpenCurrentBoard()
            },
        )
    }

    if (selectedSlot != null) {
        PillDetails(
            slot = selectedSlot,
            today = today,
            module = module,
            clock = clock,
            onClose = { selectedDate = null },
        )
    }
}

/** 按药板实际粒数描述药板，避免文案与模型脱节。 */
private fun PillBoard?.subtitle(): String {
    val board = this ?: return "先建立药板，再逐日记录服药"
    val placebo = board.pillCount - board.activeCount
    return "优思悦 · ${board.pillCount} 粒装 · ${board.activeCount} 粒活性片和 $placebo 粒安慰剂"
}

@Composable
private fun PillGrid(
    slots: List<PillSlot>,
    today: LocalDate,
    selectedDate: LocalDate?,
    onSelect: (LocalDate) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val preferredWidth = 78.dp * LocalDensity.current.fontScale
        val columns = (maxWidth / preferredWidth).toInt().coerceIn(1, 4)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            slots.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { slot ->
                        PillCell(slot, today, selectedDate == slot.date, { onSelect(slot.date) }, Modifier.weight(1f))
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun PillCell(slot: PillSlot, today: LocalDate, selected: Boolean, onSelect: () -> Unit, modifier: Modifier) {
    val isToday = slot.date == today
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.heightIn(min = 48.dp),
        shape = MaterialTheme.shapes.medium,
        color = if (selected) colors.primaryContainer else colors.surface,
        border = if (isToday || selected) BorderStroke(2.dp, colors.primary) else BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(
            Modifier.selectable(selected = selected, onClick = onSelect).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text("第 ${slot.index} 粒", style = MaterialTheme.typography.labelLarge)
            Text(
                text = "${slot.date.monthValue}/${slot.date.dayOfMonth}" + if (isToday) " 今天" else "",
                modifier = Modifier.clearAndSetSemantics {
                    contentDescription = if (isToday) "今天，${slot.date}" else slot.date.toString()
                },
                style = MaterialTheme.typography.bodySmall,
            )
            Text(slot.kind.label, style = MaterialTheme.typography.bodySmall)
            Text(slot.status(today), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun PillDetails(
    slot: PillSlot,
    today: LocalDate,
    module: PillboxService,
    clock: Clock,
    onClose: () -> Unit,
) {
    var showRecordEditor by rememberSaveable(slot.date) { mutableStateOf(false) }
    var error by rememberSaveable(slot.date) { mutableStateOf<String?>(null) }
    val log = slot.log
    // 可写与否由药盒模块给出：刚换板的上一块板在最后一天仍可补记。
    val canEdit = slot.editable && slot.date <= today
    if (showRecordEditor && canEdit) {
        RecordEditor(slot, clock, module, onClose = { showRecordEditor = false })
        return
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("第 ${slot.index} 粒 · ${slot.kind.label}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("计划日期 ${slot.date}")
                Text(slot.status(today))
                if (log != null) {
                    Text("实际服用 ${log.actualTime().format(DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss"))}")
                }
                if (canEdit) {
                    if (log != null) {
                        TextButton(onClick = { error = module.undo(slot.date).errorText() }) { Text("撤销记录") }
                    }
                    Text(MEDICATION_GUIDANCE, style = MaterialTheme.typography.bodySmall)
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            if (canEdit) {
                val label = when {
                    log != null -> "更正时间"
                    slot.date == today -> "标记已服用"
                    else -> "补记服药"
                }
                TextButton(onClick = {
                    error = null
                    if (log == null && slot.date == clock.today()) {
                        error = module.markTaken(slot.date).errorText()
                    } else {
                        showRecordEditor = true
                    }
                }) { Text(label) }
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("关闭") } },
    )
}

private fun PillSlot.status(today: LocalDate): String = when {
    log != null -> "已服用"
    date > today -> "计划中"
    else -> "未记录"
}
