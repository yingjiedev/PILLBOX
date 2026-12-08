package com.pillbox.core.testing

import com.pillbox.core.model.clock.Clock
import com.pillbox.core.model.clock.MonotonicTimer
import com.pillbox.core.model.clock.SystemMonotonicTimer
import com.pillbox.core.model.contract.FocusModule
import com.pillbox.core.model.contract.PeriodModule
import com.pillbox.core.model.contract.PillboxModule
import com.pillbox.core.model.contract.SymptomField
import com.pillbox.core.model.contract.SymptomLevel
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.focus.FocusStore
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillBoard
import com.pillbox.core.model.medbox.PillboxRecords
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.period.BleedingPeriod
import com.pillbox.core.model.period.PeriodTodaySummary
import com.pillbox.core.model.period.SymptomDay
import com.pillbox.core.model.reminder.ReminderPlan
import com.pillbox.core.model.reminder.ReminderScheduler
import com.pillbox.core.model.reminder.ReminderSettings
import com.pillbox.core.model.reminder.PermissionState
import com.pillbox.core.model.store.DataClearTarget
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.update


/** 以合成数据初始化药盒业务；委托给真实 [PillboxService]，供跨模块联调。 */
class InMemoryPillboxModule private constructor(
    private val service: PillboxService,
) : PillboxModule by service, DataClearTarget by service {

    constructor(
        clock: Clock,
        boards: List<PillBoard> = listOf(SampleData.boardA()),
        reminderTime: java.time.LocalTime? = java.time.LocalTime.of(21, 0),
    ) : this(
        PillboxService(
            clock = clock,
            store = InMemoryPillboxStore(
                PillboxRecords(
                    boards = boards,
                    currentBoardId = boards.firstOrNull()?.id,
                    reminderSettings = ReminderSettings(enabled = reminderTime != null, time = reminderTime),
                ),
            ),
        ),
    )
}
/**
 * 内存态的经期模块。
 */
class InMemoryPeriodModule(
    private val clock: Clock,
    periods: List<BleedingPeriod> = listOf(SampleData.ongoingBleeding()),
    symptoms: List<SymptomDay> = listOf(SampleData.baseSymptom()),
) : PeriodModule, DataClearTarget {

    private val periodList = periods.toMutableList()
    private val symptomMap = symptoms.associateBy { it.date }.toMutableMap()

    /** 写入版本号；每次写入成功后自增，供界面判断是否需要重新读取摘要。 */
    private val _version = MutableStateFlow(0)
    override val version: StateFlow<Int> = _version.asStateFlow()

    override fun todaySummary(): PeriodTodaySummary {
        val today = clock.today()
        // 今天落在区间内（进行中，或结束日在今天之后）就是正在出血。
        // 多个区间覆盖今天时取开始日最晚的一段。
        val covering = periodList
            .filter { it.startDate <= today && (it.endDate?.isAfter(today) ?: true) }
            .maxByOrNull { it.startDate }
        if (covering != null) {
            val dayIndex = java.time.temporal.ChronoUnit.DAYS.between(covering.startDate, today).toInt() + 1
            return PeriodTodaySummary.Bleeding(covering.startDate, dayIndex)
        }

        val last = periodList
            .filter { it.endDate != null && !it.endDate!!.isAfter(today) }
            .maxByOrNull { it.endDate!! }
            ?: return PeriodTodaySummary.NoRecord

        val daysSinceEnd = java.time.temporal.ChronoUnit.DAYS.between(last.endDate, today).toInt()
        return PeriodTodaySummary.LastEnded(last.startDate, last.endDate!!, daysSinceEnd)
    }

    override fun symptoms(date: LocalDate): SymptomDay? = symptomMap[date]

    override fun setSymptom(
        date: LocalDate,
        field: SymptomField,
        value: SymptomLevel?,
    ): WriteResult<Unit> {
        val current = symptomMap[date] ?: SymptomDay(date)
        val updated = when (field) {
            SymptomField.PAIN -> current.copy(pain = (value as? SymptomLevel.Pain)?.level)
            SymptomField.MOOD -> current.copy(mood = (value as? SymptomLevel.Mood)?.level)
            SymptomField.ENERGY -> current.copy(energy = (value as? SymptomLevel.Energy)?.level)
            SymptomField.SLEEP -> current.copy(sleep = (value as? SymptomLevel.Sleep)?.level)
        }
        symptomMap[date] = updated
        _version.value += 1
        return WriteResult.Ok(Unit)
    }

    override fun periodsOverlapping(from: LocalDate, to: LocalDate): List<BleedingPeriod> {
        // 进行中的区间只展开到今天：未来月份不应该出现尚未发生的出血。
        val today = clock.today()
        return periodList
            .filter { period ->
                val start = period.startDate
                val end = period.endDate ?: today
                start <= to && end >= from
            }
            .sortedBy { it.startDate }
    }

    override fun startBleeding(date: LocalDate): WriteResult<BleedingPeriod> {
        if (date.isAfter(clock.today())) {
            return WriteResult.Error(WriteResult.Reason.INVALID_RANGE)
        }

        // 重复点击开始：该日期已在进行中的区间里时返回同一段。
        val covering = periodList
            .filter { it.isOngoing && it.startDate <= date }
            .maxByOrNull { it.startDate }
        if (covering != null) return WriteResult.Ok(covering)

        val period = BleedingPeriod(
            id = com.pillbox.core.model.RecordId.newId(),
            startDate = date,
            endDate = null,
        )
        periodList += period
        _version.value += 1
        return WriteResult.Ok(period)
    }

    override fun endBleeding(date: LocalDate): WriteResult<Unit> {
        if (date.isAfter(clock.today())) {
            return WriteResult.Error(WriteResult.Reason.INVALID_RANGE)
        }

        val ongoing = periodList
            .filter { it.isOngoing && it.startDate <= date }
            .maxByOrNull { it.startDate }
            ?: return WriteResult.Ok(Unit)

        replacePeriod(ongoing.copy(endDate = date))
        return WriteResult.Ok(Unit)
    }

    override fun upsertPeriod(period: BleedingPeriod): WriteResult<BleedingPeriod> {
        val today = clock.today()
        val end = period.endDate
        if (end != null && end.isBefore(period.startDate)) {
            return WriteResult.Error(WriteResult.Reason.INVALID_RANGE)
        }
        if (period.startDate.isAfter(today) || (end != null && end.isAfter(today))) {
            return WriteResult.Error(WriteResult.Reason.INVALID_RANGE)
        }

        replacePeriod(period)
        return WriteResult.Ok(period)
    }

    override fun deletePeriod(id: String): WriteResult<Unit> {
        periodList.removeAll { it.id == id }
        _version.value += 1
        return WriteResult.Ok(Unit)
    }

    private fun replacePeriod(period: BleedingPeriod) {
        val index = periodList.indexOfFirst { it.id == period.id }
        if (index >= 0) periodList[index] = period else periodList += period
        _version.value += 1
    }

    /** 回到「无记录」状态。 */
    override fun onDataCleared() {
        periodList.clear()
        symptomMap.clear()
        _version.value += 1
    }
}

/**
 * 内存态专注存储。
 *
 * 模拟 `RoomFocusStore` 的快照语义，供界面测试与联调使用；
 * 不涉及磁盘，进程内共享同一份会话列表。
 */
class InMemoryFocusStore(
    sessions: List<FocusSession> = emptyList(),
) : FocusStore {

    private val state = MutableStateFlow(sessions)

    override val sessions: StateFlow<List<FocusSession>> = state.asStateFlow()

    override val isLoaded: Boolean = true

    override suspend fun awaitLoaded() = Unit

    override fun save(session: FocusSession) {
        state.update { all ->
            (all.filterNot { it.id == session.id } + session).sortedBy { it.startedAt }
        }
    }

    override fun clear() {
        state.value = emptyList()
    }
}

/**
 * 内存态的专注模块。
 *
 * 委托给真实的 [FocusService] 与 [InMemoryFocusStore]，
 * 保证测试替身与生产实现共用同一套计时、暂停与结算规则。
 */
class InMemoryFocusModule(
    clock: Clock,
    sessions: List<FocusSession> = listOf(SampleData.baseFocusSession()),
    timer: MonotonicTimer = SystemMonotonicTimer(),
) : FocusModule, DataClearTarget {

    private val service = FocusService(clock, InMemoryFocusStore(sessions), timer)

    override val version: Flow<Int> = service.version

    override fun todaySummary() = service.todaySummary()

    override fun sessionsOn(date: LocalDate): List<FocusSession> = service.sessionsOn(date)

    override fun start(presetSeconds: Int): WriteResult<FocusSession> = service.start(presetSeconds)

    override fun pause(): WriteResult<Unit> = service.pause()

    override fun resume(): WriteResult<Unit> = service.resume()

    override fun finish(): WriteResult<FocusSession> = service.finish()

    override fun cancel(): WriteResult<Unit> = service.cancel()

    override fun onDataCleared() = service.onDataCleared()
}

/**
 * 记录调度的假实现。
 *
 * 记录 `schedule` / `cancelAll` 调用与最后一次 [ReminderPlan]。
 */
class FakeReminderScheduler(
    /** 假实现返回的权限状态。 */
    var permission: PermissionState = PermissionState.GRANTED,
) : ReminderScheduler {
    /** 最后一次排期的计划。 */
    var lastPlan: ReminderPlan? = null
        private set

    /** 排期调用的次数。 */
    var scheduleCount: Int = 0
        private set

    /** cancelAll 的调用次数。 */
    var cancelAllCount: Int = 0
        private set

    /** 请求权限的次数。 */
    var requestPermissionCount: Int = 0
        private set

    override fun schedule(plan: ReminderPlan) {
        scheduleCount++
        lastPlan = plan
    }

    override fun cancelAll() {
        cancelAllCount++
        lastPlan = null
    }

    override fun permissionState(): PermissionState = permission

    override fun requestPermission(callback: (PermissionState) -> Unit) {
        requestPermissionCount++
        callback(permission)
    }
}
