package com.pillbox.core.model.medbox

import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.contract.WriteResult.Reason
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID

/** 唯一紧邻的后继板表示连续接续已开启。历史板不会因为时区回拨变成可取消的板。 */
data class PlannedBoard(val current: PillBoard, val next: PillBoard)

private val BOARD_DAYS = PillBoard.DEFAULT_PILL_COUNT.toLong()
private val LAST_START = LocalDate.of(9999, 12, 31).minusDays(BOARD_DAYS - 1)
private val LAST_CONTINUOUS_START = LAST_START.minusDays(BOARD_DAYS)

/** 首板预览和保存共用同一段本地日期，整板都需要能写入备份。 */
class InitialBoardPlan internal constructor(val startDate: LocalDate) {
    val endDate: LocalDate = startDate.plusDays(BOARD_DAYS - 1)

    fun canContinue(today: LocalDate): Boolean = endDate >= today && startDate <= LAST_CONTINUOUS_START
}

fun initialBoardPlan(date: LocalDate, index: Int): InitialBoardPlan? {
    if (index !in 1..PillBoard.DEFAULT_PILL_COUNT || date.year !in 1..9999) return null
    val start = date.minusDays(index - 1L)
    if (start.year < 1 || start > LAST_START) return null
    return InitialBoardPlan(start)
}

private fun PillBoard.nextStart(): LocalDate? {
    if (lastPlannedDate != null || pillCount != PillBoard.DEFAULT_PILL_COUNT) return null
    if (startDate.year < 1 || startDate > LAST_CONTINUOUS_START) return null
    return endDate.plusDays(1)
}

private fun PillboxRecords.successor(): PlannedBoard? {
    val current = boards.singleOrNull { it.id == currentBoardId } ?: return null
    val next = boards.singleOrNull { it.startDate > current.startDate } ?: return null
    if (current.nextStart() != next.startDate || next.lastPlannedDate != null ||
        next.pillCount != PillBoard.DEFAULT_PILL_COUNT || boards.count { it.id == next.id } != 1
    ) return null
    return PlannedBoard(current, next)
}

// 同一前板和首日永远得到同一个标识。排期预读、重复启动和逐月推进无需共享临时 ID。
private fun PillBoard.following(start: LocalDate, createdAt: Instant): PillBoard = PillBoard(
    id = UUID.nameUUIDFromBytes("pillbox:continuous:$id:$start".toByteArray(Charsets.UTF_8)).toString(),
    startDate = start,
    createdAt = createdAt.truncatedTo(ChronoUnit.MILLIS),
)

/**
 * 开关绑定用户看到的当前板。跨日后的旧操作不能取消已生效的板或替新板修改开关。
 * 关闭仅移除未生效且无记录的后继，不改变当前板、历史、提醒设置和任何实际服药记录。
 */
fun PillboxRecords.setContinuous(
    currentId: String,
    enabled: Boolean,
    today: LocalDate,
    createdAt: Instant,
): WriteResult<PillboxRecords> {
    val unavailable = WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
    val invalid = WriteResult.Error(Reason.INVALID_BOARD_START)
    if (today.year !in 1..9999) return invalid
    if (currentId != currentBoardId) return unavailable
    val current = boards.singleOrNull { it.id == currentId } ?: return unavailable
    if (boards.any { it.startDate > current.startDate }) {
        val plan = successor() ?: return WriteResult.Error(Reason.OVERLAPPING_BOARD)
        if (plan.next.startDate <= today) return unavailable
        if (enabled) return WriteResult.Ok(this)
        if (dayRecords.any { it.boardId == plan.next.id }) return unavailable
        return WriteResult.Ok(copy(boards = boards - plan.next))
    }
    if (!enabled) return WriteResult.Ok(this)
    if (current.lastPlannedDate != null) return unavailable
    val start = current.nextStart() ?: return invalid
    if (today >= start) return unavailable
    val next = current.following(start, createdAt)
    if (boards.any { it.id == next.id } || dayRecords.any { it.boardId == next.id }) return unavailable
    return WriteResult.Ok(copy(boards = boards + next))
}

/**
 * 以本地日期推进，不用经过的小时数计算换板。一次补齐离线期间经过的整板，始终只保留一块后继。
 * 返回新快照时须将指针与全部药板一起保存。日期无法在数据库支持的年份内完整表示时不做部分写入。
 */
fun PillboxRecords.rollContinuous(today: LocalDate, createdAt: Instant): PillboxRecords {
    if (today.year !in 1..9999) return this
    val next = successor()?.next ?: return this
    if (today < next.startDate) return this
    val steps = ChronoUnit.DAYS.between(next.startDate, today) / BOARD_DAYS + 1
    if (steps * BOARD_DAYS > ChronoUnit.DAYS.between(next.startDate, LAST_START)) return this
    val ids = boards.mapTo(mutableSetOf()) { it.id }
    dayRecords.mapTo(ids) { it.boardId }
    val updated = boards.toMutableList()
    var active = next
    repeat(steps.toInt()) {
        val following = active.following(active.endDate.plusDays(1), createdAt)
        if (!ids.add(following.id)) return this
        updated += following
        if (following.startDate <= today) active = following
    }
    return copy(boards = updated, currentBoardId = active.id)
}

/** 只读投影可在离线重启、指针尚未落盘时直接查询。写入时请用真实时点调用 [rollContinuous]。 */
fun PillboxRecords.plannedBoard(today: LocalDate): PlannedBoard? =
    rollContinuous(today, Instant.EPOCH).successor()?.takeIf { it.next.startDate > today }

/** 当前板与唯一后继的有效排期。回拨时仍只补入上一板末日当天，不重排其他历史。 */
fun PillboxRecords.plannedReminderDates(
    today: LocalDate,
    from: LocalDate,
    through: LocalDate,
): Map<LocalDate, String> {
    val first = maxOf(today, from)
    if (first > through || today.year !in 1..9999) return emptyMap()
    val data = rollContinuous(today, Instant.EPOCH)
    val current = data.boards.singleOrNull { it.id == data.currentBoardId } ?: return emptyMap()
    if (current.startDate.year < 1 || current.startDate > LAST_START) return emptyMap()
    val completed = data.dayRecords.filter { it.date in first..through }.mapTo(mutableSetOf()) { it.boardId to it.date }
    return buildMap {
        if (first == today && today < current.startDate) {
            val previous = data.boards.filter { it.startDate < current.startDate }.maxByOrNull { it.startDate }
            if (previous != null && previous.endDate == today && (previous.id to today) !in completed) {
                put(today, previous.id)
            }
        }
        val next = data.successor()?.next?.takeIf { it.startDate > today }
        for (board in listOfNotNull(current, next)) {
            for (index in 1..board.plannedCount) {
                val date = checkNotNull(board.dateOf(index))
                if (date in first..through && (board.id to date) !in completed) put(date, board.id)
            }
        }
    }
}
