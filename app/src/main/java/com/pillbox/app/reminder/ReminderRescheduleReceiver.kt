package com.pillbox.app.reminder

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.pillbox.app.PillboxApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 设备重启、系统时间变化与精确闹钟授权后的重排。
 *
 * 重启后系统闹钟全部失效，需要重新排期；
 * 时区变化后提醒仍按新的本地时间触发，历史记录不受影响。
 */
class ReminderRescheduleReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in SUPPORTED_ACTIONS) return

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                // 开机后首次打开数据库可能要几秒，超时就让下一次重排补上，不要拖住广播。
                withTimeoutOrNull(RESCHEDULE_TIMEOUT_MS) {
                    val app = context.applicationContext as? PillboxApplication ?: return@withTimeoutOrNull
                    launch {
                        app.focus.awaitLoaded()
                        app.focus.refreshAlert()
                        app.focusStore.awaitPendingWrites()
                    }
                    // 真实存储异步读盘，先等首屏快照就绪再重排，避免把空快照当成「没有药板」。
                    if (!app.pillbox.storageState.value.isLoaded) app.pillbox.retryStorage()
                    app.pillbox.awaitLoaded()
                    app.pillbox.rollContinuous()
                    app.reminderCoordinator.refresh()
                    app.refillScheduler.refresh()
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private companion object {
        /** 留给广播的处理时限，低于系统给广播的 10 秒限制。 */
        const val RESCHEDULE_TIMEOUT_MS: Long = 8_000

        val SUPPORTED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
            "android.intent.action.QUICKBOOT_POWERON",
        )
    }
}
