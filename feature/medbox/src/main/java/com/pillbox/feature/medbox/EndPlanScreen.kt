package com.pillbox.feature.medbox

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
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
import com.pillbox.core.model.medbox.PillBoard
import com.pillbox.core.model.medbox.PillboxService
import java.time.LocalDate

@Composable
internal fun EndPlanScreen(
    board: PillBoard,
    today: LocalDate,
    module: PillboxService,
    reminder: ReminderUiState?,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    var last by rememberSaveable(board.id) { mutableStateOf(today.coerceIn(board.startDate, board.endDate)) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scheduled = reminder?.control?.scheduledPlan?.collectAsState()?.value
    val preview = (module.previewEndPlan(board.id, last, scheduled) as? WriteResult.Ok)?.value
    val conflict = preview?.conflictingLogs?.firstOrNull()
    val warning = when {
        preview == null -> "暂时无法核对计划，请返回药盒重试。"
        conflict != null -> "${conflict.date.recordLabel(today)}已有记录，请调整最后记录日。"
        else -> error
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { window ->
                WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = true
            }
        }
        Column(
            Modifier.fillMaxSize()
                .background(Brush.verticalGradient(listOf(PillboxColor.BackgroundTop, PillboxColor.JournalMiddle)))
                .safeDrawingPadding().semantics { paneTitle = "核对计划" }
                .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回药盒")
                }
                Text("核对计划", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            }
            Column {
                Text(last.recordLabel(today), color = PillboxColor.Accent, fontSize = 38.sp,
                    lineHeight = 46.sp, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("最后记录日", color = PillboxColor.OnSurfaceVariant)
                    TextButton(onClick = { editing = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text("修改") }
                }
            }
            PlanSummary(true, "已有记录和补记入口", "经期与专注功能")
            val removed = preview?.cancelledPlanDates.orEmpty()
            val range = when (removed.size) {
                0 -> "本板按原计划结束"
                1 -> "${removed.first().recordLabel(today)}的计划"
                else -> "${removed.first().recordLabel(today)}至${board.endDate.recordLabel(today)}的计划"
            }
            val cancelled = preview?.cancelledReminderDates.orEmpty()
            val reminders = when {
                removed.isEmpty() -> "当天的提醒不变"
                cancelled.isEmpty() -> "这段时间没有已安排的提醒"
                else -> "取消已安排的 ${cancelled.size} 条后续提醒"
            }
            if (preview != null) PlanSummary(false, range, reminders)
            Text("仅结束应用内的计划，最后一天仍可打卡。",
                style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant)
            if (warning != null) {
                Text(warning, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
            }
            Button(
                onClick = {
                    if (preview != null) {
                        when (val result = module.confirmEndPlan(preview, reminder?.control?.scheduledPlan?.value)) {
                            is WriteResult.Ok -> onSaved()
                            is WriteResult.Error -> error = if (result.reason == WriteResult.Reason.WRITE_FAILED)
                                "保存失败，请重试。" else "计划或提醒已变化，请重新核对。"
                        }
                    }
                },
                enabled = preview?.canConfirm == true,
                colors = ButtonDefaults.buttonColors(containerColor = PillboxColor.Accent, contentColor = PillboxColor.OnAccent),
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) { Text("确认结束记录计划", style = MaterialTheme.typography.titleMedium) }
            OutlinedButton(onClick = { editing = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("返回修改")
            }
        }
        if (editing) {
            var draft by rememberSaveable { mutableStateOf(last.toString()) }
            val date = runCatching { LocalDate.parse(draft.trim()) }.getOrNull()?.takeIf { board.indexOf(it) != null }
            AlertDialog(
                onDismissRequest = { editing = false },
                title = { Text("修改最后记录日") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        CalendarDateField("最后记录日", draft, last, board.endDate) { draft = it }
                        if (date == null) Text("请选择本板范围内的日期", color = MaterialTheme.colorScheme.error)
                    }
                },
                confirmButton = {
                    TextButton(modifier = Modifier.heightIn(min = 48.dp), enabled = date != null, onClick = {
                        if (date != null) last = date
                        error = null
                        editing = false
                    }) { Text("选用") }
                },
                dismissButton = {
                    TextButton(modifier = Modifier.heightIn(min = 48.dp), onClick = { editing = false }) { Text("取消") }
                },
            )
        }
    }
}

@Composable
private fun PlanSummary(keep: Boolean, first: String, second: String) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(PillboxColor.Surface)) {
        Row(
            Modifier.fillMaxWidth().background(PillboxColor.AccentContainer).padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(if (keep) Icons.Outlined.CheckCircle else Icons.Outlined.RemoveCircleOutline, null, tint = PillboxColor.Accent)
            Text(if (keep) "保留" else "结束", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        }
        val inset = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
        Text(first, inset, color = PillboxColor.OnSurface)
        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = PillboxColor.Divider)
        Text(second, inset, color = PillboxColor.OnSurface)
    }
}
