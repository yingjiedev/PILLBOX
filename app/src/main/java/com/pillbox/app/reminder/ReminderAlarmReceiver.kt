package com.pillbox.app.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.pillbox.app.PillboxApplication
import com.pillbox.core.model.medbox.PillBoard
import com.pillbox.core.model.privacy.PrivacySettings
import com.pillbox.core.model.privacy.ReminderNotificationText
import com.pillbox.core.model.reminder.ReminderNotification
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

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
                deliver(context, boardId, date)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun deliver(context: Context, boardId: String, date: LocalDate) {
        // 广播回调拿到的是 ReceiverRestrictedContext，必须取 applicationContext 才能拿到 Application。
        val app = context.applicationContext as? PillboxApplication ?: return
        val board: PillBoard = app.storage.boards.boards().firstOrNull { it.id == boardId } ?: return
        val index = board.indexOf(date) ?: return
        // 已服用的日期不再提醒。
        if (app.storage.medicationLogs.logOn(boardId, date) != null) return
        if (!app.reminderScheduler.permissionState().isGranted()) return

        val privacy: PrivacySettings = app.storage.privacySettings.settings()
        val pillKind = board.kindOf(index)
        val text = ReminderNotificationText.of(
            privacy = privacy,
            date = date,
            pillIndex = index,
            pillKind = pillKind,
        )
        ReminderNotifier.post(
            context = context,
            notification = ReminderNotification(localDate = date, boardId = boardId),
            text = text,
            showDetails = privacy.showReminderDetailsOnLockScreen,
        )
        ReminderStateStore(context).addNotifiedDate(date.toEpochDay())
    }
}
