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
import com.pillbox.core.model.focus.FocusSessionEdit
import com.pillbox.core.model.focus.FocusStore
import com.pillbox.core.model.focus.FocusWeekSummary
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillBoard
import com.pillbox.core.model.medbox.PillboxRecords
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.period.BleedingPeriod
import com.pillbox.core.model.period.InMemoryPeriodStore
import com.pillbox.core.model.period.PeriodRecords
import com.pillbox.core.model.period.PeriodService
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
 *
 * 业务规则由 [PeriodService] 承担，这里只提供内存态快照，
 * 避免测试替身与真实实现出现两份不同的规则。
 */
class InMemoryPeriodModule private constructor(
    private val service: PeriodService,
) : PeriodModule by service, DataClearTarget by service {

    constructor(
        clock: Clock,
        periods: List<BleedingPeriod> = listOf(SampleData.ongoingBleeding()),
        symptoms: List<SymptomDay> = listOf(SampleData.baseSymptom()),
    ) : this(
        PeriodService(
            clock = clock,
            store = InMemoryPeriodStore(
                PeriodRecords(periods = periods, symptoms = symptoms),
            ),
        ),
    )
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

    override fun delete(id: String) {
        state.update { all -> all.filterNot { it.id == id } }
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

    override fun sessionsIn(from: LocalDate, to: LocalDate): List<FocusSession> =
        service.sessionsIn(from, to)

    override fun sessionDates(): List<LocalDate> = service.sessionDates()

    override fun weekSummary(date: LocalDate): FocusWeekSummary = service.weekSummary(date)

    override fun updateSession(edit: FocusSessionEdit): WriteResult<FocusSession> =
        service.updateSession(edit)

    override fun deleteSession(id: String): WriteResult<Unit> = service.deleteSession(id)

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

    override fun schedule(plan: ReminderPlan): ReminderPlan {
        scheduleCount++
        lastPlan = plan
        return plan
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
