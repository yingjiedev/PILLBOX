package com.pillbox.app.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import java.time.ZonedDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal const val ACTION_OPEN_TODAY = "com.pillbox.app.widget.OPEN_TODAY"
internal const val ACTION_TOGGLE_PRIVACY = "com.pillbox.app.widget.TOGGLE_PRIVACY"
private const val ACTION_MIDNIGHT = "com.pillbox.app.widget.MIDNIGHT"

/** 仅接收系统广播与指向本组件的显式 PendingIntent。Manifest 中不对外导出。 */
class TodayWidgetProvider : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_TOGGLE_PRIVACY -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                if (id > 0) dispatch { TodayWidget.toggle(context, id) }
            }
            ACTION_MIDNIGHT, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_DATE_CHANGED,
            "android.intent.action.QUICKBOOT_POWERON" -> dispatch { TodayWidget.refreshNow(context) }
            else -> super.onReceive(context, intent)
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        dispatch { TodayWidget.refreshNow(context) }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        dispatch { TodayWidget.refreshNow(context) }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        dispatch { TodayWidget.remove(context, appWidgetIds) }
    }

    override fun onDisabled(context: Context) {
        dispatch { TodayWidget.refreshNow(context) }
    }

    override fun onRestored(context: Context, oldWidgetIds: IntArray, newWidgetIds: IntArray) {
        // AppWidgetProvider 会接着调用 onUpdate，先迁移偏好，避免恢复时短暂显示被隐藏的状态。
        TodayWidget.restore(context, oldWidgetIds, newWidgetIds)
    }

    private fun dispatch(action: suspend () -> Unit) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                withTimeoutOrNull(8_000) { action() }
            } finally {
                pending?.finish()
            }
        }
    }
}

/** 与服药提醒使用不同的显式广播。按下一个本地日的起点计算，避免夏令时跨日偏移。 */
internal fun scheduleWidgetMidnight(context: Context, enabled: Boolean) {
    val alarms = context.getSystemService(AlarmManager::class.java) ?: return
    val intent = Intent(context, TodayWidgetProvider::class.java).setAction(ACTION_MIDNIGHT)
    val flags = PendingIntent.FLAG_IMMUTABLE or
        (if (enabled) PendingIntent.FLAG_UPDATE_CURRENT else PendingIntent.FLAG_NO_CREATE)
    val pending = PendingIntent.getBroadcast(context, 0, intent, flags) ?: return
    if (enabled) {
        val now = ZonedDateTime.now()
        val next = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
        // 桌面展示无需唤醒设备或申请精确闹钟权限。同一 PendingIntent 替换旧时区的排期。
        alarms.setAndAllowWhileIdle(AlarmManager.RTC, next.toInstant().toEpochMilli(), pending)
    } else {
        alarms.cancel(pending)
        pending.cancel()
    }
}
