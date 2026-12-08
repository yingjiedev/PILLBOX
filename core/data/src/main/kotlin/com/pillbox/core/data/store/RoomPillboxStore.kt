package com.pillbox.core.data.store

import com.pillbox.core.model.medbox.PillboxRecords
import com.pillbox.core.model.medbox.PillboxStore
import com.pillbox.core.model.store.MedicationLogStore
import com.pillbox.core.model.store.PillBoardStore
import com.pillbox.core.model.store.ReminderSettingsStore
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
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
    /** 落库失败时上报（记录日志或提示界面），这里不做重试。 */
    private val onWriteError: (Throwable) -> Unit = {},
) : PillboxStore {

    private val worker = scope ?: CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val state = MutableStateFlow(PillboxRecords())
    override val records: StateFlow<PillboxRecords> = state.asStateFlow()

    private val generation = AtomicLong(0)
    private val loaded = CompletableDeferred<Unit>()
    private val writeMutex = Mutex()

    /** 上一次落库失败，下一次写入时返回 false 让调用方提示重试。 */
    private val writeFailed = AtomicBoolean(false)

    /** 仅供写队列串行访问。 */
    private var persistedLogIds: Set<String> = emptySet()

    init {
        worker.launch {
            try {
                writeMutex.withLock {
                    val snapshot = load()
                    // 删除差集依赖这份基线，缺了就会把已清除的记录留在库里。
                    persistedLogIds = snapshot.logs.mapTo(mutableSetOf()) { it.id }
                    // 清除先于加载：以空快照为准，已载数据不能回填。
                    if (generation.get() == 0L) state.value = snapshot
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
        // 首次加载完成前快照还是空的：这时接受写入会覆盖库里的药板与提醒设置，
        // 且差集删除会对着空基线算，删掉的记录落不了库。交给调用方提示稍后重试。
        if (!loaded.isCompleted) return false
        // 上一次落库失败：本次拒绝，让调用方拿到 WRITE_FAILED，下次写入再试。
        if (writeFailed.getAndSet(false)) return false
        val token = generation.get()
        state.value = records
        worker.launch {
            writeMutex.withLock {
                // 清除数据后，排队中的旧提交直接丢弃，避免把已删记录写回。
                if (generation.get() != token) return@withLock
                try {
                    persist(records)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    // 落库失败不能让进程崩掉；记下失败，下一次写入返回 false。
                    writeFailed.set(true)
                    onWriteError(error)
                }
            }
        }
        return true
    }

    override fun clear() {
        generation.incrementAndGet()
        state.value = PillboxRecords()
        worker.launch {
            writeMutex.withLock {
                try {
                    clearAll()
                    persistedLogIds = emptySet()
                    writeFailed.set(false)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    onWriteError(error)
                }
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
