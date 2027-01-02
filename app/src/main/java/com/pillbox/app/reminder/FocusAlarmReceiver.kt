package com.pillbox.app.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.pillbox.app.PillboxApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** 系统只负责唤醒。是否仍在运行、是否到点由专注模块判断。 */
class FocusAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(FocusNotifications.SESSION) ?: return
        val deadline = intent.getLongExtra(FocusNotifications.DEADLINE, -1L)
        if (deadline <= 0) return
        val app = context.applicationContext as PillboxApplication
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                withTimeoutOrNull(8_000) {
                    app.focus.awaitLoaded()
                    if (intent.action == FocusNotifications.BREAK_ALARM) app.focus.onBreakAlarm(id, deadline)
                    else app.focus.onAlarm(id, deadline)
                    // 广播结束后系统可以回收进程，先等本次结算写入 Room。
                    app.focusStore.awaitPendingWrites()
                }
            } finally {
                pending.finish()
            }
        }
    }
}
