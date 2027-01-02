package com.pillbox.app

import com.pillbox.core.model.focus.FocusStatus
import com.pillbox.core.model.focus.FocusStorageState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** 系统计时器自行走时，只有会话、授权或设置变化才重建通知。 */
internal fun PillboxApplication.observeFocusTimer(scope: CoroutineScope) {
    scope.launch {
        focusTimer.enabled.collectLatest { enabled ->
            if (!enabled) return@collectLatest
            focus.awaitLoaded()
            combine(focusStore.sessions, focusStore.storageState) { sessions, state ->
                val active = sessions.lastOrNull { it.status == FocusStatus.RUNNING }
                val ready = focusStore.isLoaded && state != FocusStorageState.CLEAR_FAILED
                Triple(ready, active?.id, active?.paused)
            }.distinctUntilChanged().collect { syncFocusTimer() }
        }
    }
}

internal fun PillboxApplication.syncFocusTimer() {
    if (!focusTimer.enabled.value) return
    val ready = focusStore.isLoaded && focusStore.storageState.value != FocusStorageState.CLEAR_FAILED
    val active = if (ready) focus.todaySummary().running else null
    val deadline = active?.let { running -> focusStore.sessions.value.lastOrNull { it.id == running.id }?.deadlineNanos }
    focusTimer.sync(active, deadline)
}
