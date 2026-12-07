package com.pillbox.core.testing

import com.pillbox.core.model.clock.Clock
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
import com.pillbox.core.model.medbox.MedicationLog
import com.pillbox.core.model.medbox.PillBoard
import com.pillbox.core.model.medbox.PillKind
import com.pillbox.core.model.medbox.PillRecordState
import com.pillbox.core.model.medbox.PillState
import com.pillbox.core.model.medbox.PillTodaySummary
import com.pillbox.core.model.period.BleedingPeriod
import com.pillbox.core.model.period.PeriodTodaySummary
import com.pillbox.core.model.period.SymptomDay
import com.pillbox.core.model.reminder.ReminderPlan
import com.pillbox.core.model.reminder.ReminderScheduler
import com.pillbox.core.model.reminder.PermissionState
import java.time.LocalDate
import java.time.ZoneOffset


/**
 * 内存态的药盒模块。
 *
 * 只用于骨架联调与模块并行开发。
 * 真实持久化由 Issue #3 接入，替换实现即可，页面不需要改动。
 */
class InMemoryPillboxModule(
    private val clock: Clock,
    boards: List<PillBoard> = listOf(SampleData.boardA()),
    reminderTime: java.time.LocalTime? = java.time.LocalTime.of(21, 0),
) : PillboxModule {

    private val boardList = boards.toMutableList()
    private val logs = mutableMapOf<Pair<String, LocalDate>, MedicationLog>()

    /** 当前药板指针；未建立药板时为 null。 */
    var currentBoardId: String? = boardList.firstOrNull()?.id

    /** 提醒设置。 */
    var reminder: java.time.LocalTime? = reminderTime

    /** 已安排的计划，供测试断言。 */
    var lastPlan: ReminderPlan? = null
        private set

    override fun todaySummary(): PillTodaySummary {
        val today = clock.today()
        val board = boardList.firstOrNull { it.id == currentBoardId }
            ?: return PillTodaySummary.NotConfigured
        val index = board.indexOf(today) ?: return PillTodaySummary.NotConfigured

        val log = logs[board.id to today]
        val record = if (log == null) {
            PillRecordState.NotRecorded
        } else {
            PillRecordState.Taken(log.takenAt, log.offsetMinutes)
        }

        return PillTodaySummary.Configured(
            PillState(
                boardId = board.id,
                pillIndex = index,
                pillKind = board.kindOf(index),
                planDate = today,
                record = record,
                reminderTime = reminder,
            ),
        )
    }

    override fun markTaken(date: LocalDate): WriteResult<MedicationLog> {
        val board = boardFor(date)
            ?: return WriteResult.Error(WriteResult.Reason.NO_BOARD_FOR_DATE)
        if (date.isBefore(board.startDate)) {
            return WriteResult.Error(WriteResult.Reason.CLOSED_BOARD)
        }
        if (date.isAfter(board.endDate)) {
            return WriteResult.Error(WriteResult.Reason.CLOSED_BOARD)
        }

        val now = clock.now()
        // 自然键为 (boardId, date)：重复标记覆盖同一行，不新增。
        val existing = logs[board.id to date]
        val log = MedicationLog(
            id = existing?.id ?: com.pillbox.core.model.RecordId.newId(),
            boardId = board.id,
            date = date,
            takenAt = now,
            offsetMinutes = offsetMinutesOf(now),
        )
        logs[board.id to date] = log
        return WriteResult.Ok(log)
    }

    override fun undo(date: LocalDate): WriteResult<Unit> {
        val board = boardFor(date) ?: return WriteResult.Ok(Unit)
        logs.remove(board.id to date)
        return WriteResult.Ok(Unit)
    }

    override fun refreshReminders() {
        val board = boardList.firstOrNull { it.id == currentBoardId } ?: return
        val time = reminder ?: return
        lastPlan = ReminderPlan(
            enabled = true,
            time = time,
            boardId = board.id,
            dates = board.startDate.datesUntil(board.endDate.plusDays(1)).toList(),
        )
    }

    private fun boardFor(date: LocalDate): PillBoard? =
        boardList.firstOrNull { date >= it.startDate && date <= it.endDate }

    private fun offsetMinutesOf(instant: java.time.Instant): Int =
        java.time.OffsetDateTime.ofInstant(instant, clock.zone()).offset.totalSeconds / 60
}

/**
 * 内存态的经期模块。
 */
class InMemoryPeriodModule(
    private val clock: Clock,
    periods: List<BleedingPeriod> = listOf(SampleData.ongoingBleeding()),
    symptoms: List<SymptomDay> = listOf(SampleData.baseSymptom()),
) : PeriodModule {

    private val periodList = periods.toMutableList()
    private val symptomMap = symptoms.associateBy { it.date }.toMutableMap()

    override fun todaySummary(): PeriodTodaySummary {
        val today = clock.today()
        val ongoing = periodList.firstOrNull { it.isOngoing && it.startDate <= today }
        if (ongoing != null) {
            val dayIndex = java.time.temporal.ChronoUnit.DAYS.between(ongoing.startDate, today).toInt() + 1
            return PeriodTodaySummary.Bleeding(ongoing.startDate, dayIndex)
        }

        val last = periodList.filter { it.endDate != null }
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
        return WriteResult.Ok(Unit)
    }

    override fun periodsOverlapping(from: LocalDate, to: LocalDate): List<BleedingPeriod> =
        periodList.filter { period ->
            val start = period.startDate
            val end = period.endDate ?: LocalDate.MAX
            start <= to && end >= from
        }
}

/**
 * 内存态的专注模块。
 */
class InMemoryFocusModule(
    private val clock: Clock,
    sessions: List<FocusSession> = listOf(SampleData.baseFocusSession()),
) : FocusModule {

    private val sessionList = sessions.toMutableList()

    override fun todaySummary(): FocusTodaySummary {
        val today = clock.today()
        val completed = sessionList.filter { it.date == today && it.status == FocusStatus.COMPLETED }
        val running = sessionList.firstOrNull { it.status == FocusStatus.RUNNING }
        return FocusTodaySummary(
            totalSeconds = completed.sumOf { it.activeSeconds },
            sessionCount = completed.size,
            running = running?.let {
                RunningSession(
                    id = it.id,
                    startedAt = it.startedAt,
                    elapsedSeconds = it.activeSeconds,
                    state = RunningState.RUNNING,
                )
            },
        )
    }

    override fun sessionsOn(date: LocalDate): List<FocusSession> =
        sessionList.filter { it.date == date }

    override fun start(presetSeconds: Int): WriteResult<FocusSession> {        val now = clock.now()
        val session = FocusSession(
            id = com.pillbox.core.model.RecordId.newId(),
            date = java.time.LocalDate.ofInstant(now, clock.zone()),
            startedAt = now,
            offsetMinutes = java.time.OffsetDateTime.ofInstant(now, clock.zone())
                .offset.totalSeconds / 60,
            activeSeconds = 0,
            status = FocusStatus.RUNNING,
        )
        sessionList += session
        return WriteResult.Ok(session)
    }

    override fun pause(): WriteResult<Unit> = WriteResult.Ok(Unit)

    override fun resume(): WriteResult<Unit> = WriteResult.Ok(Unit)

    override fun finish(): WriteResult<FocusSession> {
        val index = sessionList.indexOfLast { it.status == FocusStatus.RUNNING }
        if (index < 0) {
            return WriteResult.Error(WriteResult.Reason.NO_RUNNING_SESSION)
        }
        val running = sessionList[index]
        // 重复提交结束返回已结算会话，不二次累加。
        if (running.endedAt != null) {
            return WriteResult.Ok(running)
        }
        val settled = running.copy(
            endedAt = clock.now(),
            status = FocusStatus.COMPLETED,
        )
        sessionList[index] = settled
        return WriteResult.Ok(settled)
    }

    override fun cancel(): WriteResult<Unit> {
        val index = sessionList.indexOfLast { it.status == FocusStatus.RUNNING }
        if (index < 0) {
            return WriteResult.Error(WriteResult.Reason.NO_RUNNING_SESSION)
        }
        sessionList[index] = sessionList[index].copy(
            endedAt = clock.now(),
            status = FocusStatus.CANCELLED,
        )
        return WriteResult.Ok(Unit)
    }
}

/**
 * 记录调度的假实现。
 *
 * 记录 `schedule` / `cancelAll` 调用与最后一次 [ReminderPlan]。
 */
class FakeReminderScheduler : ReminderScheduler {
    /** 最后一次排期的计划。 */
    var lastPlan: ReminderPlan? = null
        private set

    /** cancelAll 的调用次数。 */
    var cancelAllCount: Int = 0
        private set

    override fun schedule(plan: ReminderPlan) {
        lastPlan = plan
    }

    override fun cancelAll() {
        cancelAllCount++
        lastPlan = null
    }

    override fun requestPermission(): PermissionState = PermissionState.GRANTED
}
