package com.pillbox.core.model.reminder

import com.pillbox.core.model.clock.Clock
import com.pillbox.core.model.contract.PillboxModule
import com.pillbox.core.model.medbox.PillRecordState
import com.pillbox.core.model.medbox.PillTodaySummary
import com.pillbox.core.model.store.StorageState
import java.time.Instant
import java.time.LocalTime

/**
 * 每个原计划日只保存一项。正式通知每次投递时使用新的 [token]，试发通知不创建此状态。
 * 未点击时 [expiresAt] 是按钮截止时点。受理后 [triggerAt] 和 [expiresAt] 都是固定时点，
 * 即使跨午夜或切换时区也不改变 [notification] 的归属日。
 */
data class SnoozeState(
    val notification: ReminderNotification,
    val dailyTime: LocalTime,
    val token: String,
    val expiresAt: Instant,
    val triggerAt: Instant? = null,
)

enum class SnoozeStatus {
    AVAILABLE, // 可接受按钮操作
    PENDING, // 按原时点重建闹钟
    DUE, // 已到点，立即补发
    CANCEL, // 取消闹钟并移除状态
    RETRY, // 药盒数据暂不可靠，保留状态等待恢复
}

/** 平台按原计划日串行读取、转换和替换状态，投递成功后移除该项或换发新按钮。 */
class SnoozeRules(private val clock: Clock, private val pillbox: PillboxModule) {

    /**
     * [canNotify] 代表应用通知和渠道均可用。精确闹钟授权只影响平台调度方式。
     * 返回 null 时忽略本次操作，不覆盖已受理的延后，也不撤销更新的通知。
     */
    fun request(state: SnoozeState?, token: String, minutes: Int, canNotify: Boolean): SnoozeState? {
        if (state == null || token != state.token || state.triggerAt != null) return null
        if (minutes != 10 && minutes != 30 && minutes != 60) return null
        val now = clock.now()
        if (status(state, canNotify, now) != SnoozeStatus.AVAILABLE) return null
        val trigger = now.plusSeconds(minutes * 60L)
        // 延后可跨午夜。重启后只补发到目标日结束，避免多天前的提醒重新出现。
        val zone = clock.zone()
        val end = trigger.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone)
        return state.copy(triggerAt = trigger, expiresAt = end.toInstant())
    }

    fun status(state: SnoozeState, canNotify: Boolean): SnoozeStatus = status(state, canNotify, clock.now())

    private fun status(state: SnoozeState, canNotify: Boolean, now: Instant): SnoozeStatus {
        if (!canNotify || state.token.isBlank() || now >= state.expiresAt) return SnoozeStatus.CANCEL
        if (pillbox.storageState.value != StorageState.SAVED) return SnoozeStatus.RETRY
        // 每日排期窗口从今天起算。跨夜延后仍需直接核对原计划日的药板、设置和记录。
        val source = state.notification
        val pill = (pillbox.summaryOn(source.localDate) as? PillTodaySummary.Configured)?.state
        if (pillbox.storageState.value != StorageState.SAVED) return SnoozeStatus.RETRY
        return when {
            pill == null || pill.boardId != source.boardId || pill.reminderTime != state.dailyTime ||
                pill.record != PillRecordState.NotRecorded -> SnoozeStatus.CANCEL
            state.triggerAt == null -> SnoozeStatus.AVAILABLE
            now < state.triggerAt -> SnoozeStatus.PENDING
            else -> SnoozeStatus.DUE
        }
    }
}
