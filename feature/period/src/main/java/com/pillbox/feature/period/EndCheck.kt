package com.pillbox.feature.period

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.pillbox.core.designsystem.theme.PillboxColor
import java.time.LocalDate

private val endCheckThresholds = com.pillbox.core.model.period.END_CHECK_THRESHOLDS

/** 今天仍开放的区间。提示到期由调用方判断，随时都可主动选择实际结束日。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EndCheck(
    start: LocalDate,
    today: LocalDate,
    due: Boolean,
    threshold: Int,
    onThreshold: (Int) -> Unit,
    onSelect: () -> Unit,
    onOngoing: () -> Unit,
    onLater: () -> Unit,
) {
    if (start > today) return
    val days = today.toEpochDay() - start.toEpochDay() + 1
    val setting = threshold.takeIf { it in endCheckThresholds } ?: 8
    var settingsOpen by remember(start, today) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().testTag("end-check-106")) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "出血第 $days 天", Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge, color = PillboxColor.OnSurface,
            )
            Row(
                Modifier.testTag("end-check-settings").clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button) { settingsOpen = true }
                    .semantics {
                        contentDescription = "结束日提示设置"
                        stateDescription = thresholdLabel(setting)
                    }.heightIn(min = 48.dp).padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Tune, null, Modifier.size(17.dp), tint = PillboxColor.OnSurfaceMuted)
                Text("提示设置", style = MaterialTheme.typography.bodySmall, color = PillboxColor.OnSurfaceMuted)
            }
        }
        val startLabel = if (start.year == today.year) formatDay(start) else formatFullDay(start)
        EndDateLine(startLabel.replace(" ", "") + "开始", onSelect)
        if (due && setting != 0) {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onOngoing, modifier = Modifier.testTag("end-check-ongoing").heightIn(min = 48.dp)) {
                    Text("仍在继续", color = PillboxColor.JournalRose, fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp, lineHeight = 20.sp)
                }
                TextButton(onClick = onLater, modifier = Modifier.testTag("end-check-later").heightIn(min = 48.dp)) {
                    Icon(Icons.Outlined.Schedule, null, Modifier.size(17.dp), tint = PillboxColor.OnSurfaceMuted)
                    Text("稍后再问", Modifier.padding(start = 4.dp), color = PillboxColor.OnSurfaceMuted,
                        fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal)
                }
            }
        }
    }
    if (settingsOpen) {
        EndCheckSettings(setting, onDismiss = { settingsOpen = false }) { value ->
            settingsOpen = false
            onThreshold(value)
        }
    }
}

@Composable
private fun EndDateLine(startLabel: String, onSelect: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // 跨年或大字号时把起点放在上一行，给日历入口保留完整宽度。
        val stacked = maxWidth < with(LocalDensity.current) { 14.sp.toDp() * (startLabel.length + 5) + 84.dp }
        val startText: @Composable () -> Unit = {
            Text(startLabel, style = MaterialTheme.typography.bodyMedium, color = PillboxColor.JournalInk)
        }
        Column {
            if (stacked) startText()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (!stacked) startText()
                Box(Modifier.weight(1f).padding(horizontal = 10.dp).heightIn(min = 20.dp).drawBehind {
                    drawLine(
                        PillboxColor.Progress, Offset(0f, center.y), Offset(size.width, center.y), 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())),
                    )
                    drawCircle(PillboxColor.JournalRose, 3.dp.toPx(), Offset(0f, center.y))
                })
                Row(
                    Modifier.testTag("end-check-date").clip(RoundedCornerShape(13.dp))
                        .background(PillboxColor.JournalSelection).clickable(role = Role.Button, onClick = onSelect)
                        .heightIn(min = 48.dp).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.CalendarToday, null, Modifier.size(18.dp), tint = PillboxColor.Accent)
                    Text("选择结束日", style = MaterialTheme.typography.labelLarge, color = PillboxColor.Accent)
                }
            }
        }
    }
}

@Composable
internal fun EndCheckResult(next: LocalDate, undo: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "${formatDay(next)}再提示",
            Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant,
        )
        if (undo != null) {
            TextButton(undo, Modifier.testTag("end-check-undo").heightIn(min = 48.dp)) { Text("撤销") }
        }
    }
}

private fun thresholdLabel(value: Int) = if (value == 0) "关闭提示" else "从第 $value 天开始提示"

@Composable
private fun EndCheckSettings(initial: Int, onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    var draft by remember(initial) { mutableStateOf(initial) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(24.dp), color = PillboxColor.Surface) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("结束日提示", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                Text("仅在经期页提示，不会自动填写结束日。", style = MaterialTheme.typography.bodyMedium)
                Column(Modifier.selectableGroup()) {
                    endCheckThresholds.forEach { value ->
                        val checked = value == draft
                        Row(
                            Modifier.fillMaxWidth().testTag("end-check-threshold-$value")
                                .selectable(checked, role = Role.RadioButton) { draft = value }
                                .heightIn(min = 48.dp).padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(checked, onClick = null)
                            Text(thresholdLabel(value))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("end-check-cancel").widthIn(min = 48.dp).heightIn(min = 48.dp),
                    ) { Text("取消") }
                    TextButton(
                        onClick = { onConfirm(draft) },
                        modifier = Modifier.testTag("end-check-done").widthIn(min = 48.dp).heightIn(min = 48.dp),
                    ) { Text("完成") }
                }
            }
        }
    }
}
