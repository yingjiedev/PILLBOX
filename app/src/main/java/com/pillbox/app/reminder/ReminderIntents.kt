package com.pillbox.app.reminder

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.pillbox.app.MainActivity
import java.time.LocalDate

/**
 * 提醒相关的 Intent 约定。
 *
 * 闹钟用 [ACTION_ALARM] + 日期 URI 定位，PendingIntent 的相等性只看
 * action / data / 组件，不看 extras，因此换板或改时间后
 * 用同一个日期的 PendingIntent 就能替换掉旧闹钟。
 */
object ReminderIntents {

    /** 闹钟广播 action。 */
    const val ACTION_ALARM = "com.pillbox.app.action.REMINDER_ALARM"

    /** 闹钟携带的服药日期，ISO 格式。 */
    const val EXTRA_DATE = "com.pillbox.app.extra.REMINDER_DATE"

    /** 闹钟携带的药板标识。 */
    const val EXTRA_BOARD_ID = "com.pillbox.app.extra.REMINDER_BOARD_ID"

    /** 闹钟排定的触发时点，用于识别改时间前已进入投递队列的广播。 */
    const val EXTRA_TRIGGER_AT = "com.pillbox.app.extra.REMINDER_TRIGGER_AT"

    /** 通知点击后打开药盒页面时携带的日期。 */
    const val EXTRA_OPEN_DATE = "com.pillbox.app.extra.OPEN_DATE"

    /** 闹钟的日期 URI。 */
    fun alarmUri(epochDay: Long): Uri = Uri.parse("pillbox://reminder/$epochDay")

    /** 打开指定服药日期的 Intent。 */
    fun openDateIntent(context: Context, date: LocalDate): Intent =
        Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            putExtra(EXTRA_OPEN_DATE, date.toString())
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

    /** 从 Intent 中取出要打开的服药日期；没有或格式不对时为 null。 */
    fun extractOpenDate(intent: Intent?): LocalDate? {
        val raw = intent?.getStringExtra(EXTRA_OPEN_DATE) ?: return null
        return runCatching { LocalDate.parse(raw) }.getOrNull()
    }
}
