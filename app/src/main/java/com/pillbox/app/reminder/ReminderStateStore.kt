package com.pillbox.app.reminder

import android.content.Context

/**
 * 提醒排期的本地状态。
 *
 * 只记录「哪些日期排了闹钟」「哪些日期已经发过通知」，
 * 不含药名、剂量或症状内容；清除数据时一并清空。
 */
class ReminderStateStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    /** 已排闹钟的日期（epochDay）。 */
    fun scheduledDates(): Set<Long> = prefs.getStringSet(KEY_SCHEDULED, emptySet())
        .orEmpty()
        .mapNotNull { it.toLongOrNull() }
        .toSet()

    /** 覆盖已排闹钟的日期。 */
    fun setScheduledDates(days: Set<Long>) {
        prefs.edit()
            .putStringSet(KEY_SCHEDULED, days.map(Long::toString).toSet())
            .apply()
    }

    /** 已发出通知的日期（epochDay）。 */
    fun notifiedDates(): Set<Long> = prefs.getStringSet(KEY_NOTIFIED, emptySet())
        .orEmpty()
        .mapNotNull { it.toLongOrNull() }
        .toSet()

    /** 记下一条已发出的通知。 */
    fun addNotifiedDate(day: Long) {
        prefs.edit()
            .putStringSet(KEY_NOTIFIED, (notifiedDates() + day).map(Long::toString).toSet())
            .apply()
    }

    /** 是否已经向用户询问过通知权限。 */
    fun hasAskedPermission(): Boolean = prefs.getBoolean(KEY_ASKED_PERMISSION, false)

    /** 记录已询问过通知权限。 */
    fun markPermissionAsked() {
        prefs.edit().putBoolean(KEY_ASKED_PERMISSION, true).apply()
    }

    /** 清空排期与已通知日期；保留「是否询问过权限」，避免重复弹窗。 */
    fun clearScheduling() {
        prefs.edit()
            .remove(KEY_SCHEDULED)
            .remove(KEY_NOTIFIED)
            .apply()
    }

    private companion object {
        const val FILE_NAME = "pillbox_reminders"
        const val KEY_SCHEDULED = "scheduled_dates"
        const val KEY_NOTIFIED = "notified_dates"
        const val KEY_ASKED_PERMISSION = "asked_permission"
    }
}
