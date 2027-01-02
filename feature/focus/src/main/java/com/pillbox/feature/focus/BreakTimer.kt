package com.pillbox.feature.focus

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.LocalCafe
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pillbox.core.designsystem.component.LightButtonStyle
import com.pillbox.core.designsystem.component.PillboxButton
import com.pillbox.core.designsystem.component.PillboxButtonStyle
import com.pillbox.core.designsystem.component.PillboxLightButton
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.focus.BreakPhase
import com.pillbox.core.model.focus.BreakService
import com.pillbox.core.model.focus.BreakState

/** 命令携带弹层打开时的专注标识，晚到的点击不能套用到下一轮。 */
enum class BreakAction {
    SHORT, LONG, SKIP, PAUSE, RESUME, CANCEL, DISMISS;

    fun dispatch(service: BreakService, focusId: String): Boolean = when (this) {
        SHORT -> service.start(focusId, 5)
        LONG -> service.start(focusId, 15)
        SKIP -> service.skip(focusId)
        PAUSE -> service.pause(focusId)
        RESUME -> service.resume(focusId)
        CANCEL -> service.cancel(focusId)
        DISMISS -> service.dismiss(focusId)
    }
}

@Composable
internal fun BreakTimer(
    state: BreakState,
    diameter: Dp,
    completedToday: Boolean,
    saveFailed: Boolean,
    onAction: (BreakAction) -> Boolean,
) {
    var failed by remember(state.focusId, state.phase) { mutableStateOf(false) }
    val send: (BreakAction) -> Boolean = { action ->
        onAction(action).also { failed = !it }
    }
    if (state.phase == BreakPhase.CHOICE) {
        val duration = formatElapsed(state.focusSeconds)
        FocusDial(
            diameter = diameter,
            clock = duration,
            label = "专注完成",
            detail = if (completedToday) "已计入今日" else null,
            progress = 1f,
            paused = true,
        )
        key(state.focusId) { BreakChoiceSheet(duration, failed || saveFailed, send) }
        return
    }

    val paused = state.phase == BreakPhase.PAUSED
    val done = state.phase == BreakPhase.COMPLETED
    val detail = if (state.minutes == 5) "短休 5 分钟" else "长休 15 分钟"
    val largeText = LocalDensity.current.fontScale > 1.4f
    Column(
        Modifier.fillMaxWidth().testTag("break-timer"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FocusDial(
            diameter = diameter,
            clock = formatClockTime(state.remainingSeconds),
            label = when {
                done -> "休息结束"
                paused -> "休息已暂停"
                else -> "休息中"
            },
            detail = if (largeText) null else detail,
            progress = 1f - state.remainingSeconds / (state.minutes * 60f),
            paused = paused || done,
        )
        if (largeText) Text(detail, style = MaterialTheme.typography.bodyMedium)
        BreakHint()
        if (failed || saveFailed) BreakError()
        if (done) {
            PillboxButton(
                text = "回到下一轮",
                onClick = { send(BreakAction.DISMISS) },
                modifier = Modifier.padding(horizontal = 16.dp).widthIn(max = 400.dp)
                    .fillMaxWidth().testTag("break-next"),
            )
        } else {
            BreakButtons(
                lightText = if (paused) "继续休息" else "暂停休息",
                lightTag = if (paused) "break-resume" else "break-pause",
                onLight = { send(if (paused) BreakAction.RESUME else BreakAction.PAUSE) },
                primaryText = "取消休息",
                primaryTag = "break-cancel",
                onPrimary = { send(BreakAction.CANCEL) },
                resume = paused,
                choosing = false,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BreakChoiceSheet(
    duration: String,
    failed: Boolean,
    send: (BreakAction) -> Boolean,
) {
    var minutes by rememberSaveable { mutableIntStateOf(5) }
    var presentation by remember { mutableIntStateOf(0) }
    // 下滑、点遮罩或返回和跳过一致。若存储失败，重新展开已隐藏的面板并保留选择。
    key(presentation) {
        ModalBottomSheet(
            onDismissRequest = { if (!send(BreakAction.SKIP)) presentation++ },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            modifier = Modifier.windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
            ),
            shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
            containerColor = PillboxColor.BackgroundTop,
            scrimColor = Color(0x55361629),
            dragHandle = null,
        ) {
            Column(
                Modifier.fillMaxWidth().testTag("break-sheet").verticalScroll(rememberScrollState())
                    .padding(top = 10.dp, bottom = 18.dp),
            ) {
                Box(Modifier.align(Alignment.CenterHorizontally).size(34.dp, 4.dp)
                    .background(PillboxColor.Track, CircleShape))
                Column(Modifier.padding(horizontal = 22.dp, vertical = 12.dp)) {
                    Text(
                        "休息多久？",
                        Modifier.semantics {
                            heading()
                            stateDescription = "已完成 ${duration}专注"
                        },
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    BreakHint()
                    Column(Modifier.fillMaxWidth().selectableGroup().padding(top = 4.dp)) {
                        BreakOption(5, minutes == 5) { minutes = 5 }
                        BreakOption(15, minutes == 15) { minutes = 15 }
                    }
                    if (failed) BreakError()
                }
                BreakButtons(
                    lightText = "跳过休息",
                    lightTag = "break-skip",
                    onLight = { send(BreakAction.SKIP) },
                    primaryText = "开始 $minutes 分钟休息",
                    primaryTag = "break-start",
                    onPrimary = { send(if (minutes == 5) BreakAction.SHORT else BreakAction.LONG) },
                    resume = false,
                    choosing = true,
                )
            }
        }
    }
}

@Composable
private fun BreakOption(minutes: Int, selected: Boolean, choose: () -> Unit) {
    val short = minutes == 5
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(MaterialTheme.shapes.small)
            .background(if (selected) PillboxColor.JournalSelection else Color.White)
            .testTag(if (short) "break-short" else "break-long")
            .selectable(selected, role = Role.RadioButton, onClick = choose)
            .heightIn(min = 54.dp).padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val largeText = LocalDensity.current.fontScale > 1.4f
        if (!largeText) {
            Icon(
                if (short) Icons.Outlined.LocalCafe else Icons.Outlined.Spa,
                null, Modifier.size(22.dp),
                tint = if (selected) PillboxColor.Accent else PillboxColor.OnSurfaceMuted,
            )
        }
        Text(
            if (short) "短休" else "长休", Modifier.weight(1f).padding(start = if (largeText) 0.dp else 12.dp),
            style = MaterialTheme.typography.titleMedium,
        )
        Text("$minutes 分钟", Modifier.padding(end = 12.dp), color = PillboxColor.OnSurfaceVariant)
        RadioButton(selected, onClick = null)
    }
}

@Composable
private fun BreakHint() {
    Text(
        "休息时间不计入专注时长。", Modifier.padding(vertical = 6.dp),
        style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceMuted,
    )
}

@Composable
private fun BreakError() {
    Text(
        "休息状态未更新，请重试。",
        Modifier.testTag("break-error").semantics { liveRegion = LiveRegionMode.Assertive },
        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BreakButtons(
    lightText: String,
    lightTag: String,
    onLight: () -> Unit,
    primaryText: String,
    primaryTag: String,
    onPrimary: () -> Unit,
    resume: Boolean,
    choosing: Boolean,
) {
    BoxWithConstraints(Modifier.padding(horizontal = 16.dp).widthIn(max = 400.dp).fillMaxWidth()) {
        val minimum = with(LocalDensity.current) { 16.sp.toDp() * (if (choosing) 14 else 11) + 64.dp }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            maxItemsInEachRow = if (maxWidth >= minimum) 2 else 1,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PillboxLightButton(
                lightText, onLight, LightButtonStyle.Wide,
                Modifier.weight(1f).testTag(lightTag),
                leadingIcon = if (resume) Icons.Filled.PlayArrow else null,
            )
            PillboxButton(
                primaryText, onPrimary,
                Modifier.weight(if (choosing) 1.55f else 1f).testTag(primaryTag),
                style = if (choosing) PillboxButtonStyle.Primary else PillboxButtonStyle.Secondary,
            )
        }
    }
}
