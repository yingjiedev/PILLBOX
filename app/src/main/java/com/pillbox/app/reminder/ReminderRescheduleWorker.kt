package com.pillbox.app.reminder

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.pillbox.app.PillboxApplication
import com.pillbox.core.model.reminder.ReminderScheduleStatus
import java.util.concurrent.TimeUnit

/**
 * 后台兜底重排。
 *
 * 系统可能在设备重启、应用更新或被系统回收后丢掉待处理闹钟，
 * 这里定期把窗口内的计划重新排一次，保证提醒不会长期缺失。
 */
class ReminderRescheduleWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? PillboxApplication ?: return Result.success()
        if (!app.pillbox.storageState.value.isLoaded) app.pillbox.retryStorage()
        app.pillbox.awaitLoaded()
        if (!app.pillbox.storageState.value.isLoaded) return Result.retry()
        app.pillbox.rollContinuous()
        app.reminderCoordinator.refresh()
        if (app.refillScheduler.refresh().isFailure) return Result.retry()
        return if (app.reminderCoordinator.scheduleStatus.value == ReminderScheduleStatus.FAILED) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    companion object {
        /** 周期任务名；同名任务只保留一个。 */
        const val WORK_NAME: String = "pillbox_reminder_reschedule"

        /** 兜底重排的周期：12 小时一次。 */
        private const val INTERVAL_HOURS: Long = 12

        /** 安排周期任务；重复调用会按当前参数更新同名任务，不会重复排队。 */
        fun enqueue(context: Context) {
            val request = PeriodicWorkRequestBuilder<ReminderRescheduleWorker>(
                INTERVAL_HOURS,
                TimeUnit.HOURS,
            )
                .setConstraints(Constraints.NONE)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }
    }
}
