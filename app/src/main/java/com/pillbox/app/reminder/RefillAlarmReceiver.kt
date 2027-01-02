package com.pillbox.app.reminder

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.pillbox.app.MainActivity
import com.pillbox.app.PillboxApplication
import com.pillbox.app.R
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val ACTION_REFILL = "com.pillbox.app.action.REFILL_ALARM"
private const val EXTRA_REVISION = "com.pillbox.app.extra.REFILL_REVISION"
private const val REFILL_ID = 1
internal const val OPEN_REFILL = "com.pillbox.app.action.OPEN_REFILL"

class RefillAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_REFILL) return
        val app = context.applicationContext as? PillboxApplication ?: return
        val boardId = intent.getStringExtra(ReminderIntents.EXTRA_BOARD_ID)?.takeIf { it.isNotBlank() } ?: return
        val revision = intent.getLongExtra(EXTRA_REVISION, -1L)
        if (revision < 0) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                withTimeoutOrNull(8_000L) {
                    if (!app.pillbox.storageState.value.isLoaded) app.pillbox.retryStorage()
                    app.pillbox.awaitLoaded()
                    app.refillScheduler.deliver(boardId, revision)
                }
            } finally {
                pending.finish()
            }
        }
    }
}

/** 同一时刻只存在一条备药排期。闹钟组件、操作、通知标签均独立于每日和延后提醒。 */
internal class AndroidRefillPlatform(private val context: Context) : RefillPlatform {
    private val alarms = SystemReminderAlarms(context.getSystemService(AlarmManager::class.java))
    private val notifications = NotificationManagerCompat.from(context)

    override fun canNotify(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return notifications.areNotificationsEnabled() &&
            context.getSystemService(NotificationManager::class.java)
                .reminderChannel(ReminderNotifier.CHANNEL_ID) != null
    }

    private fun alarmIntent() = Intent(context, RefillAlarmReceiver::class.java).setAction(ACTION_REFILL)

    override fun schedule(boardId: String, revision: Long, triggerAt: Instant) {
        val intent = alarmIntent()
            .putExtra(ReminderIntents.EXTRA_BOARD_ID, boardId)
            .putExtra(EXTRA_REVISION, revision)
        val alarm = PendingIntent.getBroadcast(
            context, REFILL_ID, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val millis = triggerAt.plusNanos(999_999).toEpochMilli()
        if (alarms.canScheduleExact()) {
            try {
                alarms.setExact(millis, alarm)
                if (alarms.canScheduleExact()) return
            } catch (_: SecurityException) {
                // 调用期间撤销精确闹钟授权，降级到普通闹钟。
            }
        }
        alarms.setInexact(millis, alarm)
    }

    override fun cancelAlarm() {
        val alarm = PendingIntent.getBroadcast(
            context, REFILL_ID, alarmIntent(), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        alarms.cancel(alarm)
        alarm.cancel()
    }

    @SuppressLint("MissingPermission") // 发送前通过 canNotify 检查应用和渠道权限，仍处理调用时撤权。
    override fun post(): Boolean {
        if (!canNotify()) return false
        val open = Intent(context, MainActivity::class.java).apply {
            action = OPEN_REFILL
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val content = PendingIntent.getActivity(
            context, REFILL_ID, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, ReminderNotifier.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("你有一条提醒")
            .setContentText("打开「有时」，查看准备事项")
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(content)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .build()
        return try {
            notifications.notify(RefillScheduler.NOTIFICATION_TAG, REFILL_ID, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    override fun cancelNotification() = notifications.cancel(RefillScheduler.NOTIFICATION_TAG, REFILL_ID)
}
