package com.pillbox.app.reminder

import android.app.NotificationManager
import com.pillbox.core.model.reminder.ReminderChannel

/** 静默渠道可能仍保留之前的铃声 URI 和振动标记。 */
internal fun NotificationManager.reminderChannel(id: String): ReminderChannel? {
    val channel = getNotificationChannel(id) ?: return null
    if (channel.importance <= NotificationManager.IMPORTANCE_NONE) return null
    val canAlert = channel.importance >= NotificationManager.IMPORTANCE_DEFAULT
    return ReminderChannel(
        sound = canAlert && channel.sound != null,
        vibration = canAlert && channel.shouldVibrate(),
    )
}
