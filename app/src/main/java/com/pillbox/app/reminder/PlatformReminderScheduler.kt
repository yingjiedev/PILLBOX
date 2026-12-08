package com.pillbox.app.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.pillbox.core.model.clock.Clock
import com.pillbox.core.model.clock.SystemClock
import com.pillbox.core.model.reminder.PermissionState
import com.pillbox.core.model.reminder.ReminderPlan
import com.pillbox.core.model.reminder.ReminderScheduler
import java.time.LocalDate
import java.time.LocalTime

/**
 * 平台通知调度的当前实现。
 *
 * 用 [AlarmManager] 按本地日历日期排期；系统对待处理闹钟有数量上限，
 * 因此只排一个窗口，窗口之外的日期靠打开应用与后台兜底重排补上。
 *
 * 重排幂等：同一日期始终使用同一个 [PendingIntent]，
 * 排期时替换旧闹钟，计划里被移除的日期则连同已发出的通知一起取消，
 * 避免重复通知与过期提醒。
 */
class PlatformReminderScheduler(
    context: Context,
    private val clock: Clock = SystemClock(),
    private val state: ReminderStateStore = ReminderStateStore(context),
) : ReminderScheduler {

    private val appContext = context.applicationContext
    private val alarmManager = appContext.getSystemService(AlarmManager::class.java)
    private val notifications = NotificationManagerCompat.from(appContext)

    /** 由 Activity 注入的权限请求器；未注入时只回报当前状态。 */
    private var permissionRequester: ((callback: (Boolean) -> Unit) -> Unit)? = null

    private var pendingPermissionCallback: ((PermissionState) -> Unit)? = null

    /** 注入 Activity 侧的权限请求能力。 */
    fun attachPermissionRequester(requester: (callback: (Boolean) -> Unit) -> Unit) {
        permissionRequester = requester
    }

    /** Activity 收到系统权限结果时回调。 */
    fun onPermissionResult(granted: Boolean) {
        state.markPermissionAsked()
        val callback = pendingPermissionCallback
        pendingPermissionCallback = null
        callback?.invoke(if (granted) PermissionState.GRANTED else PermissionState.DENIED)
    }

    override fun schedule(plan: ReminderPlan) {
        val previous = state.scheduledDates() + state.notifiedDates()
        val current = plan.dates.map { it.toEpochDay() }.toSet()
        // 计划里被移除的日期：取消闹钟，并撤掉已经发出的通知。
        (previous - current).forEach { day ->
            cancelAlarm(day)
            cancelNotification(day)
        }
        plan.dates.forEach { date -> setAlarm(date, plan.time, plan.boardId) }
        state.setScheduledDates(current)
    }

    override fun cancelAll() {
        state.scheduledDates().forEach { cancelAlarm(it) }
        state.notifiedDates().forEach { cancelNotification(it) }
        state.clear()
        notifications.cancelAll()
    }

    override fun permissionState(): PermissionState {
        val granted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            notifications.areNotificationsEnabled()
        }
        if (granted) return PermissionState.GRANTED
        return if (state.hasAskedPermission()) PermissionState.DENIED else PermissionState.NOT_REQUESTED
    }

    override fun requestPermission(callback: (PermissionState) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            callback(permissionState())
            return
        }
        val requester = permissionRequester
        if (requester == null) {
            callback(permissionState())
            return
        }
        pendingPermissionCallback = callback
        requester { granted ->
            onPermissionResult(granted)
        }
    }

    override fun exactAlarmAllowed(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return alarmManager.canScheduleExactAlarms()
    }

    override fun requestExactAlarmPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
            data = Uri.parse("package:${appContext.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { appContext.startActivity(intent) }
    }

    /** 排一个日期的闹钟；触发时刻已过的日期不再排。 */
    private fun setAlarm(date: LocalDate, time: LocalTime, boardId: String) {
        val triggerAt = date.atTime(time).atZone(clock.zone()).toInstant().toEpochMilli()
        if (triggerAt <= clock.now().toEpochMilli()) return
        val pendingIntent = alarmIntent(date, boardId, PendingIntent.FLAG_UPDATE_CURRENT)
        if (exactAlarmAllowed()) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
        } else {
            // 没有精确闹钟权限时退化为非精确闹钟：仍会送达，但时间可能有偏差。
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
        }
    }

    /** 取消某个日期的闹钟。 */
    private fun cancelAlarm(epochDay: Long) {
        val intent = Intent(appContext, ReminderAlarmReceiver::class.java).apply {
            action = ReminderIntents.ACTION_ALARM
            data = ReminderIntents.alarmUri(epochDay)
        }
        val existing = PendingIntent.getBroadcast(
            appContext,
            requestCode(epochDay),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        alarmManager.cancel(existing)
        existing.cancel()
    }

    /** 撤回某个日期已经发出的通知。 */
    private fun cancelNotification(epochDay: Long) {
        notifications.cancel(notificationId(epochDay))
    }

    private fun alarmIntent(
        date: LocalDate,
        boardId: String,
        flags: Int,
    ): PendingIntent {
        val intent = Intent(appContext, ReminderAlarmReceiver::class.java).apply {
            action = ReminderIntents.ACTION_ALARM
            data = ReminderIntents.alarmUri(date.toEpochDay())
            putExtra(ReminderIntents.EXTRA_DATE, date.toString())
            putExtra(ReminderIntents.EXTRA_BOARD_ID, boardId)
        }
        return PendingIntent.getBroadcast(
            appContext,
            requestCode(date.toEpochDay()),
            intent,
            flags or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** 同一日期始终使用同一个请求码，换时间或换板时直接替换旧闹钟。 */
    private fun requestCode(epochDay: Long): Int = (epochDay.toInt() and 0x7FFFFFFF)

    /** 同一日期的通知使用同一个通知 ID，便于撤回。 */
    private fun notificationId(epochDay: Long): Int = (epochDay.toInt() and 0x7FFFFFFF)
}
