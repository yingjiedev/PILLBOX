package com.pillbox.app.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.pillbox.app.PillboxApplication
import com.pillbox.core.model.medbox.PillRecordState
import com.pillbox.core.model.medbox.PillTodaySummary
import com.pillbox.core.model.privacy.PrivacySettings
import com.pillbox.core.model.privacy.ReminderNotificationText
import com.pillbox.core.model.reminder.ReminderNotification
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 闹钟到点后的通知投递。
 *
 * 触发时再查一次记录：该日已服用就不再提醒，
 * 避免「已经打卡仍然收到提醒」。
 */
class ReminderAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? PillboxApplication ?: return
        val snooze = if (intent.action == ReminderIntents.ACTION_SNOOZE_ALARM) {
            ReminderIntents.extractSnooze(intent) ?: return
        } else {
            null
        }
        val date = snooze?.date ?: intent.getStringExtra(ReminderIntents.EXTRA_DATE)
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return
        val boardId = intent.getStringExtra(ReminderIntents.EXTRA_BOARD_ID)
        if (snooze == null && boardId == null) return
        val triggerAt = intent.getLongExtra(ReminderIntents.EXTRA_TRIGGER_AT, Long.MIN_VALUE)
            .takeUnless { it == Long.MIN_VALUE }

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                // 广播有执行时限：首次打开数据库可能要等一会儿，超时就放弃这次投递。
                withTimeoutOrNull(DELIVERY_TIMEOUT_MS) {
                    deliver(app) { privacy ->
                        if (snooze != null) {
                            app.reminderScheduler.postSnoozeIfDue(snooze) { source, next ->
                                postNotification(app, source, privacy, next, delayed = true)
                            }
                        } else if (boardId != null) {
                            app.reminderScheduler.postIfScheduled(date) {
                                postCurrentReminder(app, boardId, date, triggerAt, privacy)
                            }
                        }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun deliver(app: PillboxApplication, post: (PrivacySettings) -> Unit) {
        // 读药盒模块的快照而不是直接查库：打卡先改内存快照再异步落库，
        // 刚打完卡就查库可能还是旧值，导致重复提醒。
        if (!app.pillbox.storageState.value.isLoaded) app.pillbox.retryStorage()
        app.pillbox.awaitLoaded()
        if (!app.pillbox.storageState.value.isLoaded) return
        ReminderNotifier.deliverWithPrivacy(app.storage.privacySettings::settings, post)
        // 先核对原排期并投递，随后落盘接续指针，避免重排撤掉刚刚到期的闹钟。
        app.pillbox.rollContinuous()
    }

    private fun postCurrentReminder(
        app: PillboxApplication,
        boardId: String,
        date: LocalDate,
        triggerAt: Long?,
        privacy: PrivacySettings,
    ): Boolean {
        if (date != app.medicationClock.today()) return false
        val plan = app.pillbox.reminderPlan(date, date) ?: return false
        if (plan.boardIdsByDate[date] != boardId) return false
        val currentTrigger = date.atTime(plan.time).atZone(app.medicationClock.zone()).toInstant().toEpochMilli()
        if (triggerAt != null && triggerAt != currentTrigger) return false
        if (app.medicationClock.now().toEpochMilli() < currentTrigger) return false
        val source = ReminderNotification(date, boardId)
        val action = app.reminderScheduler.offerSnooze(source, plan.time)
        return postNotification(app, source, privacy, action, delayed = false)
    }

    private fun postNotification(
        app: PillboxApplication,
        source: ReminderNotification,
        privacy: PrivacySettings,
        action: SnoozeAction?,
        delayed: Boolean,
    ): Boolean {
        val date = source.localDate
        val state = (app.pillbox.summaryOn(date) as? PillTodaySummary.Configured)?.state ?: return false
        // 再次核对计划日归属，板末当天仍可能属于上一板。
        if (state.boardId != source.boardId || state.record != PillRecordState.NotRecorded) return false

        val text = ReminderNotificationText.of(
            privacy = privacy,
            date = date,
            pillIndex = state.pillIndex,
            pillKind = state.pillKind,
        )
        return ReminderNotifier.post(
            context = app,
            notification = source,
            text = text,
            showDetails = privacy.showReminderDetailsOnLockScreen,
            snooze = action,
            delayed = delayed,
        )
    }

    private companion object {
        /** 留给广播的处理时限，低于系统给广播的 10 秒限制。 */
        const val DELIVERY_TIMEOUT_MS: Long = 8_000
    }
}
