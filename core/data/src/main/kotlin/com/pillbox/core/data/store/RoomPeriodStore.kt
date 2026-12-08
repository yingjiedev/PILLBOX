package com.pillbox.core.data.store

import com.pillbox.core.model.period.PeriodRecords
import com.pillbox.core.model.period.PeriodStore
import com.pillbox.core.model.period.SymptomDay
import com.pillbox.core.model.store.BleedingPeriodStore
import com.pillbox.core.model.store.SymptomDayStore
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
) : PeriodStore {

    private val worker = scope ?: CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val state = MutableStateFlow(PeriodRecords())
    override val records: StateFlow<PeriodRecords> = state.asStateFlow()

    private val mutated = AtomicBoolean(false)
    private val generation = AtomicLong(0)
    private val loaded = CompletableDeferred<Unit>()
    private val writeMutex = Mutex()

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
                    state.value = when {
                        // 清除先于加载：以空快照为准，已载数据不能回填。
                        generation.get() > 0L -> state.value
                        // 加载完成前用户已写入：把改动叠加到已载快照上，既不覆盖刚提交的修改，
                        // 也不让库里的旧记录在本次会话内隐身（同一 id / 日期以内存值为准）。
                        mutated.get() -> merge(snapshot, state.value)
                        else -> snapshot
                    }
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
        mutated.set(true)
        val token = generation.get()
        state.value = records
        worker.launch {
            writeMutex.withLock {
                // 清除数据后，排队中的旧提交直接丢弃，避免把已删记录写回。
                if (generation.get() != token) return@withLock
                // 写队列执行时以最新快照落库：首次加载会把它与已载记录合并，排队中的写法
                // 若只提交调用瞬间的 records，就会把加载前看不到的记录整片删掉。
                persist(state.value)
            }
        }
        return true
    }

    override fun clear() {
        mutated.set(true)
        generation.incrementAndGet()
        state.value = PeriodRecords()
        worker.launch {
            writeMutex.withLock {
                clearAll()
                persistedPeriodIds = emptySet()
                persistedSymptomDates = emptySet()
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

    /**
     * 把加载前提交的改动叠加到已载快照上。
     *
     * 出血区间按 id 覆盖；症状按日期、逐字段叠加：内存里填了的项以内存为准，
     * 没填的项保留库里的值。加载前的「清除」看不到被清的那一行，因此视为无操作，
     * 不会误删库中记录，也不会顺手清掉同一天的其他项。
     */
    private fun merge(loaded: PeriodRecords, pending: PeriodRecords): PeriodRecords {
        val symptoms = loaded.symptoms.associateBy { it.date }.toMutableMap()
        pending.symptoms.forEach { day ->
            val base = symptoms[day.date]
            val merged = SymptomDay(
                date = day.date,
                pain = day.pain ?: base?.pain,
                mood = day.mood ?: base?.mood,
                energy = day.energy ?: base?.energy,
                sleep = day.sleep ?: base?.sleep,
            )
            if (merged.isEmpty) symptoms.remove(day.date) else symptoms[day.date] = merged
        }
        return PeriodRecords(
            periods = (loaded.periods.associateBy { it.id } + pending.periods.associateBy { it.id })
                .values.sortedBy { it.startDate },
            symptoms = symptoms.values.sortedBy { it.date },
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
