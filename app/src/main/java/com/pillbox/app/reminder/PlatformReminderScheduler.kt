package com.pillbox.app.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.pillbox.app.PillboxApplication
import com.pillbox.core.model.clock.Clock
import com.pillbox.core.model.clock.SystemClock
import com.pillbox.core.model.reminder.PermissionState
import com.pillbox.core.model.reminder.ReminderCoordinator
import com.pillbox.core.model.reminder.ReminderNotification
import com.pillbox.core.model.reminder.ReminderPlan
import com.pillbox.core.model.reminder.ReminderScheduler
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
class PlatformReminderScheduler internal constructor(
    context: Context,
    private val clock: Clock = SystemClock(),
    private val state: ReminderStateStore = ReminderStateStore(context),
    private val alarms: ReminderAlarms = SystemReminderAlarms(context.getSystemService(AlarmManager::class.java)),
) : ReminderScheduler {

    private val appContext = context.applicationContext
    private val notifications = NotificationManagerCompat.from(appContext)
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val snoozes = SnoozeScheduler(appContext, clock, alarms) {
        permissionState() == PermissionState.GRANTED && notificationChannel() != null
    }

    @Volatile
    private var lastScheduleUsedFallback = false

    /** 由 Activity 注入的权限请求器；未注入时只回报当前状态。 */
    private var permissionRequester: (() -> Unit)? = null

    private var pendingPermissionCallback: ((PermissionState) -> Unit)? = null

    /** 注入 Activity 侧的权限请求能力。 */
    fun attachPermissionRequester(requester: () -> Unit): () -> Unit {
        permissionRequester = requester
        return {
            if (permissionRequester === requester) {
                permissionRequester = null
                pendingPermissionCallback = null
            }
        }
    }

    /** Activity 收到系统权限结果时回调。 */
    fun onPermissionResult(granted: Boolean) {
        state.markPermissionAsked()
        val callback = pendingPermissionCallback
        pendingPermissionCallback = null
        callback?.invoke(if (granted) permissionState() else PermissionState.DENIED)
    }

    @Synchronized
    override fun schedule(plan: ReminderPlan): ReminderPlan {
        val previous = knownDates()
        val current = plan.dates.map { it.toEpochDay() }.toSet()
        // 时钟回拨或时区切换后，已提醒日期仍属当前计划，保留通知但不再唤醒设备。
        val notified = current.intersect(state.notifiedDates())
        val pending = plan.copy(boardIdsByDate = plan.boardIdsByDate.filterKeys { it.toEpochDay() !in notified })
        val scheduled = state.scheduledDates().intersect(current - notified).toMutableSet()
        state.trackCleanup(previous + current)
        state.setScheduledDates(scheduled)
        // 计划里被移除的日期：取消闹钟，并撤掉已经发出的通知。
        (previous - current).forEach { day ->
            cancelAlarm(day)
            cancelNotification(day)
        }
        notified.forEach(::cancelAlarm)
        try {
            lastScheduleUsedFallback = !tryScheduleExact(pending, scheduled)
            if (lastScheduleUsedFallback) {
                // 撤权可能取消这一轮已成功设置的精确闹钟。重排整个窗口。
                scheduled.clear()
                scheduleDates(pending, scheduled) { triggerAt, intent ->
                    alarms.setInexact(triggerAt, intent)
                    true
                }
            }
        } finally {
            state.setScheduledDates(scheduled)
        }
        state.trackCleanup(current)
        // 启动和系统广播在后台线程同步重建；从界面刷新时不在主线程读延后文件。
        if (Looper.myLooper() == Looper.getMainLooper()) {
            background.launch {
                synchronized(this@PlatformReminderScheduler) {
                    safelySnooze { snoozes.reconcile() }
                }
            }
        } else {
            snoozes.reconcile()
        }
        return pending
    }

    @Synchronized
    override fun cancelAll() {
        // 已记录日期之外再按窗口扫一遍：清数据或落盘前进程被杀时，
        // 状态可能不完整，只靠记录会漏掉仍在系统里的闹钟。
        val today = clock.today().toEpochDay()
        val window = ReminderCoordinator.DEFAULT_WINDOW_DAYS.toLong()
        val known = knownDates()
        val sweep = (today - 1)..(today + window + 1)
        state.trackCleanup(known)
        state.setScheduledDates(emptySet())
        snoozes.clear()
        (known + sweep).distinct().forEach { cancelAlarm(it) }
        // 刚提交的通知可能还没有出现在 activeNotifications 中，先按已知日期撤销。
        known.forEach(::cancelNotification)
        ReminderNotifier.cancelTest(appContext)
        // 未启用服药提醒时也会走这里，不能撤销专注等其他渠道的通知。
        appContext.getSystemService(NotificationManager::class.java)
            .activeNotifications.filter {
                it.notification.channelId == ReminderNotifier.CHANNEL_ID && it.tag != RefillScheduler.NOTIFICATION_TAG
            }
            .forEach { notifications.cancel(it.tag, it.id) }
        state.clearScheduling()
        lastScheduleUsedFallback = false
    }

    // cleanupDates 保留计划内已投递和未清理的日期。历史去重记录无需在每次刷新时重复撤销。
    private fun knownDates(): Set<Long> = state.scheduledDates() + state.cleanupDates()

    /** 与重排和清除串行，防止已经取消的广播再次显示通知。 */
    @Synchronized
    internal fun postIfScheduled(date: LocalDate, post: () -> Boolean) {
        val day = date.toEpochDay()
        if (day in state.scheduledDates() && day !in state.notifiedDates() && post()) {
            state.addNotifiedDate(day)
        }
    }

    /** 仅从正式提醒投递路径调用。延后入口不可用时仍应发送原有提醒。 */
    @Synchronized
    internal fun offerSnooze(notification: ReminderNotification, time: LocalTime): SnoozeAction? =
        safelySnooze { snoozes.offer(notification, time) }

    internal suspend fun isSnoozeAvailable(action: SnoozeAction): Boolean =
        withLoadedSnoozes { snoozes.available(action) } == true

    internal suspend fun requestSnooze(action: SnoozeAction, minutes: Int): Instant? = withLoadedSnoozes {
        snoozes.request(action, minutes)?.also {
            cancelNotification(action.date.toEpochDay())
            ReminderNotifier.cancelSnoozed(appContext, action.date)
        }
    }

    private suspend fun <T> withLoadedSnoozes(block: () -> T): T? = withContext(Dispatchers.IO) {
        val pillbox = (appContext as PillboxApplication).pillbox
        if (!pillbox.storageState.value.isLoaded) pillbox.retryStorage()
        pillbox.awaitLoaded()
        synchronized(this@PlatformReminderScheduler) { safelySnooze(block) }
    }

    @Synchronized
    internal fun postSnoozeIfDue(
        action: SnoozeAction,
        post: (ReminderNotification, SnoozeAction?) -> Boolean,
    ) {
        safelySnooze { snoozes.deliver(action, post) }
    }

    private fun <T> safelySnooze(block: () -> T): T? = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        // 不记录日期、文件路径或操作令牌。待发项可由后续重排恢复。
        Log.w("PillboxReminder", "延后提醒操作未完成")
        null
    }

    override fun permissionState(): PermissionState {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                return if (state.hasAskedPermission()) PermissionState.DENIED else PermissionState.NOT_REQUESTED
            }
        }
        // 应用级通知被关闭时，提供系统设置入口。
        return if (notifications.areNotificationsEnabled()) {
            PermissionState.GRANTED
        } else {
            PermissionState.DENIED
        }
    }

    override fun requestPermission(callback: (PermissionState) -> Unit) {
        val current = permissionState()
        val requester = permissionRequester
        if (current != PermissionState.NOT_REQUESTED || requester == null || pendingPermissionCallback != null) {
            callback(current)
            return
        }
        pendingPermissionCallback = callback
        requester()
    }

    override fun notificationChannel() =
        appContext.getSystemService(NotificationManager::class.java).reminderChannel(ReminderNotifier.CHANNEL_ID)

    @Synchronized
    override fun sendTest() = ReminderNotifier.postTest(appContext)

    override fun openNotificationChannelSettings() = openChannel(ReminderNotifier.CHANNEL_ID)

    fun openChannel(channelId: String) {
        val channelSettings = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, appContext.packageName)
            putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (!notifications.areNotificationsEnabled()) return openAppNotificationSettings()
        runCatching { appContext.startActivity(channelSettings) }.onFailure {
            openAppNotificationSettings()
        }
    }

    private fun openAppNotificationSettings() {
        val appSettings = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, appContext.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { appContext.startActivity(appSettings) }
    }

    override fun exactAlarmAllowed(): Boolean = !lastScheduleUsedFallback && exactAlarmPermissionGranted()

    override fun exactAlarmPermissionGranted(): Boolean = alarms.canScheduleExact()

    override fun requestExactAlarmPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
            data = Uri.parse("package:${appContext.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { appContext.startActivity(intent) }
    }

    private fun tryScheduleExact(plan: ReminderPlan, scheduled: MutableSet<Long>): Boolean {
        if (!alarms.canScheduleExact()) return false
        val completed = scheduleDates(plan, scheduled) { triggerAt, intent ->
            try {
                alarms.setExact(triggerAt, intent)
                true
            } catch (_: SecurityException) {
                // 检查通过后，调用精确闹钟 API 时仍可能被系统拒绝。
                false
            }
        }
        return completed && alarms.canScheduleExact()
    }

    private fun scheduleDates(
        plan: ReminderPlan,
        scheduled: MutableSet<Long>,
        set: (Long, PendingIntent) -> Boolean,
    ): Boolean {
        for ((date, boardId) in plan.boardIdsByDate) {
            val day = date.toEpochDay()
            scheduled.remove(day)
            if (!setAlarm(date, plan.time, boardId, set)) return false
            scheduled.add(day)
        }
        return true
    }

    /** 排一个日期的闹钟；触发时刻已过的日期不再排。 */
    private fun setAlarm(
        date: LocalDate,
        time: LocalTime,
        boardId: String,
        set: (Long, PendingIntent) -> Boolean,
    ): Boolean {
        val triggerAt = date.atTime(time).atZone(clock.zone()).toInstant().toEpochMilli()
        // 先撤销旧对象，避免新排期失败时旧闹钟读到新时间的载荷。
        cancelAlarm(date.toEpochDay())
        if (triggerAt <= clock.now().toEpochMilli()) {
            // 保留当天已送达的通知。
            return true
        }
        val pendingIntent = alarmIntent(date, boardId, triggerAt)
        return set(triggerAt, pendingIntent)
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
        alarms.cancel(existing)
        existing.cancel()
    }

    /** 撤回某个日期已经发出的通知。 */
    private fun cancelNotification(epochDay: Long) {
        notifications.cancel(notificationId(epochDay))
    }

    private fun alarmIntent(
        date: LocalDate,
        boardId: String,
        triggerAt: Long,
    ): PendingIntent {
        val intent = Intent(appContext, ReminderAlarmReceiver::class.java).apply {
            action = ReminderIntents.ACTION_ALARM
            data = ReminderIntents.alarmUri(date.toEpochDay())
            putExtra(ReminderIntents.EXTRA_DATE, date.toString())
            putExtra(ReminderIntents.EXTRA_BOARD_ID, boardId)
            putExtra(ReminderIntents.EXTRA_TRIGGER_AT, triggerAt)
        }
        return PendingIntent.getBroadcast(
            appContext,
            requestCode(date.toEpochDay()),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** 同一日期始终使用同一个请求码，换时间或换板时直接替换旧闹钟。 */
    private fun requestCode(epochDay: Long): Int = (epochDay.toInt() and 0x7FFFFFFF)

    /** 同一日期的通知使用同一个通知 ID，便于撤回。 */
    private fun notificationId(epochDay: Long): Int = (epochDay.toInt() and 0x7FFFFFFF)
}
