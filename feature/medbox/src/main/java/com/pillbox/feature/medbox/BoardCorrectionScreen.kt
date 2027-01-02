package com.pillbox.feature.medbox

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.pillbox.core.designsystem.component.CalendarDateField
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.medbox.BoardCorrection
import com.pillbox.core.model.medbox.PillBoard
import com.pillbox.core.model.medbox.PillKind
import com.pillbox.core.model.medbox.PillboxService
import java.time.LocalDate

private enum class EditDate(val label: String) { ANCHOR("对应日期"), START("药板首日") }

@Composable
internal fun BoardCorrectionScreen(
    board: PillBoard,
    today: LocalDate,
    module: PillboxService,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val initial = today.coerceIn(board.startDate, board.endDate)
    var anchor by rememberSaveable(board.id) { mutableStateOf(initial) }
    var index by rememberSaveable(board.id) { mutableIntStateOf(checkNotNull(board.indexOf(initial))) }
    var editing by rememberSaveable(board.id) { mutableStateOf<EditDate?>(null) }
    var confirming by remember(board.id) { mutableStateOf<BoardCorrection?>(null) }
    var failure by remember(board.id) { mutableStateOf<String?>(null) }
    val preview = (module.previewBoardCorrection(board.id, anchor, index) as? WriteResult.Ok)?.value
    val corrected = preview?.corrected
    val count = module.boardView(null, today).slots.count { it.log != null }

    fun save(change: BoardCorrection) {
        confirming = null
        when (val result = module.confirmBoardCorrection(change)) {
            is WriteResult.Ok -> onSaved()
            is WriteResult.Error -> failure = if (result.reason == WriteResult.Reason.WRITE_FAILED) {
                "保存失败，请重试。"
            } else {
                "计划或记录已变化，请重新核对。"
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let {
                WindowCompat.getInsetsController(it, view).isAppearanceLightStatusBars = true
            }
        }
        Column(
            Modifier.fillMaxSize().background(PillboxColor.BackgroundTop).safeDrawingPadding()
                .semantics { paneTitle = "更正药板" }.verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
        ) {
            Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回药盒")
                }
                Text("更正药板", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            }
            CorrectionHeader(anchor, today, board, index) { editing = EditDate.ANCHOR }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = PillboxColor.Action)
            CorrectionWeeks(board, index) {
                index = it
                failure = null
            }
            Column(Modifier.padding(horizontal = 16.dp)) {
                HorizontalDivider(color = PillboxColor.Action)
                ChangeRow("首日", board.startDate.recordLabel(today), corrected?.startDate?.recordLabel(today)) {
                    editing = EditDate.START
                }
                ChangeRow("末日", board.endDate.recordLabel(today), corrected?.endDate?.recordLabel(today))
                if (anchor != today && preview != null) {
                    ChangeRow("今天", pillLabel(preview.originalTodayIndex), pillLabel(preview.correctedTodayIndex))
                }
                RecordChanges(preview, today, count, failure)
                Button(
                    enabled = preview?.canConfirm == true && corrected != board,
                    onClick = {
                        if (preview != null) {
                            if (preview.affectedRecords.isEmpty()) save(preview) else confirming = preview
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PillboxColor.Accent, contentColor = PillboxColor.OnAccent),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                ) { Text("保存更正", style = MaterialTheme.typography.titleMedium) }
            }
        }

        editing?.let { field ->
            val value = if (field == EditDate.START) corrected?.startDate ?: board.startDate else anchor
            CorrectionDateDialog(field, value, onDismiss = { editing = null }) { date ->
                // 指定新的首日后尽量保持正在核对的日期；原日期落出新板则改看第 1 粒。
                if (field == EditDate.START) {
                    val candidate = module.previewBoardCorrection(board.id, date)
                    val position = (candidate as? WriteResult.Ok)?.value?.corrected?.indexOf(anchor)
                    if (position == null) anchor = date
                    index = position ?: 1
                } else {
                    index = corrected?.indexOf(date) ?: index
                    anchor = date
                }
                failure = null
                editing = null
            }
        }
        confirming?.let { change ->
            AlertDialog(
                onDismissRequest = { confirming = null },
                title = { Text("核对已有记录") },
                text = { Text("更正后有 ${change.affectedRecords.size} 条记录的粒序会变化。记录日期和实际服用时间保持不变。") },
                confirmButton = {
                    TextButton(onClick = { save(change) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("确认更正") }
                },
                dismissButton = {
                    TextButton(onClick = { confirming = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text("返回核对") }
                },
            )
        }
    }
}

private fun pillLabel(index: Int?): String = if (index == null) "无计划" else "第${index}粒"

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CorrectionHeader(anchor: LocalDate, today: LocalDate, board: PillBoard, index: Int, onEdit: () -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onEdit)
                    .semantics { contentDescription = "修改对应日期" },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Outlined.CalendarToday, null, Modifier.size(22.dp), tint = PillboxColor.Accent)
                val date = anchor.recordLabel(today) + if (anchor == today) " · 今天" else ""
                Text(date, fontWeight = FontWeight.Bold, fontSize = 21.sp, lineHeight = 29.sp)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(pillLabel(board.indexOf(anchor)) + " →", fontSize = 21.sp, fontWeight = FontWeight.Bold, lineHeight = 29.sp)
                Text(pillLabel(index), fontSize = 21.sp, fontWeight = FontWeight.Bold, lineHeight = 29.sp, color = PillboxColor.Accent)
            }
        }
        Text(
            "选择对应日期的粒序，或点下方「首日」修改日期。",
            color = PillboxColor.OnSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun CorrectionWeeks(board: PillBoard, selected: Int, onSelect: (Int) -> Unit) {
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        // 四周共用横向滚动位置，周次固定在左边。常规 360 dp 屏保留七个完整的 48 dp 按钮。
        val minimum = with(density) { maxOf(48.dp, 24.sp.toDp() + 12.dp) }
        val compact = maxWidth < minimum * 7 + 44.dp
        val weekWidth = with(density) { if (compact) 24.sp.toDp() else 36.sp.toDp() }
        val visible = ((maxWidth - weekWidth) / minimum).toInt().coerceIn(1, 7)
        val cell = ((maxWidth - weekWidth) / visible).coerceIn(minimum, maxOf(minimum, 60.dp))
        val weeks = (1..board.pillCount).chunked(7)
        val scroll = rememberScrollState()
        LaunchedEffect(scroll.maxValue, cell, selected) {
            if (scroll.maxValue in 1 until Int.MAX_VALUE) {
                val column = (selected - 1) % 7
                val left = with(density) { cell.roundToPx() * column }
                val right = left + with(density) { cell.roundToPx() - (maxWidth - weekWidth).roundToPx() }
                scroll.scrollTo(scroll.value.coerceIn(right.coerceAtMost(left), left).coerceAtLeast(0))
            }
        }
        Row(Modifier.align(Alignment.Center)) {
            Column {
                weeks.indices.forEach { week ->
                    Box(Modifier.size(weekWidth, cell), contentAlignment = Alignment.Center) {
                        Text(
                            if (compact) "${week + 1}周" else "第${week + 1}周",
                            fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, softWrap = false,
                            color = PillboxColor.OnSurfaceVariant,
                        )
                    }
                }
            }
            Column(Modifier.horizontalScroll(scroll).selectableGroup()) {
                weeks.forEach { week ->
                    Row {
                        week.forEach { index ->
                            val kind = board.kindOf(index)
                            val active = selected == index
                            val pale = if (kind == PillKind.ACTIVE) PillboxColor.JournalSelection else Color(0xFFFFF7F2)
                            Box(
                                Modifier.size(cell)
                                    .selectable(selected = active, role = Role.RadioButton, onClick = { onSelect(index) })
                                    .semantics { contentDescription = "第 $index 粒，${kind.label}" }
                                    .padding(4.dp)
                                    .background(if (active) PillboxColor.Accent else pale, CircleShape)
                                    .then(if (!active && kind == PillKind.PLACEBO) Modifier.border(1.dp, PillboxColor.Track, CircleShape) else Modifier),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    index.toString(), Modifier.clearAndSetSemantics {},
                                    color = if (active) PillboxColor.OnAccent else PillboxColor.OnSurface,
                                    fontWeight = FontWeight.Medium, fontSize = 18.sp, lineHeight = 22.sp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChangeRow(label: String, old: String, new: String?, onEdit: (() -> Unit)? = null) {
    val action = if (onEdit == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onEdit)
        .semantics { contentDescription = "修改首日" }
    FlowRow(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).then(action),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontWeight = FontWeight.Medium, color = PillboxColor.OnSurfaceVariant)
        Text("$old  →", fontWeight = FontWeight.Medium)
        Text(new ?: "—", fontWeight = FontWeight.Bold, color = PillboxColor.Accent)
    }
    HorizontalDivider(color = PillboxColor.Action)
}

@Composable
private fun RecordChanges(preview: BoardCorrection?, today: LocalDate, count: Int, failure: String?) {
    Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("已有记录 $count 条。", color = PillboxColor.OnSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        val warning = when {
            preview == null -> "暂时无法核对计划，请检查日期或返回药盒重试。"
            preview.conflictingBoard != null -> "与其他药板冲突，请调整首日或粒序。"
            !preview.canConfirm -> "已有记录不在更正后的药板内，请调整首日或粒序。"
            else -> failure
        }
        if (warning != null) {
            Text(warning, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
        }
        preview?.affectedRecords?.forEach { change ->
            val next = change.correctedIndex?.let { pillLabel(it) } ?: "超出范围"
            Text(
                "${change.log.date.recordLabel(today)}  ${pillLabel(change.originalIndex)} → $next",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun CorrectionDateDialog(field: EditDate, value: LocalDate, onDismiss: () -> Unit, onSelect: (LocalDate) -> Unit) {
    var draft by rememberSaveable(field) { mutableStateOf(value.toString()) }
    val date = runCatching { LocalDate.parse(draft.trim()) }.getOrNull()?.takeIf { it.year in 1..9999 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("修改${field.label}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                CalendarDateField(field.label, draft, value) { draft = it }
                if (date == null) Text("请填写有效日期", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = date != null, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                if (date != null) onSelect(date)
            }) { Text("选用") }
        },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("取消") } },
    )
}
