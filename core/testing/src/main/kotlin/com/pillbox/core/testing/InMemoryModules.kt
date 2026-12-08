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
import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.focus.FocusStatus
import com.pillbox.core.model.focus.FocusTodaySummary
import com.pillbox.core.model.focus.RunningSession
import com.pillbox.core.model.focus.RunningState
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
 * 内存态的专注模块。
 *
 * 运行中的计时由 [MonotonicTimer] 推进，不读系统墙钟；
 * 暂停时把已用秒数结算进 `activeSeconds`，恢复后从该值继续累加（契约 §1.5）。
 */
class InMemoryFocusModule(
    private val clock: Clock,
    sessions: List<FocusSession> = listOf(SampleData.baseFocusSession()),
    private val timer: MonotonicTimer = SystemMonotonicTimer(),
) : FocusModule, DataClearTarget {

    private val sessionList = sessions.toMutableList()

    /** 写入版本号；每次写入成功后自增，供界面判断是否需要重新读取摘要。 */
    private val _version = MutableStateFlow(0)
    override val version: StateFlow<Int> = _version.asStateFlow()

    /** 运行中会话的标识；无会话时为 null。 */
    private var runningId: String? = null

    /** 本次运行段的单调起点；暂停期间为 null。 */
    private var runningSinceNanos: Long? = null

    init {
        sessionList.firstOrNull { it.status == FocusStatus.RUNNING }?.let {
            runningId = it.id
            // 暂停中的会话恢复后仍停在暂停态，不自动继续计时。
            runningSinceNanos = if (it.paused) null else timer.nowNanos()
        }
    }

    override fun todaySummary(): FocusTodaySummary {
        val today = clock.today()
        val completed = sessionList.filter { it.date == today && it.status == FocusStatus.COMPLETED }
        val running = currentSession()
        val liveSeconds = liveSeconds()

        // 归属昨天、结束于今天的会话：只读展示，不进入今天的合计。
        val carryOver = sessionList
            .filter {
                val endedAt = it.endedAt
                it.date == today.minusDays(1) &&
                    it.status == FocusStatus.COMPLETED &&
                    endedAt != null &&
                    endedAt.atZone(clock.zone()).toLocalDate() == today
            }
            .maxByOrNull { it.endedAt!! }

        return FocusTodaySummary(
            totalSeconds = completed.sumOf { it.activeSeconds },
            sessionCount = completed.size,
            running = running?.let {
                RunningSession(
                    id = it.id,
                    startedAt = it.startedAt,
                    elapsedSeconds = it.activeSeconds + liveSeconds,
                    state = if (it.paused) RunningState.PAUSED else RunningState.RUNNING,
                )
            },
            carryOver = carryOver,
        )
    }

    override fun sessionsOn(date: LocalDate): List<FocusSession> =
        sessionList.filter { it.date == date }

    override fun start(presetSeconds: Int): WriteResult<FocusSession> {
        // 已有一段落运行中时重复调用不新建会话，便于安全重试。
        currentSession()?.let { return WriteResult.Ok(it) }

        val now = clock.now()
        val session = FocusSession(
            id = com.pillbox.core.model.RecordId.newId(),
            date = now.atZone(clock.zone()).toLocalDate(),
            startedAt = now,
            offsetMinutes = java.time.OffsetDateTime.ofInstant(now, clock.zone())
                .offset.totalSeconds / 60,
            activeSeconds = 0,
            status = FocusStatus.RUNNING,
        )
        sessionList += session
        _version.value += 1
        runningId = session.id
        runningSinceNanos = timer.nowNanos()
        return WriteResult.Ok(session)
    }

    override fun pause(): WriteResult<Unit> {
        val session = currentSession()
            ?: return WriteResult.Error(WriteResult.Reason.NO_RUNNING_SESSION)
        if (runningSinceNanos == null && session.paused) return WriteResult.Ok(Unit)

        // 把本次运行段结算进 activeSeconds，并落盘暂停标记。
        val paused = settle(session).copy(paused = true)
        replace(paused)
        runningSinceNanos = null
        return WriteResult.Ok(Unit)
    }

    override fun resume(): WriteResult<Unit> {
        val session = currentSession()
            ?: return WriteResult.Error(WriteResult.Reason.NO_RUNNING_SESSION)
        if (!session.paused && runningSinceNanos != null) return WriteResult.Ok(Unit)

        if (session.paused) replace(session.copy(paused = false))
        runningSinceNanos = timer.nowNanos()
        return WriteResult.Ok(Unit)
    }

    override fun finish(): WriteResult<FocusSession> {
        val running = currentSession()
        if (running == null) {
            // 重复提交结束返回最近一次已结算会话，不二次累加。
            val settled = sessionList.lastOrNull { it.status == FocusStatus.COMPLETED }
            return settled?.let { WriteResult.Ok(it) }
                ?: WriteResult.Error(WriteResult.Reason.NO_RUNNING_SESSION)
        }

        val settled = settle(running).copy(
            endedAt = clock.now(),
            status = FocusStatus.COMPLETED,
            paused = false,
        )
        replace(settled)
        runningId = null
        runningSinceNanos = null
        return WriteResult.Ok(settled)
    }

    override fun cancel(): WriteResult<Unit> {
        val running = currentSession()
        if (running == null) {
            // 无进行中会话时重复取消也返回成功，便于安全重试。
            return WriteResult.Ok(Unit)
        }

        val cancelled = settle(running).copy(
            endedAt = clock.now(),
            status = FocusStatus.CANCELLED,
            paused = false,
        )
        replace(cancelled)
        runningId = null
        runningSinceNanos = null
        return WriteResult.Ok(Unit)
    }

    /** 把本次运行段的秒数结算进 `activeSeconds`，并重置单调起点。 */
    private fun settle(session: FocusSession): FocusSession {
        val updated = session.copy(activeSeconds = session.activeSeconds + liveSeconds())
        replace(updated)
        if (runningSinceNanos != null) runningSinceNanos = timer.nowNanos()
        return updated
    }

    private fun liveSeconds(): Int =
        runningSinceNanos?.let { (timer.elapsedSince(it).toMillis() / 1000).toInt() } ?: 0

    private fun currentSession(): FocusSession? =
        runningId?.let { id -> sessionList.firstOrNull { it.id == id && it.status == FocusStatus.RUNNING } }

    private fun replace(session: FocusSession) {
        val index = sessionList.indexOfFirst { it.id == session.id }
        if (index >= 0) sessionList[index] = session
        _version.value += 1
    }

    /** 回到「无记录、无运行中会话」状态。 */
    override fun onDataCleared() {
        sessionList.clear()
        runningId = null
        runningSinceNanos = null
        _version.value += 1
    }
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
