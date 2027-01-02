package com.pillbox.app.reminder

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import com.pillbox.app.MainActivity
import com.pillbox.app.R
import com.pillbox.core.model.focus.FocusAlerts
import com.pillbox.core.model.focus.BreakAlerts
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 声音和振动由独立渠道控制，应用开关只控制是否投递。 */
class FocusNotifications(private val context: Context) : FocusAlerts {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val prefs = context.getSharedPreferences("focus_alerts", Context.MODE_PRIVATE)

    init {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "专注结束", NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
                setShowBadge(false)
            },
        )
    }

    data class Status(
        val enabled: Boolean,
        val allowed: Boolean,
        val exact: Boolean,
        val sound: Boolean,
        val vibration: Boolean,
        val failed: Boolean = false,
    ) {
        val warning: String? get() = when {
            !enabled -> null
            !allowed -> "通知已关闭，专注结束时无法提醒"
            failed -> "后台提醒未安排，请重试"
            !exact -> "未允许精确闹钟，后台提醒可能延迟"
            else -> null
        }
    }

    private fun readStatus(): Status {
        val channel = manager.reminderChannel(CHANNEL)
        return Status(
            enabled = prefs.getBoolean("enabled", true),
            allowed = manager.areNotificationsEnabled() && channel != null,
            exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms(),
            sound = channel?.sound == true,
            vibration = channel?.vibration == true,
        )
    }

    private val current = MutableStateFlow(readStatus())
    val status = current.asStateFlow()

    @Synchronized
    fun setEnabled(enabled: Boolean) {
        prefs.edit { putBoolean("enabled", enabled) }
        if (!enabled) withdraw()
        current.value = readStatus()
    }

    @Synchronized
    fun refreshStatus() {
        current.value = readStatus()
    }

    // 沿用用户配置的结束提醒开关和声振渠道，闹钟、完成标记和通知各自独立。
    internal val breakAlerts: BreakAlerts = object : BreakAlerts {
        override fun schedule(focusId: String, deadlineNanos: Long) =
            scheduleAlarm(focusId, deadlineNanos, rest = true)
        override fun cancel() = cancelAlarm(rest = true)
        override fun notifyCompletion(focusId: String) = notifyBreak(focusId)
        override fun reset() {
            cancel()
            manager.cancel(CHANNEL, BREAK_ID)
        }
    }

    private fun alarmIntent(rest: Boolean) = Intent(context, FocusAlarmReceiver::class.java).apply {
        if (rest) action = BREAK_ALARM
    }

    override fun schedule(sessionId: String, deadlineNanos: Long) =
        scheduleAlarm(sessionId, deadlineNanos, rest = false)

    @SuppressLint("ScheduleExactAlarm") // 每次排期检查授权，撤销时走非精确闹钟。
    @Synchronized
    private fun scheduleAlarm(sessionId: String, deadlineNanos: Long, rest: Boolean) {
        if (rest) manager.cancel(CHANNEL, COMPLETION_ID)
        val state = readStatus()
        current.value = state
        if (!state.enabled || !state.allowed || clearing) {
            cancelAlarm(rest)
            return
        }
        val intent = alarmIntent(rest).putExtra(SESSION, sessionId).putExtra(DEADLINE, deadlineNanos)
        val operation = PendingIntent.getBroadcast(
            context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // 向上取整，避免在最后一毫秒内提前触发后再次排期。
        val time = (deadlineNanos + 999_999L) / 1_000_000L
        try {
            if (state.exact) {
                try {
                    alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, time, operation)
                    return
                } catch (_: SecurityException) {
                    current.value = state.copy(exact = false)
                }
            }
            alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, time, operation)
        } catch (_: RuntimeException) {
            // 例如系统闹钟数量达到上限。保留前台计时和重试入口。
            current.value = state.copy(failed = true)
        }
    }

    override fun cancel() = cancelAlarm(rest = false)

    @Synchronized
    private fun cancelAlarm(rest: Boolean) {
        if (current.value.failed) refreshStatus()
        val operation = PendingIntent.getBroadcast(
            context, 0, alarmIntent(rest), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        alarms.cancel(operation)
        operation.cancel()
    }

    @Synchronized
    private fun notifyBreak(focusId: String) {
        val state = readStatus()
        if (clearing || !state.enabled || !state.allowed || prefs.getString("last_break", null) == focusId) return
        manager.cancel(CHANNEL, COMPLETION_ID)
        if (post(BREAK_ID, "休息结束", "准备好后，可以开始下一轮专注。")) {
            prefs.edit { putString("last_break", focusId) }
        }
    }

    @Synchronized
    override fun notifyCompletion(sessionId: String) {
        val state = readStatus()
        if (clearing || !state.enabled || !state.allowed || prefs.getString("last", null) == sessionId) return
        manager.cancel(CHANNEL, TEST_ID)
        if (post(COMPLETION_ID, "专注完成", "辛苦啦，休息一下吧。")) {
            prefs.edit { putString("last", sessionId) }
        }
    }

    /** 只验证本渠道的投递，不重排闹钟、不消费会话的完成标记。 */
    @Synchronized
    fun sendTest(): Boolean {
        val state = readStatus().copy(failed = current.value.failed)
        current.value = state
        if (clearing || !state.enabled || !state.allowed) return false
        return post(TEST_ID, "测试提醒", "这是专注结束时的提醒效果。")
    }

    private fun post(id: Int, title: String, text: String): Boolean {
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).apply {
                action = OPEN_FOCUS
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }, PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_focus_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setTimeoutAfter(if (id == TEST_ID) 10_000L else 0L)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        return try {
            manager.notify(CHANNEL, id, notification)
            true
        } catch (_: SecurityException) {
            current.value = readStatus().copy(failed = current.value.failed)
            false
        }
    }

    private var clearing = false

    @Synchronized
    fun setClearing(value: Boolean) {
        clearing = value
        if (value) withdraw()
    }

    private fun withdraw() {
        cancel()
        breakAlerts.reset()
        manager.cancel(CHANNEL, COMPLETION_ID)
        manager.cancel(CHANNEL, TEST_ID)
    }

    @Synchronized
    override fun reset() {
        withdraw()
        prefs.edit { clear() }
        refreshStatus()
    }

    companion object {
        private const val COMPLETION_ID = 0
        private const val TEST_ID = 1
        internal const val BREAK_ID = 2
        internal const val BREAK_ALARM = "com.pillbox.app.BREAK_ALARM"
        const val CHANNEL = "focus_complete"
        const val OPEN_FOCUS = "com.pillbox.app.OPEN_FOCUS"
        const val SESSION = "session"
        const val DEADLINE = "deadline"
    }
}
