package com.pillbox.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.pillbox.app.reminder.RefillScheduler
import com.pillbox.app.reminder.RefillSheet
import com.pillbox.app.reminder.RefillSnapshot
import com.pillbox.core.model.clock.Clock
import com.pillbox.core.model.medbox.PillBoard
import com.pillbox.core.model.reminder.RefillReminder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun RefillPanel(
    board: PillBoard,
    clock: Clock,
    scheduler: RefillScheduler,
    onPermission: () -> Unit,
    onDismiss: () -> Unit,
) {
    var snapshot by remember(board) { mutableStateOf(RefillSnapshot()) }
    var busy by remember(board) { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(false) }
    var error by remember(board) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun submit(close: Boolean = false, action: () -> Result<RefillSnapshot>) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            val (result, canNotify) = withContext(Dispatchers.IO) { action() to scheduler.canNotify() }
            allowed = canNotify
            result.onSuccess {
                snapshot = it
                if (close) onDismiss()
            }.onFailure {
                snapshot = withContext(Dispatchers.IO) { scheduler.read().getOrNull() } ?: snapshot
                error = "未能更新备药提醒，请核对本板后重试。"
            }
            busy = false
        }
    }
    LifecycleResumeEffect(scheduler, board) {
        submit { scheduler.refresh() }
        onPauseOrDispose { }
    }
    val settings = snapshot.settings ?: RefillScheduler.DEFAULT_SETTINGS
    val plan = RefillReminder.plan(
        board, settings, snapshot.state, clock.now().atZone(clock.zone()),
        nextBoardConfirmed = false, planEnded = board.lastPlannedDate != null, canNotify = allowed,
    )
    RefillSheet(
        plan, settings, allowed, busy, error,
        onSettings = { submit { scheduler.update(it, board) } },
        onDecision = { submit(close = true) { scheduler.decide(board.id, plan.state.revision, it) } },
        onPermission = onPermission,
        onDismiss = onDismiss,
    )
}
