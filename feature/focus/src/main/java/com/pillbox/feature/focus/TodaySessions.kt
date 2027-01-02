package com.pillbox.feature.focus

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.pillbox.core.designsystem.component.PillboxButton
import com.pillbox.core.designsystem.component.PillboxButtonStyle
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.focus.FocusStatus
import com.pillbox.core.model.focus.FocusTag
import com.pillbox.core.model.focus.FocusTodaySummary

@Composable
internal fun TodaySessionsCard(
    sessions: List<FocusSession>,
    summary: FocusTodaySummary,
    tags: List<FocusTag>,
    onViewHistory: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
        TodaySessionsHeader(summary, onViewHistory)
        HorizontalDivider(color = PillboxColor.OnSurfaceMuted.copy(alpha = .18f))
        Spacer(Modifier.size(4.dp))
        if (sessions.isEmpty()) {
            Text(
                text = "今天还没有专注记录",
                modifier = Modifier.padding(vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = PillboxColor.OnSurfaceVariant,
            )
        } else {
            // 默认展示最近三段，按计时开始或补记提交时点正序排列。
            val ordered = remember(sessions) { sessions.sortedBy { it.startedAt } }
            var expanded by remember(sessions) { mutableStateOf(false) }
            val visible = if (expanded) ordered else ordered.takeLast(3)
            visible.forEach { session ->
                val active = summary.running?.takeIf { it.id == session.id }
                SessionRow(session, active?.elapsedSeconds ?: session.activeSeconds, tags.resolveTag(session.tagId))
            }
            if (ordered.size > 3) {
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "收起今日时段" else "查看今天全部 ${ordered.size} 段")
                }
            }
        }
        summary.carryOver?.let {
            Text(
                text = "上一段 ${formatDuration(it.activeSeconds)} 开始于昨天，已计入昨日。",
                style = MaterialTheme.typography.bodySmall,
                color = PillboxColor.OnSurfaceMuted,
            )
        }
        if (sessions.any { it.status == FocusStatus.CANCELLED }) {
            Text(
                text = "已取消的会话不计入合计。",
                style = MaterialTheme.typography.bodySmall,
                color = PillboxColor.OnSurfaceMuted,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TodaySessionsHeader(summary: FocusTodaySummary, onViewHistory: () -> Unit) {
    val duration = formatDuration(summary.totalSeconds)
    // 运行中或大字号下，表盘让出累计时长的位置，改在这里显示。
    val showTotal = summary.running != null || LocalDensity.current.fontScale > 1.4f
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text("今日专注", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Text(
                text = if (showTotal) "${summary.sessionCount} 段 · $duration" else "${summary.sessionCount} 段",
                modifier = Modifier.clearAndSetSemantics {
                    contentDescription = "已完成 ${summary.sessionCount} 段，共 $duration"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = PillboxColor.OnSurfaceVariant,
            )
        }
        PillboxButton(
            "查看记录", onViewHistory, style = PillboxButtonStyle.Text,
            trailingIcon = Icons.Outlined.ChevronRight,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SessionRow(session: FocusSession, seconds: Int, tag: FocusTag?) {
    val start = session.displayStartedAt?.let { formatClock(it, session.offsetMinutes) }
    val end = session.displayEndedAt?.let { formatClock(it, session.offsetMinutes) }
    val cancelled = session.status == FocusStatus.CANCELLED
    val style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum")
    val color = if (cancelled) PillboxColor.OnSurfaceMuted else PillboxColor.JournalInk
    FlowRow(
        modifier = Modifier.fillMaxWidth().heightIn(min = 28.dp)
            .then(if (session.manual) Modifier.testTag("manual-today-record") else Modifier)
            .semantics(mergeDescendants = true) {
                if (session.status == FocusStatus.COMPLETED) stateDescription = statusText(session)
            },
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val dot = if (cancelled) PillboxColor.OnSurfaceMuted else PillboxColor.JournalRose
            Spacer(Modifier.size(6.dp).background(dot, CircleShape))
            if (start == null) {
                Text("手动补记", style = style, color = color)
            } else if (end == null) {
                Text(start, style = style, color = color)
            } else {
                Text(
                    text = "$start – $end",
                    modifier = Modifier.clearAndSetSemantics { text = AnnotatedString("$start 至 $end") },
                    style = style,
                    color = color,
                )
            }
        }
        if (tag != null) SessionTagLabel(tag, "tag-today-${session.id}")
        if (session.status != FocusStatus.COMPLETED) {
            Text(statusText(session), style = style, color = color, modifier = Modifier.padding(horizontal = 8.dp))
        }
        Text(
            text = if (cancelled) "取消前 ${formatElapsed(seconds)}" else formatDuration(seconds),
            style = style,
            color = color,
        )
    }
}
