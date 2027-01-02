package com.pillbox.core.model.reminder

import com.pillbox.core.model.contract.WriteResult
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.StateFlow

/**
 * 提醒设置，单例。
 *
 * [enabled] 为 false 时 [time] 仍保留用户上次设置的值，便于重新开启。
 */
data class ReminderSettings(
    val enabled: Boolean,
    val time: LocalTime?,
)

private val reminderClock = DateTimeFormatter.ofPattern("HH:mm")

/** 今日和药盒共用的设置摘要。通知权限或排期异常由界面另行提示。 */
fun dailyReminderLabel(savedTime: LocalTime?, enabled: Boolean): String {
    if (savedTime == null) return "设置每日提醒"
    val status = if (enabled) "已开启" else "已关闭"
    return "${savedTime.format(reminderClock)} · $status"
}

/**
 * 提醒计划，由药盒计算后交给平台层调度。
 *
 * @param enabled 关闭时 [schedule] 用于取消。
 * @param time 用户设置的时间。
 * @param boardIdsByDate 按计划日升序保存各日所属药板，跳过已完成日期。包含今天：
 *   今天的触发时刻可能已过，平台层跳过排闹钟，但仍把它算在计划内，
 *   这样已经发出的当天通知不会被当成「计划被移除」而撤销。
 */
data class ReminderPlan(
    val enabled: Boolean,
    val time: LocalTime,
    val boardIdsByDate: Map<LocalDate, String>,
) {
    val dates: List<LocalDate> get() = boardIdsByDate.keys.toList()

    fun nextDate(now: ZonedDateTime): LocalDate? =
        boardIdsByDate.keys.firstOrNull { it.atTime(time).atZone(now.zone).isAfter(now) }
}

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

/** 最新一次系统排期的结果，与设置是否已落库独立。 */
enum class ReminderScheduleStatus {
    IDLE,
    SCHEDULED,
    MAY_BE_DELAYED,
    FAILED,
}

/** 系统渠道配置。实际响铃和振动还受设备设置影响。 */
data class ReminderChannel(val sound: Boolean, val vibration: Boolean)

interface ReminderChannelControl {
    /** 渠道不存在或被关闭时返回 null，独立于应用通知权限。 */
    fun notificationChannel(): ReminderChannel? = ReminderChannel(sound = true, vibration = true)

    fun openNotificationChannelSettings() = Unit

    /** 只试发一条通用通知，不更改排期或记录。 */
    fun sendTest(): Boolean = false
}

/**
 * 提醒调度端口。
 *
 * 由药盒声明，平台层实现。业务代码不直接调用系统通知 API。
 */
interface ReminderScheduler : ReminderChannelControl {

    /** 返回平台接受的排期，排除已投递的日期。 */
    fun schedule(plan: ReminderPlan): ReminderPlan

    /** 取消全部已排期通知。 */
    fun cancelAll()

    /**
     * 当前通知权限状态。
     *
     * 只读查询，不弹系统对话框。
     */
    fun permissionState(): PermissionState

    /**
     * 请求通知权限。
     *
     * 系统对话框由平台层发起，结果通过回调返回；
     * 无法弹窗时回调当前状态，调用方按未授权处理。
     */
    fun requestPermission(callback: (PermissionState) -> Unit)

    /**
     * 当前排期是否可以使用精确闹钟。
     *
     * 平台不支持或用户未授权精确闹钟时为 false，提醒可能被系统延迟。
     */
    fun exactAlarmAllowed(): Boolean = true

    /** 系统精确闹钟授权，不受上一次降级排期结果影响。 */
    fun exactAlarmPermissionGranted(): Boolean = exactAlarmAllowed()

    /** 打开系统设置让用户允许精确闹钟；平台不支持时为空操作。 */
    fun requestExactAlarmPermission() = Unit
}

/**
 * 提醒的界面入口。
 *
 * 设置归药盒模块所有，这里只做转发；权限与精确闹钟属于平台能力，
 * 由实现方给出结论，界面据此提示用户。
 */
interface ReminderControl : ReminderChannelControl {

    val scheduleStatus: StateFlow<ReminderScheduleStatus>
    val scheduledPlan: StateFlow<ReminderPlan?>

    /** 当前提醒设置。 */
    fun settings(): ReminderSettings

    /**
     * 启停提醒并修改提醒时间。
     *
     * [time] 为 null 表示不改动时间；关闭提醒时保留上次设置的时间。
     * 开启提醒但没有时间时返回 [WriteResult.Reason.INVALID_REMINDER_TIME]。
     */
    fun update(enabled: Boolean, time: LocalTime?): WriteResult<ReminderSettings>

    /** 当前通知权限状态。 */
    fun permissionState(): PermissionState

    /** 请求通知权限；结果通过回调返回。 */
    fun requestPermission(callback: (PermissionState) -> Unit)

    /**
     * 当前排期是否可以使用精确闹钟。
     *
     * 平台不支持或用户未授权精确闹钟时为 false，提醒可能被系统延迟。
     */
    fun exactAlarmAllowed(): Boolean = true

    /** 系统精确闹钟授权，不受上一次降级排期结果影响。 */
    fun exactAlarmPermissionGranted(): Boolean = exactAlarmAllowed()

    /** 打开系统设置让用户允许精确闹钟；平台不支持时为空操作。 */
    fun requestExactAlarmPermission() = Unit

    /** 重新计算并排期提醒；幂等。 */
    fun refresh()
}
