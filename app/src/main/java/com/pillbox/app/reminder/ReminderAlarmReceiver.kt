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
        val date = intent.getStringExtra(ReminderIntents.EXTRA_DATE)
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val boardId = intent.getStringExtra(ReminderIntents.EXTRA_BOARD_ID)
        if (date == null || boardId == null) return
        val triggerAt = intent.getLongExtra(ReminderIntents.EXTRA_TRIGGER_AT, Long.MIN_VALUE)
            .takeUnless { it == Long.MIN_VALUE }

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                // 广播有执行时限：首次打开数据库可能要等一会儿，超时就放弃这次投递。
                withTimeoutOrNull(DELIVERY_TIMEOUT_MS) { deliver(context, boardId, date, triggerAt) }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun deliver(context: Context, boardId: String, date: LocalDate, triggerAt: Long?) {
        // 广播回调拿到的是 ReceiverRestrictedContext，必须取 applicationContext 才能拿到 Application。
        val app = context.applicationContext as? PillboxApplication ?: return
        // 读药盒模块的快照而不是直接查库：打卡先改内存快照再异步落库，
        // 刚打完卡就查库可能还是旧值，导致重复提醒。
        if (!app.pillbox.storageState.value.isLoaded) app.pillbox.retryStorage()
        app.pillbox.awaitLoaded()
        if (!app.pillbox.storageState.value.isLoaded) return
        ReminderNotifier.deliverWithPrivacy(app.storage.privacySettings::settings) { privacy ->
            app.reminderScheduler.postIfScheduled(date) {
                postCurrentReminder(app, boardId, date, triggerAt, privacy)
            }
        }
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
        if (plan.boardId != boardId || date !in plan.dates) return false
        val currentTrigger = date.atTime(plan.time).atZone(app.medicationClock.zone()).toInstant().toEpochMilli()
        if (triggerAt != null && triggerAt != currentTrigger) return false
        if (app.medicationClock.now().toEpochMilli() < currentTrigger) return false
        val state = (app.pillbox.summaryOn(date) as? PillTodaySummary.Configured)?.state ?: return false
        // 药板已经换掉时，这条闹钟指向的日期不再属于当前板。
        if (state.boardId != boardId) return false
        // 已服用的日期不再提醒。
        if (state.record is PillRecordState.Taken) return false

        val text = ReminderNotificationText.of(
            privacy = privacy,
            date = date,
            pillIndex = state.pillIndex,
            pillKind = state.pillKind,
        )
        return ReminderNotifier.post(
            context = app,
            notification = ReminderNotification(localDate = date, boardId = boardId),
            text = text,
            showDetails = privacy.showReminderDetailsOnLockScreen,
        )
    }

    private companion object {
        /** 留给广播的处理时限，低于系统给广播的 10 秒限制。 */
        const val DELIVERY_TIMEOUT_MS: Long = 8_000
    }
}
