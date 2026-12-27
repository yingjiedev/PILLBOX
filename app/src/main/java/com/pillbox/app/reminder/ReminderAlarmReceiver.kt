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

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                // 广播有执行时限：首次打开数据库可能要等一会儿，超时就放弃这次投递。
                withTimeoutOrNull(DELIVERY_TIMEOUT_MS) { deliver(context, boardId, date) }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun deliver(context: Context, boardId: String, date: LocalDate) {
        // 广播回调拿到的是 ReceiverRestrictedContext，必须取 applicationContext 才能拿到 Application。
        val app = context.applicationContext as? PillboxApplication ?: return
        // 读药盒模块的快照而不是直接查库：打卡先改内存快照再异步落库，
        // 刚打完卡就查库可能还是旧值，导致重复提醒。
        app.pillbox.awaitLoaded()
        if (date != app.medicationClock.today()) return
        val plan = app.pillbox.reminderPlan(date, date) ?: return
        if (plan.boardId != boardId || date !in plan.dates) return
        val now = app.medicationClock.now().atZone(app.medicationClock.zone())
        if (now.toLocalTime() < plan.time) return
        val state = (app.pillbox.summaryOn(date) as? PillTodaySummary.Configured)?.state ?: return
        // 药板已经换掉时，这条闹钟指向的日期不再属于当前板。
        if (state.boardId != boardId) return
        // 已服用的日期不再提醒。
        if (state.record is PillRecordState.Taken) return
        if (!app.reminderScheduler.permissionState().isGranted()) return

        val privacy: PrivacySettings = app.storage.privacySettings.settings()
        val text = ReminderNotificationText.of(
            privacy = privacy,
            date = date,
            pillIndex = state.pillIndex,
            pillKind = state.pillKind,
        )
        val posted = ReminderNotifier.post(
            context = context,
            notification = ReminderNotification(localDate = date, boardId = boardId),
            text = text,
            showDetails = privacy.showReminderDetailsOnLockScreen,
        )
        if (posted) ReminderStateStore(context).addNotifiedDate(date.toEpochDay())
    }

    private companion object {
        /** 留给广播的处理时限，低于系统给广播的 10 秒限制。 */
        const val DELIVERY_TIMEOUT_MS: Long = 8_000
    }
}
