package com.pillbox.core.data.store

import com.pillbox.core.model.period.PeriodRecords
import com.pillbox.core.model.period.PeriodStore
import com.pillbox.core.model.store.BleedingPeriodStore
import com.pillbox.core.model.store.SymptomDayStore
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
 * 以 [PeriodStore] 快照接口封装的 Room 实现。
 *
 * 与 [RoomPillboxStore] 同一套写入语义：
 * 内存快照立即发布，落库在单线程队列里按提交顺序串行执行；
 * 换板、撤销与清除数据不会互相越序。
 */
class RoomPeriodStore(
    private val periods: BleedingPeriodStore,
    private val symptoms: SymptomDayStore,
    /** 清除数据时由存储层执行；与写队列共用同一串行线程。 */
    private val clearAll: suspend () -> Unit,
    scope: CoroutineScope? = null,
    /** 落库失败时上报（记录日志或提示界面），这里不做重试。 */
    private val onWriteError: (Throwable) -> Unit = {},
) : PeriodStore {

    private val worker = scope ?: CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val state = MutableStateFlow(PeriodRecords())
    override val records: StateFlow<PeriodRecords> = state.asStateFlow()

    private val generation = AtomicLong(0)
    private val loaded = CompletableDeferred<Unit>()
    private val writeMutex = Mutex()

    /** 上一次落库失败，下一次写入时返回 false 让调用方提示重试。 */
    private val writeFailed = AtomicBoolean(false)

    /** 仅供写队列串行访问。 */
    private var persistedPeriodIds: Set<String> = emptySet()
    private var persistedSymptomDates: Set<LocalDate> = emptySet()

    init {
        worker.launch {
            try {
                writeMutex.withLock {
                    val snapshot = load()
                    // 落库基线始终取自已载快照：删除差集依赖它，缺了就会把已清除的行留在库里。
                    persistedPeriodIds = snapshot.periods.mapTo(mutableSetOf()) { it.id }
                    persistedSymptomDates = snapshot.symptoms.mapTo(mutableSetOf()) { it.date }
                    // 清除先于加载：以空快照为准，已载数据不能回填。
                    if (generation.get() == 0L) state.value = snapshot
                }
            } finally {
                loaded.complete(Unit)
            }
        }
    }

    /** 等待首次加载完成；测试与需要确定快照的调用方使用。 */
    suspend fun awaitLoaded() = loaded.await()

    /** 等待已排队的写入完成；测试与需要确定落库结果的调用方使用。 */
    suspend fun awaitPendingWrites() {
        worker.launch { writeMutex.withLock { } }.join()
    }

    override fun save(records: PeriodRecords): Boolean {
        // 首次加载完成前快照还是空的：这时接受写入会让删除差集对着空基线算，
        // 已清除的行留在库里、旧记录在会话内隐身。交给调用方提示稍后重试。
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
        state.value = PeriodRecords()
        worker.launch {
            writeMutex.withLock {
                try {
                    clearAll()
                    persistedPeriodIds = emptySet()
                    persistedSymptomDates = emptySet()
                    writeFailed.set(false)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    onWriteError(error)
                }
            }
        }
    }

    private suspend fun load(): PeriodRecords {
        // 区间按全量范围读入：结束日未知的进行中区间也要拿到。
        val periodList = periods.periodsOverlapping(MIN_DATE, MAX_DATE)
        val symptomList = symptoms.symptomsIn(MIN_DATE, MAX_DATE)
        return PeriodRecords(
            periods = periodList.sortedBy { it.startDate },
            symptoms = symptomList.sortedBy { it.date },
        )
    }

    private suspend fun persist(records: PeriodRecords) {
        records.periods.forEach { periods.upsertPeriod(it) }
        val targetPeriodIds = records.periods.mapTo(mutableSetOf()) { it.id }
        (persistedPeriodIds - targetPeriodIds).forEach { periods.deletePeriod(it) }
        persistedPeriodIds = targetPeriodIds

        // 症状以日期为自然键：整行覆盖，四项的合并由业务模块完成。
        records.symptoms.forEach { symptoms.upsertSymptom(it) }
        val targetDates = records.symptoms.mapTo(mutableSetOf()) { it.date }
        (persistedSymptomDates - targetDates).forEach { symptoms.deleteSymptom(it) }
        persistedSymptomDates = targetDates
    }

    private companion object {
        val MIN_DATE: LocalDate = LocalDate.of(1, 1, 1)
        val MAX_DATE: LocalDate = LocalDate.of(9999, 12, 31)
    }
}
