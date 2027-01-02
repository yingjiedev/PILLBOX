package com.pillbox.core.model.medbox

import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.contract.WriteResult.Reason
import com.pillbox.core.model.reminder.ReminderPlan
import java.time.LocalDate
import java.time.ZonedDateTime

/** 截止日当天仍有计划。按药板保存此值，不改变包装容量或既有记录。 */
data class PlanEnd(val boardId: String, val lastDate: LocalDate) {
    fun plannedDates(board: PillBoard): ClosedRange<LocalDate> {
        require(board.id == boardId && board.indexOf(lastDate) != null)
        return board.startDate..lastDate
    }

    /** 重排或收到过期通知时，保留任何其他药板的排期。 */
    fun applyTo(plan: ReminderPlan): ReminderPlan {
        val kept = plan.boardIdsByDate.filterNot { (date, id) -> id == boardId && date > lastDate }
        return plan.copy(boardIdsByDate = kept)
    }
}

data class EndPlanPreview(
    val board: PillBoard,
    val end: PlanEnd,
    val today: LocalDate,
    val cancelledPlanDates: List<LocalDate>,
    val cancelledReminderDates: List<LocalDate>,
    val conflictingLogs: List<PillDayRecord>,
) {
    val canConfirm: Boolean get() = conflictingLogs.isEmpty()
}

/**
 * [scheduled] 传入系统已接受的提醒窗口。未来计划日可能多于当前实际需要撤销的提醒。
 * 历史冲突只按计划日判定，补记的实际时点可以晚于截止日。
 */
fun PillboxRecords.previewEndPlan(
    boardId: String,
    lastDate: LocalDate,
    now: ZonedDateTime,
    scheduled: ReminderPlan?,
): WriteResult<EndPlanPreview> {
    val board = boards.singleOrNull { it.id == boardId && it.id == currentBoardId }
        ?: return WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
    if (board.lastPlannedDate != null && board.lastPlannedDate != lastDate) {
        return WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
    }
    val lastIndex = board.indexOf(lastDate) ?: return WriteResult.Error(Reason.INVALID_RANGE)
    val end = PlanEnd(boardId, lastDate)
    val removed = (lastIndex + 1..board.plannedCount).map { checkNotNull(board.dateOf(it)) }
    val alarms = if (scheduled != null && scheduled.enabled) {
        removed.filter { date ->
            scheduled.boardIdsByDate[date] == boardId && date.atTime(scheduled.time).atZone(now.zone).isAfter(now)
        }
    } else {
        emptyList()
    }
    val conflicts = dayRecords.filter { it.boardId == boardId && it.date > lastDate }.sortedBy { it.date }.toList()
    return WriteResult.Ok(EndPlanPreview(board, end, now.toLocalDate(), removed, alarms, conflicts))
}

/** 预览过期时要求重新确认。重复提交相同截止日不重新结束或恢复计划。 */
fun PillboxRecords.confirmEndPlan(
    preview: EndPlanPreview,
    now: ZonedDateTime,
    scheduled: ReminderPlan?,
): WriteResult<PlanEnd> {
    val board = boards.singleOrNull { it.id == preview.board.id && it.id == currentBoardId }
        ?: return WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
    if (board.id != preview.end.boardId || !preview.canConfirm) {
        return WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
    }
    if (board.lastPlannedDate == preview.end.lastDate) return WriteResult.Ok(preview.end)
    if (previewEndPlan(board.id, preview.end.lastDate, now, scheduled) != WriteResult.Ok(preview)) {
        return WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
    }
    return WriteResult.Ok(preview.end)
}

/** 已结束计划的板仅占用到截止日，其他板的日期范围仍须完整避开。 */
fun PillboxRecords.canStartBoardAfter(end: PlanEnd, start: LocalDate): Boolean {
    val board = boards.singleOrNull { it.id == end.boardId && it.id == currentBoardId } ?: return false
    if (board.lastPlannedDate != end.lastDate || start <= end.lastDate) return false
    if (dayRecords.any { it.boardId == board.id && it.date > end.lastDate }) return false
    val span = (PillBoard.DEFAULT_PILL_COUNT - 1).toLong()
    if (start > LocalDate.MAX.minusDays(span)) return false
    val last = start.plusDays(span)
    return boards.none { it.id != board.id && it.startDate <= last && it.endDate >= start }
}
