package com.pillbox.core.model.reminder

import java.time.LocalDate
import java.time.LocalTime

/**
 * 提醒设置，单例。
 *
 * [enabled] 为 false 时 [time] 仍保留用户上次设置的值，便于重新开启。
 */
data class ReminderSettings(
    val enabled: Boolean,
    val time: LocalTime?,
)

/**
 * 提醒计划，由药盒计算后交给平台层调度。
 *
 * @param enabled 关闭时 [schedule] 用于取消。
 * @param time 用户设置的时间。
 * @param boardId 所属药板。
 * @param dates 需要提醒的服药日期，已跳过已完成日期。
 */
data class ReminderPlan(
    val enabled: Boolean,
    val time: LocalTime,
    val boardId: String,
    val dates: List<LocalDate>,
)

/**
 * 通知负载。
 *
 * 不含药名、剂量或症状内容；锁屏文案为通用措辞，
 * 详情由用户开启后才带日期与粒序。
 */
data class ReminderNotification(
    val localDate: LocalDate,
    val boardId: String,
)

/**
 * 通知权限状态。
 */
enum class PermissionState {
    /** 已授权。 */
    GRANTED,

    /** 未授权。 */
    DENIED,

    /** 尚未询问。 */
    NOT_REQUESTED,
}

/**
 * 提醒调度端口。
 *
 * 由药盒声明，平台层实现。业务代码不直接调用系统通知 API。
 */
interface ReminderScheduler {
    /** 排期或取消。 */
    fun schedule(plan: ReminderPlan)

    /** 取消全部已排期通知。 */
    fun cancelAll()

    /** 请求通知权限。 */
    fun requestPermission(): PermissionState
}
