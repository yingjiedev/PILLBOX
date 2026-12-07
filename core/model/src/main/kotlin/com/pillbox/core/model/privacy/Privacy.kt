package com.pillbox.core.model.privacy

import com.pillbox.core.model.medbox.PillKind
import java.time.LocalDate

/**
 * 隐私默认设置。
 *
 * @param showReminderDetailsOnLockScreen 是否在锁屏通知里显示日期与粒序。
 *   默认 false：通知只使用通用措辞，不含药名、剂量、日期、粒序或症状。
 */
data class PrivacySettings(
    val showReminderDetailsOnLockScreen: Boolean = false,
)

/**
 * 通知文案。
 */
data class NotificationText(
    val title: String,
    val body: String,
)

/**
 * 锁屏通知文案。
 *
 * 默认设置下只使用 [GENERIC_TITLE] 与 [GENERIC_BODY]，
 * 不含任何健康信息；用户主动开启后才带日期与粒序。
 */
object ReminderNotificationText {

    /** 默认标题，通用措辞。 */
    const val GENERIC_TITLE: String = "你有一条提醒"

    /** 默认正文，通用措辞。 */
    const val GENERIC_BODY: String = "点击打开 PILLBOX 查看今天的安排"

    /** 按隐私设置生成文案。 */
    fun of(
        privacy: PrivacySettings,
        date: LocalDate,
        pillIndex: Int,
        pillKind: PillKind,
    ): NotificationText =
        if (!privacy.showReminderDetailsOnLockScreen) {
            NotificationText(GENERIC_TITLE, GENERIC_BODY)
        } else {
            NotificationText(
                title = "服药提醒",
                body = "${date.monthValue}月${date.dayOfMonth}日 · 第 $pillIndex 粒（${pillKind.label}）",
            )
        }
}
