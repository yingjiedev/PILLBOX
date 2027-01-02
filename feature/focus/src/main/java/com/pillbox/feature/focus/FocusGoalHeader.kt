package com.pillbox.feature.focus

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.pillbox.core.designsystem.component.PillboxButton
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.focus.FocusGoal
import com.pillbox.core.model.focus.FocusGoalProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun FocusGoalHeader(progress: FocusGoalProgress, onSave: suspend (FocusGoal) -> Boolean) {
    var editing by remember { mutableStateOf(false) }
    val action = if (progress.goal.enabled) "修改目标" else "设置目标"
    BoxWithConstraints(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(MaterialTheme.shapes.medium).background(Color.White.copy(alpha = .83f))
            .testTag("goal-edit").clickable(role = Role.Button, onClickLabel = action) { editing = true }
            .semantics {
                if (progress.goal.enabled) stateDescription = "今日目标进度 ${progress.percent}%"
            }.heightIn(min = 66.dp).padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        val stack = maxWidth < with(LocalDensity.current) { 194.sp.toDp() + 72.dp }
        val editLabel: @Composable () -> Unit = {
            Text(
                action, style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold, color = PillboxColor.Accent,
            )
        }
        Row(
            Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GoalRing(progress)
            Column(Modifier.weight(1f)) {
                Text(progress.dailyLabel, style = MaterialTheme.typography.titleMedium, color = PillboxColor.JournalInk)
                Text(progress.statusLabel, style = MaterialTheme.typography.bodySmall, color = PillboxColor.OnSurfaceVariant)
                if (stack) editLabel()
            }
            if (!stack) editLabel()
        }
    }
    if (editing) GoalEditor(progress, onSave) { editing = false }
}

@Composable
private fun GoalRing(progress: FocusGoalProgress) {
    val large = LocalDensity.current.fontScale > 1.3f
    Box(
        Modifier.size(if (large) 76.dp else 48.dp).clearAndSetSemantics {}.drawWithCache {
            val width = 4.dp.toPx()
            val stroke = Stroke(width, cap = StrokeCap.Round)
            val start = Offset(width / 2, width / 2)
            val bounds = Size(size.width - width, size.height - width)
            onDrawBehind {
                drawArc(PillboxColor.Track, -90f, 360f, false, start, bounds, style = stroke)
                if (progress.fraction > 0f) {
                    drawArc(PillboxColor.JournalRose, -90f, 360f * progress.fraction, false, start, bounds, style = stroke)
                }
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        if (progress.goal.enabled) {
            Text(
                "${progress.percent}%", color = PillboxColor.Accent,
                fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
            )
        } else {
            Icon(Icons.Outlined.Add, null, Modifier.size(20.dp), tint = PillboxColor.Accent)
        }
    }
}

@Composable
private fun GoalEditor(progress: FocusGoalProgress, onSave: suspend (FocusGoal) -> Boolean, onClose: () -> Unit) {
    val initial = progress.goal
    var input by remember {
        mutableStateOf((if (initial.enabled) initial.minutes else FocusGoal.SUGGESTED_MINUTES).toString())
    }
    var failed by remember { mutableStateOf<FocusGoal?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val minutes = input.toIntOrNull()?.takeIf { input.all(Char::isDigit) }
    val valid = minutes != null && minutes > 0 && FocusGoal.isValid(minutes)
    val textColor = if (valid) PillboxColor.JournalInk else MaterialTheme.colorScheme.error

    fun update(next: String) {
        if (busy) return
        input = next
        failed = null
    }

    fun save(goal: FocusGoal) {
        if (busy) return
        busy = true
        failed = null
        scope.launch {
            val saved = try {
                onSave(goal)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            if (saved) onClose() else {
                busy = false
                failed = goal
            }
        }
    }

    // Dialog 有单独的窗口，保留打开它的页面所用的字号。
    val largeText = LocalDensity.current.fontScale > 1.2f
    Dialog(onDismissRequest = { if (!busy) onClose() }) {
        Surface(
            modifier = Modifier.imePadding(), shape = MaterialTheme.shapes.extraLarge, color = PillboxColor.Surface,
        ) {
            Column(
                Modifier.fillMaxWidth().testTag("goal-editor").verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val focus = LocalFocusManager.current
                Text("每日专注目标", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    // 大字号采用非线性缩放，不能用一个很大的 sp 值推算按钮和输入框总宽。
                    val stack = largeText || LocalDensity.current.fontScale > 1.2f || maxWidth < 256.dp
                    val current: @Composable () -> Unit = {
                        Text(
                            FocusGoalProgress(FocusGoal(), progress.totalSeconds).dailyLabel,
                            color = PillboxColor.JournalInk, style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    val off: @Composable () -> Unit = {
                        if (initial.enabled) {
                            TextButton(
                                onClick = { save(FocusGoal()) },
                                enabled = !busy, modifier = Modifier.testTag("goal-off").heightIn(min = 48.dp),
                            ) { Text(if (failed?.enabled == false) "重试关闭" else "关闭目标") }
                        }
                    }
                    val field: @Composable (Modifier) -> Unit = { layout ->
                        Row(
                            layout.heightIn(min = 48.dp).background(PillboxColor.JournalTop, CircleShape),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(
                                onClick = { update(((minutes ?: 0) - FocusGoal.STEP).toString()) },
                                enabled = !busy && valid && minutes!! > FocusGoal.STEP,
                                modifier = Modifier.size(48.dp).testTag("goal-minus"),
                            ) { Icon(Icons.Outlined.Remove, "减少五分钟", tint = PillboxColor.Accent) }
                            BasicTextField(
                                value = input,
                                onValueChange = ::update,
                                enabled = !busy,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("goal-minutes")
                                    .semantics { contentDescription = "每日目标，单位分钟" },
                                textStyle = MaterialTheme.typography.titleMedium.copy(textAlign = TextAlign.Center, color = textColor),
                                decorationBox = { inner ->
                                    Row(
                                        Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center,
                                    ) {
                                        Box(Modifier.weight(1f, fill = false)) { inner() }
                                        if (!stack) Text(" 分钟", style = MaterialTheme.typography.bodyMedium, color = textColor)
                                    }
                                },
                            )
                            IconButton(
                                onClick = { update(((minutes ?: 0) + FocusGoal.STEP).toString()) },
                                enabled = !busy && valid && minutes!! < FocusGoal.MAX_MINUTES,
                                modifier = Modifier.size(48.dp).testTag("goal-plus"),
                            ) { Icon(Icons.Outlined.Add, "增加五分钟", tint = PillboxColor.Accent) }
                        }
                    }
                    val done: @Composable (Modifier) -> Unit = { layout ->
                        PillboxButton(
                            when {
                                busy -> "保存中"
                                failed?.enabled == true -> "重试"
                                else -> "完成"
                            },
                            { if (valid && minutes != null) save(FocusGoal(minutes)) },
                            layout.testTag("goal-save"),
                            enabled = !busy && valid,
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (stack) {
                            current()
                            off()
                            field(Modifier.fillMaxWidth())
                        } else {
                            Row(
                                Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Box(Modifier.weight(1f)) { current() }
                                off()
                            }
                            Row(
                                Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                field(Modifier.weight(1f))
                                done(Modifier.width(78.dp))
                            }
                        }
                        Text(
                            "5 至 1440 分钟，以 5 分钟为单位。",
                            Modifier.testTag("goal-range"),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (valid) PillboxColor.OnSurfaceVariant else MaterialTheme.colorScheme.error,
                        )
                        if (failed != null) Text(
                            "目标未保存，请重试。",
                            Modifier.testTag("goal-error").semantics { liveRegion = LiveRegionMode.Assertive },
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
                        )
                        if (stack) done(Modifier.fillMaxWidth())
                    }
                }
                TextButton(
                    onClick = onClose, enabled = !busy,
                    modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp).testTag("goal-cancel"),
                ) { Text("取消") }
            }
        }
    }
}
