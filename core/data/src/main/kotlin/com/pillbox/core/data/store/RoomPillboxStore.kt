package com.pillbox.core.data.store

import com.pillbox.core.model.medbox.PillboxRecords
import com.pillbox.core.model.medbox.PillboxStore
import com.pillbox.core.model.store.MedicationLogStore
import com.pillbox.core.model.store.PillBoardStore
import com.pillbox.core.model.store.ReminderSettingsStore
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
    /** 清除数据时由存储层执行；与写队列共用同一串行线程。 */
    private val clearAll: suspend () -> Unit,
    scope: CoroutineScope? = null,
) : PillboxStore {

    private val worker = scope ?: CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val state = MutableStateFlow(PillboxRecords())
    override val records: StateFlow<PillboxRecords> = state.asStateFlow()

    private val mutated = AtomicBoolean(false)
    private val generation = AtomicLong(0)
    private val loaded = CompletableDeferred<Unit>()
    private val writeMutex = Mutex()

    /** 仅供写队列串行访问。 */
    private var persistedLogIds: Set<String> = emptySet()

    init {
        worker.launch {
            try {
                writeMutex.withLock {
                    val snapshot = load()
                    // 加载完成前用户已写入时，以内存为准，避免覆盖刚提交的修改。
                    if (!mutated.get()) {
                        state.value = snapshot
                        persistedLogIds = snapshot.logs.mapTo(mutableSetOf()) { it.id }
                    }
                }
            } finally {
                loaded.complete(Unit)
            }
        }
    }

    /** 等待首次加载完成；测试与需要确定快照的调用方使用。 */
    override suspend fun awaitLoaded() = loaded.await()

    /** 等待已排队的写入完成；测试与需要确定落库结果的调用方使用。 */
    suspend fun awaitPendingWrites() {
        worker.launch { writeMutex.withLock { } }.join()
    }

    override fun save(records: PillboxRecords): Boolean {
        mutated.set(true)
        val token = generation.get()
        state.value = records
        worker.launch {
            writeMutex.withLock {
                // 清除数据后，排队中的旧提交直接丢弃，避免把已删记录写回。
                if (generation.get() != token) return@withLock
                persist(records)
            }
        }
        return true
    }

    override fun clear() {
        mutated.set(true)
        generation.incrementAndGet()
        state.value = PillboxRecords()
        worker.launch {
            writeMutex.withLock {
                clearAll()
                persistedLogIds = emptySet()
            }
        }
    }

    private suspend fun load(): PillboxRecords {
        val boardList = boards.boards()
        val current = boards.currentBoard()
        val from = boardList.minOfOrNull { it.startDate } ?: MIN_DATE
        val to = boardList.maxOfOrNull { it.endDate } ?: MAX_DATE
        val logList = if (boardList.isEmpty()) emptyList() else logs.logsIn(from, to)
        return PillboxRecords(
            boards = boardList.sortedBy { it.startDate },
            currentBoardId = current?.id,
            logs = logList,
            reminderSettings = reminderSettings.settings(),
        )
    }

    private suspend fun persist(records: PillboxRecords) {
        records.boards.forEach { boards.upsertBoard(it) }
        records.currentBoardId?.let { boards.setCurrentBoard(it) }
        records.logs.forEach { logs.upsertLog(it) }
        val targetIds = records.logs.mapTo(mutableSetOf()) { it.id }
        (persistedLogIds - targetIds).forEach { logs.deleteLog(it) }
        persistedLogIds = targetIds
        reminderSettings.upsertSettings(records.reminderSettings)
    }

    private companion object {
        val MIN_DATE: LocalDate = LocalDate.of(1, 1, 1)
        val MAX_DATE: LocalDate = LocalDate.of(9999, 12, 31)
    }
}
