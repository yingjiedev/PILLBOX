package com.pillbox.core.model.medbox

import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.contract.WriteResult.Reason
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** 当前板和唯一一块预建板。空档包含首尾两天，不生成计划或提醒。 */
data class PlannedBoard(val current: PillBoard, val next: PillBoard) {
    val gapDays: Long get() = (ChronoUnit.DAYS.between(current.endDate, next.startDate) - 1).coerceAtLeast(0)
    val gap: ClosedRange<LocalDate>?
        get() = if (gapDays == 0L) null else current.endDate.plusDays(1)..next.startDate.minusDays(1)
}

// 以持久化的当前板为分界，不能单凭「首日晚于今天」将时区回拨后的历史板变成可取消的预建板。
private fun PillboxRecords.successor(): PlannedBoard? {
    val current = boards.singleOrNull { it.id == currentBoardId } ?: return null
    val next = boards.singleOrNull { it.startDate > current.startDate } ?: return null
    if (next.startDate <= current.endDate || next.id == current.id) return null
    return PlannedBoard(current, next)
}

fun PillboxRecords.plannedBoard(today: LocalDate): PlannedBoard? =
    successor()?.takeIf { it.next.startDate > today }

/**
 * [today] 是调用方按当前时区取得的本地日期。离线越过整板也推进指针，不重写记录。
 * 重启、跨日和时区变化时持久化返回的新快照；时钟回拨不回退已经生效的板。
 */
fun PillboxRecords.advancePlannedBoard(today: LocalDate): PillboxRecords {
    val plan = successor() ?: return this
    return if (today < plan.next.startDate) this else copy(currentBoardId = plan.next.id)
}

/**
 * 预览和提交共用规则。提交时传入原预览的 [plan]，编辑时还需传入修改前的 [replacing]；
 * 仅允许调整下一板的首日，保留标识和创建时间，拒绝过期编辑或覆盖别的预建板。
 */
fun PillboxRecords.confirmPlannedBoard(
    plan: PlannedBoard,
    today: LocalDate,
    replacing: PillBoard? = null,
): WriteResult<PillboxRecords> {
    val (current, next) = plan
    val unavailable = WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
    if (current !in boards || next.id == current.id) return unavailable
    if (currentBoardId == next.id && next in boards) return WriteResult.Ok(this)
    if (currentBoardId != current.id) return unavailable
    val later = boards.filter { it.startDate > current.startDate }
    if (later.size > 1) return unavailable
    val existing = later.singleOrNull()
    if (existing == next) return WriteResult.Ok(this)
    if (existing != replacing) return unavailable
    if (next.startDate <= current.endDate) return WriteResult.Error(Reason.OVERLAPPING_BOARD)
    val span = (PillBoard.DEFAULT_PILL_COUNT - 1).toLong()
    if (next.startDate <= today || next.startDate > LocalDate.MAX.minusDays(span)) {
        return WriteResult.Error(Reason.INVALID_BOARD_START)
    }
    if (next.id.isBlank() || next.lastPlannedDate != null ||
        next.pillCount != PillBoard.DEFAULT_PILL_COUNT || next.activeCount != PillBoard.DEFAULT_ACTIVE_COUNT
    ) return unavailable
    if (existing != null) {
        if (existing.startDate <= today || existing.lastPlannedDate != null) return unavailable
        if (existing.copy(startDate = next.startDate) != next) return unavailable
    }
    if (logs.any { it.boardId == next.id }) return unavailable
    if (boards.any { it != existing && it.id == next.id }) return unavailable
    if (boards.any { it != existing && it.startDate <= next.endDate && next.startDate <= it.endDate }) {
        return WriteResult.Error(Reason.OVERLAPPING_BOARD)
    }
    val updated = if (existing == null) boards + next else boards.map { if (it == existing) next else it }
    return WriteResult.Ok(copy(boards = updated))
}

/** 只能取消核对过且仍未生效的板。即使当前指针尚未来得及推进，也不能删除已生效的板。 */
fun PillboxRecords.cancelPlannedBoard(plan: PlannedBoard, today: LocalDate): WriteResult<PillboxRecords> {
    val unavailable = WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
    if (currentBoardId != plan.current.id || plan.current !in boards) return unavailable
    if (boards.none { it.id == plan.next.id }) return WriteResult.Ok(this)
    if (plannedBoard(today) != plan || logs.any { it.boardId == plan.next.id }) return unavailable
    return WriteResult.Ok(copy(boards = boards - plan.next))
}

/**
 * 返回排期窗口内尚未打卡的日期归属。只枚举有效药粒，任意长度的空档均不产生排期。
 * 沿用旧版板末换板规则：当前板尚未开始时，最多补入紧邻上一板的末日当天。
 */
fun PillboxRecords.plannedReminderDates(
    today: LocalDate,
    from: LocalDate,
    through: LocalDate,
): Map<LocalDate, String> {
    val first = maxOf(today, from)
    if (first > through) return emptyMap()
    val data = advancePlannedBoard(today)
    val current = boards.singleOrNull { it.id == data.currentBoardId } ?: return emptyMap()
    val completed = logs.asSequence().filter { it.date in first..through }.mapTo(mutableSetOf()) { it.boardId to it.date }
    return buildMap {
        if (first == today && today < current.startDate) {
            val previous = boards.filter { it.startDate < current.startDate }.maxByOrNull { it.startDate }
            if (previous != null && previous.endDate == today && (previous.id to today) !in completed) {
                put(today, previous.id)
            }
        }
        for (board in listOfNotNull(current, data.plannedBoard(today)?.next)) {
            for (index in 1..board.plannedCount) {
                val date = checkNotNull(board.dateOf(index))
                if (date in first..through && (board.id to date) !in completed) put(date, board.id)
            }
        }
    }
}
