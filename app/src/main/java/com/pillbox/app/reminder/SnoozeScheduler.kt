package com.pillbox.app.reminder

import android.app.PendingIntent
import android.content.Context
import com.pillbox.app.PillboxApplication
import com.pillbox.core.model.clock.Clock
import com.pillbox.core.model.contract.PillboxModule
import com.pillbox.core.model.reminder.ReminderNotification
import com.pillbox.core.model.reminder.SnoozeRules
import com.pillbox.core.model.reminder.SnoozeState
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

/** 仅由 PlatformReminderScheduler 持锁调用，与普通提醒共享许可检查，独立使用闹钟标识。 */
internal class SnoozeScheduler(
    private val context: Context,
    private val clock: Clock,
    private val alarms: ReminderAlarms,
    pillbox: () -> PillboxModule = { (context.applicationContext as PillboxApplication).pillbox },
    private val canNotify: () -> Boolean,
) {
    private val store by lazy {
        SnoozeStore(context, SnoozeRules(clock, pillbox()))
    }

    private fun newToken(): String? =
        if (ReminderIntents.hasSnoozeActivity(context)) UUID.randomUUID().toString() else null

    fun offer(notification: ReminderNotification, dailyTime: LocalTime): SnoozeAction? {
        val token = newToken() ?: return null
        val date = notification.localDate
        val end = date.plusDays(1).atStartOfDay(clock.zone()).toInstant()
        val offer = SnoozeState(notification, dailyTime, token, end)
        return if (store.offer(offer, canNotify())) SnoozeAction(date, token) else null
    }

    fun available(action: SnoozeAction) = store.available(action.date, action.token, canNotify())

    fun request(action: SnoozeAction, minutes: Int): Instant? {
        val pending = store.request(action.date, action.token, minutes, canNotify(), ::schedule) ?: return null
        return pending.triggerAt
    }

    fun deliver(action: SnoozeAction, post: (ReminderNotification, SnoozeAction?) -> Boolean): Boolean {
        val next = newToken()?.let { SnoozeAction(action.date, it) }
        return store.deliver(action.date, action.token, canNotify(), next?.token) { post(it, next) }
    }

    fun reconcile() {
        // 过期、已打卡和已撤权的条目在重排前清除。到点未投递的条目用原时点立即唤醒，
        // 与正常闹钟走同一广播接收路径，再次检查原计划，读取最新隐私设置。
        store.reconcile(canNotify(), ::cancel).keys.forEach(::schedule)
    }

    fun clear() = store.clear(::cancel)

    private fun schedule(state: SnoozeState) {
        val date = state.notification.localDate
        val intent = PendingIntent.getBroadcast(
            context, 0, ReminderIntents.snoozeAlarm(context, date, state.token),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // AlarmManager 只接受毫秒；向下取整可能使到点校验认为唤醒过早。
        val at = checkNotNull(state.triggerAt).plusNanos(999_999).toEpochMilli()
        if (alarms.canScheduleExact()) {
            try {
                alarms.setExact(at, intent)
                if (alarms.canScheduleExact()) return
            } catch (_: SecurityException) {
                // 与每日提醒一致，精确授权在调用期间被收回时退回非精确排期。
            }
        }
        alarms.setInexact(at, intent)
    }

    private fun cancel(date: LocalDate) {
        val existing = PendingIntent.getBroadcast(
            context, 0, ReminderIntents.snoozeAlarm(context, date),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (existing != null) {
            alarms.cancel(existing)
            existing.cancel()
        }
        ReminderNotifier.cancelSnoozed(context, date)
    }
}
