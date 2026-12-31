package com.pillbox.app.reminder

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.os.Build

internal interface ReminderAlarms {
    fun canScheduleExact(): Boolean
    fun setExact(triggerAt: Long, intent: PendingIntent)
    fun setInexact(triggerAt: Long, intent: PendingIntent)
    fun cancel(intent: PendingIntent)
}

internal class SystemReminderAlarms(
    private val manager: AlarmManager,
    private val type: Int = AlarmManager.RTC_WAKEUP,
) : ReminderAlarms {
    override fun canScheduleExact(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager.canScheduleExactAlarms()

    @SuppressLint("ScheduleExactAlarm") // 调度器先检查授权，并处理排期时的权限撤销。
    override fun setExact(triggerAt: Long, intent: PendingIntent) =
        manager.setExactAndAllowWhileIdle(type, triggerAt, intent)

    override fun setInexact(triggerAt: Long, intent: PendingIntent) =
        manager.setAndAllowWhileIdle(type, triggerAt, intent)

    override fun cancel(intent: PendingIntent) = manager.cancel(intent)
}
