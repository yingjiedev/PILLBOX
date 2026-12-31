package com.pillbox.app.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.pillbox.app.PillboxApplication
import com.pillbox.core.model.focus.FocusDeadline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class FocusAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != FocusNotifications.ALARM) return
        val app = context.applicationContext as? PillboxApplication ?: return
        val id = intent.getStringExtra(FocusNotifications.SESSION)?.takeIf { it.isNotBlank() } ?: return
        val due = intent.getLongExtra(FocusNotifications.DUE, -1L)
        if (due < 0) return
        val result = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val saved = withTimeoutOrNull(7_000) { app.focus.reconcile(FocusDeadline(id, due)) }
                if (saved != true) {
                    val request = OneTimeWorkRequestBuilder<FocusDeliveryRetry>()
                        .addTag(FocusNotifications.ALARM)
                        .setInputData(workDataOf(FocusNotifications.SESSION to id, FocusNotifications.DUE to due))
                        .build()
                    WorkManager.getInstance(app).enqueue(request)
                }
            } finally {
                result.finish()
            }
        }
    }
}

/** 只重试原会话。清除或切到另一段后，旧任务不能触发新的结算。 */
class FocusDeliveryRetry(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? PillboxApplication ?: return Result.failure()
        val session = inputData.getString(FocusNotifications.SESSION) ?: return Result.failure()
        val due = inputData.getLong(FocusNotifications.DUE, -1L)
        if (due < 0) return Result.failure()
        if (app.focus.reconcile(FocusDeadline(session, due))) return Result.success()
        return if (runAttemptCount < 2) Result.retry() else Result.failure()
    }
}
