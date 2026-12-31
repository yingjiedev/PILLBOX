package com.pillbox.app.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.work.WorkManager
import com.pillbox.app.MainActivity
import com.pillbox.app.R
import com.pillbox.core.model.focus.FocusDeadline
import com.pillbox.core.model.focus.FocusReminder
import com.pillbox.core.model.reminder.PermissionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class FocusPermissions(
    val enabled: Boolean,
    val permission: PermissionState,
    val channel: Boolean,
    val exact: Boolean,
    val failed: Boolean = false,
) {
    val warning: String?
        get() = when {
            !enabled -> null
            permission != PermissionState.GRANTED -> "通知未授权，专注计时可用，到点不会通知。"
            !channel -> "专注结束通知已被系统关闭，计时仍可用。"
            failed -> "未能安排专注提醒，计时仍可用。"
            !exact -> "未使用精确闹钟，专注结束提醒可能延迟。"
            else -> null
        }
}

/** 只与服药共享应用级授权，不共享排期、通知标识、渠道或降级状态。 */
class FocusNotifications internal constructor(
    private val app: Context,
    private val permissions: PlatformReminderScheduler,
    private val alarms: ReminderAlarms = SystemReminderAlarms(
        app.getSystemService(AlarmManager::class.java), AlarmManager.ELAPSED_REALTIME_WAKEUP,
    ),
    private val notificationPermission: () -> PermissionState = permissions::permissionState,
) : FocusReminder {
    private val prefs = app.getSharedPreferences("focus_reminders", Context.MODE_PRIVATE)
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val enabled get() = prefs.getBoolean("enabled", true)
    private val state = MutableStateFlow(readPermissions())
    internal val status = state.asStateFlow()

    private fun readPermissions(): FocusPermissions {
        return try {
            if (manager.getNotificationChannel(CHANNEL) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(CHANNEL, "专注结束", NotificationManager.IMPORTANCE_HIGH).apply {
                        enableVibration(true)
                        setShowBadge(false)
                    },
                )
            }
            FocusPermissions(
                enabled, notificationPermission(),
                (manager.getNotificationChannel(CHANNEL)?.importance ?: 0) > NotificationManager.IMPORTANCE_NONE,
                alarms.canScheduleExact(),
            )
        } catch (_: RuntimeException) {
            FocusPermissions(enabled, PermissionState.DENIED, channel = false, exact = false, failed = true)
        }
    }

    @Synchronized
    internal fun setEnabled(value: Boolean) {
        prefs.edit().putBoolean("enabled", value).apply()
        if (!value) {
            replace(null)
            runCatching { manager.cancel(CHANNEL, ID) }
        }
        state.value = readPermissions()
    }

    internal fun requestNotification(refresh: () -> Unit) {
        if (permissions.permissionState() == PermissionState.NOT_REQUESTED) {
            permissions.requestPermission { refresh() }
        } else {
            openSettings(channel = false)
        }
    }

    internal fun requestExact() = permissions.requestExactAlarmPermission()

    internal fun openSettings(channel: Boolean = true) {
        val action = if (channel) Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS
        else Settings.ACTION_APP_NOTIFICATION_SETTINGS
        val intent = Intent(action).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, app.packageName)
            if (channel) putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { app.startActivity(intent) }.onFailure { if (channel) openSettings(false) }
    }

    private fun alarmIntent() = Intent(app, FocusAlarmReceiver::class.java).setAction(ALARM)

    private fun cancelAlarm() {
        val existing = PendingIntent.getBroadcast(
            app, ID, alarmIntent(), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        alarms.cancel(existing)
        existing.cancel()
    }

    @Synchronized
    override fun replace(deadline: FocusDeadline?) {
        val current = readPermissions()
        state.value = try {
            cancelAlarm()
            if (deadline != null && current.enabled && current.channel &&
                current.permission == PermissionState.GRANTED
            ) {
                current.copy(exact = schedule(deadline, current.exact))
            } else current
        } catch (_: RuntimeException) {
            current.copy(failed = true)
        }
    }

    private fun schedule(deadline: FocusDeadline, exact: Boolean): Boolean {
        val intent = alarmIntent().apply {
            putExtra(SESSION, deadline.sessionId)
            putExtra(DUE, deadline.elapsedNanos)
        }
        val operation = PendingIntent.getBroadcast(
            app, ID, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // 向上取整，不能因为毫秒截断而提前消费一次性闹钟。
        val at = (deadline.elapsedNanos + 999_999L) / 1_000_000L
        if (exact) {
            try {
                alarms.setExact(at, operation)
                if (alarms.canScheduleExact()) return true
            } catch (_: SecurityException) {
                // 检查与设置之间撤权，退回允许休眠时投递的非精确闹钟。
            }
        }
        alarms.setInexact(at, operation)
        return false
    }

    @Synchronized
    override fun post() {
        val current = readPermissions()
        state.value = current
        if (!current.enabled || !current.channel || current.permission != PermissionState.GRANTED) return
        if (Build.VERSION.SDK_INT >= 33 &&
            app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        try {
            val open = PendingIntent.getActivity(
                app, ID, Intent(app, MainActivity::class.java).apply {
                    action = OPEN
                    flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                }, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val notification = NotificationCompat.Builder(app, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle("计时结束")
                .setContentText("时间到了，休息一下吧。")
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .setContentIntent(open)
                .build()
            manager.notify(CHANNEL, ID, notification)
        } catch (_: RuntimeException) {
            state.value = readPermissions().copy(failed = true)
        }
    }

    @Synchronized
    override fun clear() {
        prefs.edit().clear().apply()
        runCatching { WorkManager.getInstance(app).cancelAllWorkByTag(ALARM) }
        replace(null)
        runCatching { manager.cancel(CHANNEL, ID) }
    }

    internal companion object {
        const val CHANNEL = "pillbox_focus_end"
        const val ID = 74
        const val OPEN = "com.pillbox.app.action.OPEN_FOCUS"
        const val ALARM = "com.pillbox.app.action.FOCUS_END"
        const val SESSION = "focus_session"
        const val DUE = "focus_deadline"
    }
}
