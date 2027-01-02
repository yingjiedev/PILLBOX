package com.pillbox.core.model.reminder

import com.pillbox.core.model.medbox.PillBoard
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/** 备药提示独立设置，不借用或更改每日服药时间。提前一天表示结束日前一天。 */
data class RefillSettings(val enabled: Boolean, val daysBefore: Int, val time: LocalTime) {
    init {
        require(daysBefore in validDays)
    }

    companion object {
        val quickDays = listOf(1, 3, 7)
        val validDays = 1 until PillBoard.DEFAULT_PILL_COUNT
    }
}

enum class RefillDecision { PREPARED, IGNORED }

/** 同时保存本地计划和实际触发时点。更正板期、调整时间或跨时区后可识别过期排期。 */
data class RefillSchedule(
    val startDate: LocalDate,
    val endDate: LocalDate,
    val date: LocalDate,
    val time: LocalTime,
    val triggerAt: Instant,
)

/** 按本板保留处理结果。平台持久化本状态，广播以 boardId 和 revision 标识一次排期。 */
data class RefillState(
    val boardId: String? = null,
    val revision: Long = 0,
    val scheduled: RefillSchedule? = null,
    val decision: RefillDecision? = null,
    val delivered: Boolean = false,
)

data class RefillPlan(
    val endDate: LocalDate?,
    val remainingDays: Int,
    val reminderDate: LocalDate?,
    val state: RefillState,
    val due: Boolean,
) {
    /** 接收时先用最新数据重算。仅在通知实际发出后保存返回的状态，失败可重试。 */
    fun afterDelivery(boardId: String, revision: Long): RefillState? {
        if (!due || state.scheduled == null || state.boardId != boardId || state.revision != revision) return null
        return state.copy(scheduled = null, delivered = true)
    }

    /** 标记只影响本板的备药提示。按钮不能作用于已经换板或改期的计划。 */
    fun decide(boardId: String, revision: Long, decision: RefillDecision): RefillState? {
        if (state.boardId != boardId || state.revision != revision || remainingDays == 0) return null
        if (state.decision == decision) return state
        return state.copy(revision = revision + 1, scheduled = null, decision = decision)
    }
}

object RefillReminder {
    /**
     * 仅根据计划日计算剩余天数，含今天，不从打卡数推算库存。
     * 传入负责当前计划的药板；清除后传 null。重排时按新版状态替换或撤销原闹钟。
     */
    fun plan(
        board: PillBoard?,
        settings: RefillSettings,
        state: RefillState,
        now: ZonedDateTime,
        nextBoardConfirmed: Boolean,
        planEnded: Boolean,
        canNotify: Boolean,
    ): RefillPlan {
        val today = now.toLocalDate()
        val remaining = if (board == null || today > board.endDate) 0 else {
            ChronoUnit.DAYS.between(maxOf(today, board.startDate), board.endDate).toInt() + 1
        }
        val previous = if (board != null && state.boardId == board.id) state else {
            RefillState(boardId = board?.id, revision = state.revision)
        }
        val date = board?.let {
            // 缩短的计划可能没有足够的提前天数，不能把提示排到本板开始之前。
            val span = ChronoUnit.DAYS.between(it.startDate, it.endDate)
            if (span >= settings.daysBefore) it.endDate.minusDays(settings.daysBefore.toLong()) else null
        }
        val eligible = settings.enabled && canNotify && !nextBoardConfirmed && !planEnded &&
            previous.decision == null && !previous.delivered
        val scheduled = if (eligible && board != null && date != null && today <= date) {
            val trigger = date.atTime(settings.time).atZone(now.zone).toInstant()
            val target = RefillSchedule(board.startDate, board.endDate, date, settings.time, trigger)
            // 允许当日延迟到达，首次开启或改期不补发已错过的提醒。
            target.takeIf { trigger >= now.toInstant() || it == previous.scheduled }
        } else {
            null
        }
        val updated = if (previous.boardId != state.boardId || scheduled != state.scheduled) {
            previous.copy(revision = state.revision + 1, scheduled = scheduled)
        } else {
            previous
        }
        return RefillPlan(
            endDate = board?.endDate,
            remainingDays = remaining,
            reminderDate = date,
            state = updated,
            due = scheduled != null && now.toInstant() >= scheduled.triggerAt,
        )
    }
}
