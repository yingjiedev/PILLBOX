package com.pillbox.app.reminder

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.pillbox.core.model.reminder.PermissionState
import com.pillbox.core.model.reminder.ReminderPlan
import com.pillbox.core.model.reminder.ReminderScheduler

/**
 * 平台通知调度的当前实现。
 *
 * 排期、深链与权限请求由 #5 / #6 接入；这里先提供「取消全部」，
 * 让清除数据在接入提醒前也能保证不残留通知。替换本类不影响调用方。
 */
class PlatformReminderScheduler(private val context: Context) : ReminderScheduler {

    private val notifications = NotificationManagerCompat.from(context)

    override fun schedule(plan: ReminderPlan) {
        // 真实排期在 #5 接入；当前骨架没有排期来源。
    }

    override fun cancelAll() {
        notifications.cancelAll()
    }

    override fun requestPermission(): PermissionState {
        val granted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            notifications.areNotificationsEnabled()
        }
        return if (granted) PermissionState.GRANTED else PermissionState.DENIED
    }
}
