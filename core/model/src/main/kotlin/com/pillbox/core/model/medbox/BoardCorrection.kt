package com.pillbox.core.model.medbox

import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.contract.WriteResult.Reason
import java.time.DateTimeException
import java.time.LocalDate

/** 同一计划日更正前后的粒序。日期落出新板时不允许提交。 */
data class BoardCorrectionRecord(
    val log: PillDayRecord,
    val originalIndex: Int,
    val correctedIndex: Int?,
)

data class BoardCorrection(
    val original: PillBoard,
    val corrected: PillBoard,
    val today: LocalDate,
    val affectedRecords: List<BoardCorrectionRecord>,
    val conflictingBoard: PillBoard?,
) {
    val originalTodayIndex: Int? get() = original.indexOf(today)
    val correctedTodayIndex: Int? get() = corrected.indexOf(today)
    val canConfirm: Boolean
        get() = conflictingBoard == null && affectedRecords.none { it.correctedIndex == null }
}

/** 输入起始日时用默认粒序 1，也可以指定任意计划日及其粒序。 */
fun PillboxRecords.previewBoardCorrection(
    boardId: String,
    date: LocalDate,
    today: LocalDate,
    index: Int = 1,
): WriteResult<BoardCorrection> {
    val board = boards.singleOrNull { it.id == boardId && it.id == currentBoardId }
        ?: return WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
    if (board.lastPlannedDate != null) return WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
    if (index !in 1..board.pillCount) return WriteResult.Error(Reason.INVALID_BOARD_START)
    val start = try {
        date.minusDays((index - 1).toLong())
    } catch (_: DateTimeException) {
        return WriteResult.Error(Reason.INVALID_BOARD_START)
    }
    if (start > LocalDate.MAX.minusDays((board.pillCount - 1).toLong())) {
        return WriteResult.Error(Reason.INVALID_BOARD_START)
    }
    val corrected = board.copy(startDate = start)
    // 也禁止整个越过邻板，否则药板的先后顺序会改变。
    val conflict = boards.firstOrNull { other ->
        when {
            other.id == boardId -> false
            other.startDate < board.startDate -> other.endDate >= corrected.startDate
            else -> other.startDate <= corrected.endDate
        }
    }
    val affected = dayRecords.filter { it.boardId == boardId }.toList().mapNotNull { log ->
        val before = board.indexOf(log.date) ?: return WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
        val after = corrected.indexOf(log.date)
        if (before == after) null else BoardCorrectionRecord(log, before, after)
    }.sortedBy { it.log.date }
    return WriteResult.Ok(BoardCorrection(board, corrected, today, affected, conflict))
}

/** 在药盒写入锁内用最新快照复核预览。只替换药板，记录和实际时点原样保留。 */
fun PillboxRecords.confirmBoardCorrection(
    preview: BoardCorrection,
    today: LocalDate,
): WriteResult<PillboxRecords> {
    val corrected = preview.corrected
    if (currentBoardId == corrected.id && corrected in boards) return WriteResult.Ok(this)
    val latest = previewBoardCorrection(preview.original.id, corrected.startDate, today)
    if (latest != WriteResult.Ok(preview)) return WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
    if (preview.conflictingBoard != null) return WriteResult.Error(Reason.OVERLAPPING_BOARD)
    if (!preview.canConfirm) return WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
    return WriteResult.Ok(copy(boards = boards.map { if (it.id == corrected.id) corrected else it }))
}
