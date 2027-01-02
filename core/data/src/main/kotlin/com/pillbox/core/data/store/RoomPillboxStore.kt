package com.pillbox.core.data.store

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
    override fun save(records: PillboxRecords) = records.respectsPlanEnds() && queue.save(records)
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
            reminderSettings = reminderSettings.settings(),
        )
        check(loaded.respectsPlanEnds())
        return loaded
    }

    /** 截止日后的打卡与结束计划不能同时提交。遇到不一致的旧快照也不允许用缺失记录的结果覆盖磁盘。 */
    private fun PillboxRecords.respectsPlanEnds(): Boolean {
        val ended = boards.filter { it.lastPlannedDate != null }.associateBy { it.id }
        return ended.isEmpty() || logs.none { log ->
            val board = ended[log.boardId]
            board != null && board.indexOf(log.date) == null
        }
    }

    private suspend fun persist(records: PillboxRecords) {
        val oldBoards = boards.boards().associateBy { it.id }
        records.boards.filter { oldBoards[it.id] != it }.forEach { boards.upsertBoard(it) }
        records.currentBoardId?.let {
            if (boards.currentBoard()?.id != it) boards.setCurrentBoard(it)
        }
        // 按计划日匹配真实库中的自然键。撤销后立即重打卡时，Room 可能保留旧 id。
        val target = records.logs.mapTo(mutableSetOf()) { it.boardId to it.date }
        val oldLogs = logs.logsIn(MIN_DATE, MAX_DATE).associateBy { it.boardId to it.date }
        (oldLogs.keys - target).forEach { logs.deleteLog(oldLogs.getValue(it).id) }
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
