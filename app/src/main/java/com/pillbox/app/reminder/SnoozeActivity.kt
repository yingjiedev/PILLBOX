package com.pillbox.app.reminder

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.pillbox.app.AppPrivacyGate
import com.pillbox.app.PillboxApplication
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.reminder.PermissionState
import com.pillbox.core.model.store.StorageState
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** 只显示延后时长和时点，不展示药板、记录或通知令牌。 */
class SnoozeActivity : ComponentActivity() {
    private val app get() = application as PillboxApplication
    private val scheduler get() = app.reminderScheduler
    private val action by lazy { ReminderIntents.extractSnooze(intent) }
    private var state by mutableStateOf<SnoozeUiState>(SnoozeUiState.Loading)
    private var now by mutableStateOf(ZonedDateTime.now())
    private var lastChoice: Int? = null
    private lateinit var privacy: AppPrivacyGate
    private var mounted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            window.setBackgroundBlurRadius((24 * resources.displayMetrics.density).toInt())
        }
        privacy = AppPrivacyGate(this, ::showSnooze)
    }

    override fun onResume() {
        super.onResume()
        privacy.resumed()
    }

    override fun onPause() {
        privacy.paused()
        super.onPause()
    }

    override fun onStop() {
        privacy.stopped()
        super.onStop()
    }

    override fun onDestroy() {
        privacy.destroy()
        super.onDestroy()
    }

    private fun showSnooze() {
        if (mounted) return
        mounted = true
        setContent {
            privacy.Provide { SnoozeContent() }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (isActive) {
                    if (state == SnoozeUiState.Loading || state == SnoozeUiState.Ready) refresh()
                    // 选项随真实时钟更新。最终排期以选择时刻为准。
                    delay(60_000L - app.medicationClock.now().toEpochMilli().mod(60_000L))
                }
            }
        }
    }

    @Composable
    private fun SnoozeContent() {
        PillboxTheme {
            SnoozeSheet(
                now = now,
                state = state,
                onSelect = ::submit,
                onDismiss = ::finish,
                onRetry = {
                    val minutes = lastChoice
                    if (minutes == null) {
                        state = SnoozeUiState.Loading
                        lifecycleScope.launch { refresh() }
                    } else {
                        submit(minutes)
                    }
                },
                onSettings = {
                    scheduler.openNotificationChannelSettings()
                    finish()
                },
            )
        }
    }

    private suspend fun checkAction(): SnoozeUiState {
        val source = action ?: return SnoozeUiState.Unavailable
        if (scheduler.permissionState() != PermissionState.GRANTED || scheduler.notificationChannel() == null) {
            return SnoozeUiState.PermissionDenied
        }
        val available = scheduler.isSnoozeAvailable(source)
        return when {
            app.pillbox.storageState.value != StorageState.SAVED -> SnoozeUiState.Failed
            !available -> SnoozeUiState.Unavailable
            else -> SnoozeUiState.Ready
        }
    }

    private suspend fun refresh() {
        val previous = state
        val result = try {
            checkAction()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            SnoozeUiState.Failed
        }
        // 后台核验期间可能已经点了某个选项，不能覆盖提交结果。
        if (state != previous) return
        now = app.medicationClock.run { now().atZone(zone()) }
        state = result
    }

    private fun submit(minutes: Int) {
        val source = action ?: return
        if (state != SnoozeUiState.Ready && state != SnoozeUiState.Failed) return
        lastChoice = minutes
        state = SnoozeUiState.Submitting
        lifecycleScope.launch {
            state = try {
                val target = scheduler.requestSnooze(source, minutes)
                now = app.medicationClock.run { now().atZone(zone()) }
                if (target != null) {
                    SnoozeUiState.Scheduled(target, mayBeDelayed = !scheduler.exactAlarmAllowed())
                } else {
                    checkAction().takeUnless { it == SnoozeUiState.Ready } ?: SnoozeUiState.Failed
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                SnoozeUiState.Failed
            }
        }
    }
}

internal sealed interface SnoozeUiState {
    data object Loading : SnoozeUiState
    data object Ready : SnoozeUiState
    data object Submitting : SnoozeUiState
    data object Unavailable : SnoozeUiState
    data object PermissionDenied : SnoozeUiState
    data object Failed : SnoozeUiState
    data class Scheduled(val triggerAt: Instant, val mayBeDelayed: Boolean = false) : SnoozeUiState
}

private val clockFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
private val snoozeAccent = Color(0xFFB51D4E)

private fun label(now: ZonedDateTime, target: Instant): String {
    val local = target.atZone(now.zone)
    val prefix = if (local.toLocalDate() > now.toLocalDate()) "明天 " else ""
    return prefix + local.format(clockFormat)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SnoozeSheet(
    now: ZonedDateTime,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    state: SnoozeUiState = SnoozeUiState.Ready,
    onRetry: () -> Unit = {},
    onSettings: () -> Unit = {},
) {
    val busy by rememberUpdatedState(state == SnoozeUiState.Submitting)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { it != SheetValue.Hidden || !busy },
        ),
        modifier = Modifier.windowInsetsPadding(
            WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
        ),
        sheetGesturesEnabled = !busy,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = PillboxColor.Surface,
        scrimColor = Color(0xC9F6EAF1),
        dragHandle = null,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(vertical = 8.dp)
                .size(42.dp, 4.dp).background(Color(0xFFCEBFCB), CircleShape))
            Row(
                Modifier.fillMaxWidth().padding(start = 10.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Schedule, null, Modifier.size(34.dp), tint = snoozeAccent)
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text("稍后提醒", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    Text("仅本次有效", color = PillboxColor.OnSurfaceMuted, style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = onDismiss, enabled = !busy, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.Close, "关闭", tint = PillboxColor.OnSurfaceMuted)
                }
            }
            if (state == SnoozeUiState.Ready) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (minutes in listOf(10, 30, 60)) {
                        SnoozeRow(minutes, label(now, now.toInstant().plusSeconds(minutes * 60L)), onSelect)
                    }
                }
            } else {
                SnoozeFeedback(now, state, onRetry, onSettings, onDismiss)
            }
        }
    }
}

@Composable
private fun SnoozeRow(minutes: Int, time: String, onSelect: (Int) -> Unit) {
    val shape = RoundedCornerShape(13.dp)
    FlowRow(
        modifier = Modifier.fillMaxWidth().testTag("snooze-$minutes")
            .background(Color(0xFFFBF2F6), shape)
            .drawBehind {
                val center = Offset(20.dp.toPx(), size.height / 2)
                val line = Color(0xFFE9D5DD)
                if (minutes != 10) drawLine(line, center.copy(y = -3.dp.toPx()), center, 1.5.dp.toPx())
                if (minutes != 60) drawLine(line, center, center.copy(y = size.height + 3.dp.toPx()), 1.5.dp.toPx())
                drawCircle(Color(0xFFDC7295), radius = 4.5.dp.toPx(), center = center)
            }
            .clip(shape).clickable(role = Role.Button) { onSelect(minutes) }
            .heightIn(min = 48.dp).padding(start = 41.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(time, fontSize = 22.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold)
        Text(
            "$minutes 分钟后",
            Modifier.widthIn(min = 94.dp).border(1.dp, snoozeAccent, CircleShape)
                .padding(horizontal = 12.dp, vertical = 4.dp),
            color = snoozeAccent,
            fontSize = 14.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SnoozeFeedback(
    now: ZonedDateTime,
    state: SnoozeUiState,
    onRetry: () -> Unit,
    onSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }
            .background(Color(0xFFFBF2F6), RoundedCornerShape(13.dp)).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        when (state) {
            SnoozeUiState.Ready -> Unit
            SnoozeUiState.Loading -> Text("正在检查提醒…")
            SnoozeUiState.Submitting -> Text("正在设置提醒…")
            SnoozeUiState.Unavailable -> Text("这条提醒已失效")
            SnoozeUiState.PermissionDenied -> {
                Text("通知已关闭，无法稍后提醒")
                TextButton(onClick = onSettings, modifier = Modifier.heightIn(min = 48.dp)) { Text("去设置") }
            }
            SnoozeUiState.Failed -> {
                Text("提醒未能安排，请重试")
                TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) { Text("重试") }
            }
            is SnoozeUiState.Scheduled -> {
                Text("已设置稍后提醒")
                Text(label(now, state.triggerAt), style = MaterialTheme.typography.headlineMedium)
                if (state.mayBeDelayed) Text("系统可能延迟送达", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("完成") }
            }
        }
    }
}
