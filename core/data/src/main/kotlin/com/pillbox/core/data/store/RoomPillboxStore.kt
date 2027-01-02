package com.pillbox.core.data.store

import com.pillbox.core.model.medbox.MedicationLog
import com.pillbox.core.model.medbox.NotTakenMark
import com.pillbox.core.model.medbox.PillBoard
import com.pillbox.core.model.medbox.PillboxRecords
import com.pillbox.core.model.medbox.PillboxStore
import com.pillbox.core.model.store.MedicationLogStore
import com.pillbox.core.model.store.PillBoardStore
import com.pillbox.core.model.store.ReminderSettingsStore
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope

/**
 * 以 [PillboxStore] 快照接口封装的 Room 实现。
 *
 * 业务模块保持同步读写：内存快照立即发布，落库在单线程队列里按提交顺序串行执行。
 * 换板、撤销与清除数据不会互相越序；任一时刻只有一个写任务在跑。
 */
class RoomPillboxStore(
    private val boards: PillBoardStore,
    private val logs: MedicationLogStore,
    private val reminderSettings: ReminderSettingsStore,
    clearAll: suspend () -> Unit,
    scope: CoroutineScope? = null,
    onWriteError: (Throwable) -> Unit = {},
    onSaved: () -> Unit = {},
    transaction: suspend (suspend () -> Unit) -> Unit = { it() },
) : PillboxStore {
    private val queue = SnapshotQueue(
        empty = PillboxRecords(),
        scope = scope,
        load = ::load,
        persist = { records -> transaction { persist(records) } },
        clearDisk = clearAll,
        onWriteError = onWriteError,
        onSaved = onSaved,
    )
    override val records get() = queue.records
    override val storageState get() = queue.storageState
    override suspend fun awaitLoaded() = queue.awaitLoaded()
    suspend fun awaitPendingWrites() = queue.awaitPendingWrites()
    suspend fun <R> duringRestore(block: suspend () -> R): R = queue.duringRestore(block)
    override fun save(records: PillboxRecords): Boolean {
        val previous = queue.records.value
        val removed = records.removedFrom(previous.boards)
        if (removed.isNotEmpty()) {
            // 取消预建不会顺带撤销任何一次打卡；拒绝发布缺失历史的快照。
            if (records.logs != previous.logs || records.notTaken != previous.notTaken ||
                !records.canCancel(removed, previous.boards, previous.currentBoardId, previous.logs, previous.notTaken)
            ) return false
        }
        return records.validMedicationRecords() && queue.save(records)
    }
    override fun clear() = queue.clear()
    override fun retry() = queue.retry()

    private suspend fun load(): PillboxRecords {
        val boardList = boards.boards()
        val current = boards.currentBoard()
        // 加载范围与持久化比较范围相同。若按缩短后的截止日加载，下一次差集写入可能误删冲突记录。
        val logList = if (boardList.isEmpty()) emptyList() else logs.logsIn(MIN_DATE, MAX_DATE)
        val loaded = PillboxRecords(
            boards = boardList.sortedBy { it.startDate },
            currentBoardId = current?.id,
            logs = logList,
            notTaken = logs.notTakenMarks(),
            reminderSettings = reminderSettings.settings(),
        )
        check(loaded.validMedicationRecords())
        return loaded
    }

    /** 互斥状态或已超出截止日的记录必须先解决冲突，不能静默丢弃其中一个。 */
    private fun PillboxRecords.validMedicationRecords(): Boolean {
        val byId = boards.associateBy { it.id }
        if (notTaken.any { byId[it.boardId]?.indexOf(it.date) == null }) return false
        return logs.none { log ->
            val board = byId[log.boardId]
            (board?.lastPlannedDate != null && board.indexOf(log.date) == null) ||
                (notTaken.isNotEmpty() && NotTakenMark(log.boardId, log.date) in notTaken)
        }
    }

    private fun PillboxRecords.removedFrom(previous: Collection<PillBoard>): List<PillBoard> {
        val kept = boards.mapTo(mutableSetOf()) { it.id }
        return previous.filterNot { it.id in kept }
    }

    private fun PillboxRecords.canCancel(
        removed: List<PillBoard>,
        previous: Collection<PillBoard>,
        pointer: String?,
        previousLogs: Collection<MedicationLog>,
        previousMarks: Set<NotTakenMark>,
    ): Boolean {
        val target = removed.singleOrNull() ?: return false
        val current = previous.singleOrNull { it.id == pointer } ?: return false
        return currentBoardId == pointer && target.startDate > current.endDate &&
            previous.singleOrNull { it.startDate > current.startDate } == target &&
            previousLogs.none { it.boardId == target.id } && logs.none { it.boardId == target.id } &&
            previousMarks.none { it.boardId == target.id } && notTaken.none { it.boardId == target.id }
    }

    private suspend fun persist(records: PillboxRecords) {
        val oldBoards = boards.boards().associateBy { it.id }
        val oldLogs = logs.logsIn(MIN_DATE, MAX_DATE).associateBy { it.boardId to it.date }
        val oldMarks = logs.notTakenMarks()
        val removed = records.removedFrom(oldBoards.values)
        if (removed.isNotEmpty()) {
            // 队列会合并中间快照。以事务中的旧指针复核，在改写药板、指针和日志之前删除。
            val pointer = checkNotNull(boards.currentBoard()).id
            check(records.canCancel(removed, oldBoards.values, pointer, oldLogs.values, oldMarks))
            check(boards.deletePlannedBoard(pointer, removed.single().id))
        }
        // 日期有唯一索引。向后更正时先移动后继板，向前更正时先移动当前板。
        val changed = records.boards.filter { oldBoards[it.id] != it }
        val oldStarts = oldBoards.values.associateBy { it.startDate }
        changed.sortedBy { board ->
            val occupied = oldStarts[board.startDate]
            occupied != null && occupied.id != board.id
        }.forEach { boards.upsertBoard(it) }
        records.currentBoardId?.let {
            if (boards.currentBoard()?.id != it) boards.setCurrentBoard(it)
        }
        // 按计划日匹配真实库中的自然键。撤销后立即重打卡时，Room 可能保留旧 id。
        val target = records.logs.mapTo(mutableSetOf()) { it.boardId to it.date }
        (oldMarks - records.notTaken).forEach { logs.deleteNotTaken(it) }
        (oldLogs.keys - target).forEach { logs.deleteLog(oldLogs.getValue(it).id) }
        (records.notTaken - oldMarks).forEach { logs.upsertNotTaken(it) }
        records.logs.forEach {
            if (oldLogs[it.boardId to it.date] != it) logs.upsertLog(it)
        }
        if (reminderSettings.settings() != records.reminderSettings) {
            reminderSettings.upsertSettings(records.reminderSettings)
        }
    }

    private companion object {
        val MIN_DATE: LocalDate = LocalDate.of(1, 1, 1)
        val MAX_DATE: LocalDate = LocalDate.of(9999, 12, 31)
    }
}
