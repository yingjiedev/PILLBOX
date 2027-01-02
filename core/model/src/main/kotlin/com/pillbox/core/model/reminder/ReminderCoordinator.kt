package com.pillbox.core.model.reminder

import com.pillbox.core.model.clock.Clock
import com.pillbox.core.model.contract.PillboxModule
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.store.StorageState
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 提醒协调器。
 *
 * 负责把「用户设置 + 当前药板计划」换算成平台层的排期，
 * 并在设置变化、换板、记录变更、时区变化与设备重启后重排，避免重复通知。
 *
 * 业务规则都在这里，平台层只负责「按给定时间触发」与「取消」；
 * 因此可以用固定时钟和假调度器完整验证（跨模块约定 §3.3）。
 */
class ReminderCoordinator(
    private val clock: Clock,
    private val scheduler: ReminderScheduler,
    private val pillbox: PillboxModule,
    /**
     * 一次排期覆盖的天数。
     *
     * 平台对待处理闹钟有数量上限，不能一次排完整块药板；
     * 窗口之外的日期由打开应用与后台兜底重排补上。
     */
    private val windowDays: Int = DEFAULT_WINDOW_DAYS,
    private val onScheduleFailure: () -> Unit = {},
) : ReminderControl {

    private val scheduleResult = MutableStateFlow(ReminderScheduleStatus.IDLE)
    override val scheduleStatus = scheduleResult.asStateFlow()
    private val acceptedPlan = MutableStateFlow<ReminderPlan?>(null)
    override val scheduledPlan = acceptedPlan.asStateFlow()
    private val clearLock = Mutex()
    private var clearing = false

    override fun settings(): ReminderSettings = pillbox.reminderSettings()

    override fun update(enabled: Boolean, time: LocalTime?): WriteResult<ReminderSettings> =
        pillbox.updateReminder(enabled, time)

    override fun permissionState(): PermissionState = scheduler.permissionState()

    override fun requestPermission(callback: (PermissionState) -> Unit) =
        scheduler.requestPermission(callback)

    override fun notificationChannel(): ReminderChannel? = scheduler.notificationChannel()

    @Synchronized
    override fun sendTest(): Boolean {
        if (clearing || !settings().enabled || permissionState() != PermissionState.GRANTED) return false
        return notificationChannel() != null && scheduler.sendTest()
    }

    override fun openNotificationChannelSettings() = scheduler.openNotificationChannelSettings()

    override fun exactAlarmAllowed(): Boolean = scheduler.exactAlarmAllowed()

    override fun exactAlarmPermissionGranted(): Boolean = scheduler.exactAlarmPermissionGranted()

    override fun requestExactAlarmPermission() = scheduler.requestExactAlarmPermission()

    /**
     * 重排提醒。
     *
     * 幂等：重复调用只会得到同一份排期，平台层据此替换旧闹钟而不新增。
     * 未启用提醒、没有时间或没有药板时取消全部排期。
     */
    @Synchronized
    override fun refresh() {
        if (clearing || pillbox.storageState.value != StorageState.SAVED) return
        val today = clock.today()
        val through = today.plusDays((windowDays - 1).toLong())
        val plan = pillbox.reminderPlan(today, through)
        if (pillbox.storageState.value != StorageState.SAVED) return
        scheduleResult.value = try {
            if (plan == null || !plan.enabled) {
                scheduler.cancelAll()
                acceptedPlan.value = null
                ReminderScheduleStatus.IDLE
            } else {
                val accepted = scheduler.schedule(plan)
                acceptedPlan.value = accepted
                if (accepted.dates.isEmpty()) ReminderScheduleStatus.IDLE
                else if (scheduler.exactAlarmAllowed()) ReminderScheduleStatus.SCHEDULED
                else ReminderScheduleStatus.MAY_BE_DELAYED
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            acceptedPlan.value = null
            onScheduleFailure()
            ReminderScheduleStatus.FAILED
        }
    }

    /** 清除流程先撤销系统排期，直到存储和内存复位后才允许重新读取计划。 */
    suspend fun whileClearingData(clear: suspend () -> Unit) = clearLock.withLock {
        synchronized(this) { clearing = true }
        try {
            clear()
        } finally {
            synchronized(this) { clearing = false }
            // 数据库事务回滚时旧计划仍有效，也要恢复刚刚撤销的排期。
            refresh()
        }
    }

    companion object {
        /** 默认排期窗口：今天起 7 天。 */
        const val DEFAULT_WINDOW_DAYS: Int = 7
    }
}
