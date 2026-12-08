package com.pillbox.core.model.focus

import com.pillbox.core.model.RecordId
import com.pillbox.core.model.clock.Clock
import com.pillbox.core.model.clock.MonotonicTimer
import com.pillbox.core.model.clock.SystemMonotonicTimer
import com.pillbox.core.model.contract.FocusModule
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.contract.WriteResult.Reason
import com.pillbox.core.model.store.DataClearTarget
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.scan

/**
 * 专注模块实现。
 *
 * 计时用单调时钟推进，不读系统墙钟；开始、暂停、恢复、结束各落库一次，
 * 进程重启后从落盘的 `activeSeconds` 与 `paused` 恢复（跨模块约定 §1.5）。
 *
 * 界面用 [observeTodaySummary] / [observeSessionsOn] 订阅快照，
 * 运行中的秒数由调用方按需刷新 [todaySummary] 取得。
 */
class FocusService(
    private val clock: Clock,
    private val store: FocusStore,
    private val timer: MonotonicTimer = SystemMonotonicTimer(),
) : FocusModule, DataClearTarget {

    /** 运行中会话的标识；无会话时为 null。 */
    private var runningId: String? = null

    /** 本次运行段的单调起点；暂停期间为 null。 */
    private var runningSinceNanos: Long? = null

    /** 是否已从存储恢复过运行态。 */
    private var restored = false

    /** 最近一次结算的会话标识；用于重复提交结束时返回同一段。 */
    private var lastSettledId: String? = null

    private val sessions: List<FocusSession> get() = store.sessions.value

    /** 写入信号：快照每次变化（加载、开始、暂停、结算、清除）自增一次。 */
    override val version: Flow<Int> =
        store.sessions.map { Unit }.scan(0) { count, _ -> count + 1 }

    /** 今日摘要流；首次加载完成、开始/暂停/结束与跨日时自动更新。 */
    fun observeTodaySummary(today: LocalDate): Flow<FocusTodaySummary> =
        store.sessions.map { summaryOf(it, today) }

    /** 指定日期的会话流，按开始时间升序。 */
    fun observeSessionsOn(date: LocalDate): Flow<List<FocusSession>> =
        store.sessions.map { all -> all.filter { it.date == date }.sortedBy { it.startedAt } }

    /** 等待首次加载并恢复运行态；应用启动时调用，避免读到空快照。 */
    suspend fun awaitLoaded() {
        store.awaitLoaded()
        ensureRestored()
    }

    /**
     * 把当前运行段已累计的秒数落盘并重新起算，不改变运行/暂停状态。
     *
     * 供应用退到后台或周期性刷新调用，缩小进程被杀时的丢失窗口。
     * 暂停中或没有运行会话时不做任何事。
     */
    @Synchronized
    fun flush() {
        ensureRestored()
        val running = currentSession() ?: return
        if (running.paused) return
        val live = liveSeconds()
        if (live <= 0) return

        val settled = running.copy(activeSeconds = running.activeSeconds + live)
        runningSinceNanos = timer.nowNanos()
        store.save(settled)
    }

    @Synchronized
    override fun todaySummary(): FocusTodaySummary = summaryOf(sessions, clock.today())

    @Synchronized
    override fun sessionsOn(date: LocalDate): List<FocusSession> =
        sessions.filter { it.date == date }.sortedBy { it.startedAt }

    @Synchronized
    override fun start(presetSeconds: Int): WriteResult<FocusSession> {
        ensureRestored()
        // 已有会话时重复开始返回同一段，便于安全重试。
        currentSession()?.let { return WriteResult.Ok(it) }
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        if (presetSeconds <= 0) return WriteResult.Error(Reason.INVALID_DURATION)

        val now = clock.now()
        val zone = clock.zone()
        val session = FocusSession(
            id = RecordId.newId(),
            date = now.atZone(zone).toLocalDate(),
            startedAt = now,
            offsetMinutes = now.atZone(zone).offset.totalSeconds / 60,
            activeSeconds = 0,
            status = FocusStatus.RUNNING,
            paused = false,
            targetSeconds = presetSeconds,
        )
        runningId = session.id
        runningSinceNanos = timer.nowNanos()
        lastSettledId = null
        store.save(session)
        return WriteResult.Ok(session)
    }

    @Synchronized
    override fun pause(): WriteResult<Unit> {
        ensureRestored()
        val session = currentSession()
            ?: return WriteResult.Error(Reason.NO_RUNNING_SESSION)
        if (session.paused) return WriteResult.Ok(Unit)

        // 把本次运行段结算进 activeSeconds，并落盘暂停标记。
        val settled = settle(session).copy(paused = true)
        runningSinceNanos = null
        store.save(settled)
        return WriteResult.Ok(Unit)
    }

    @Synchronized
    override fun resume(): WriteResult<Unit> {
        ensureRestored()
        val session = currentSession()
            ?: return WriteResult.Error(Reason.NO_RUNNING_SESSION)
        if (!session.paused) {
            // 已在运行：只补齐单调起点，不重复落库。
            if (runningSinceNanos == null) runningSinceNanos = timer.nowNanos()
            return WriteResult.Ok(Unit)
        }

        runningSinceNanos = timer.nowNanos()
        store.save(session.copy(paused = false))
        return WriteResult.Ok(Unit)
    }

    @Synchronized
    override fun finish(): WriteResult<FocusSession> {
        ensureRestored()
        val running = currentSession() ?: return lastCompleted()

        val settled = settle(running).copy(
            endedAt = clock.now(),
            status = FocusStatus.COMPLETED,
            paused = false,
        )
        runningId = null
        runningSinceNanos = null
        lastSettledId = settled.id
        store.save(settled)
        return WriteResult.Ok(settled)
    }

    @Synchronized
    override fun cancel(): WriteResult<Unit> {
        ensureRestored()
        val running = currentSession() ?: return WriteResult.Ok(Unit)

        val cancelled = settle(running).copy(
            endedAt = clock.now(),
            status = FocusStatus.CANCELLED,
            paused = false,
        )
        runningId = null
        runningSinceNanos = null
        lastSettledId = null
        store.save(cancelled)
        return WriteResult.Ok(Unit)
    }

    /** 回到「无记录、无运行中会话」状态。 */
    @Synchronized
    override fun onDataCleared() {
        runningId = null
        runningSinceNanos = null
        lastSettledId = null
        restored = true
        store.clear()
    }

    /** 从存储恢复运行态；只执行一次，且必须在首次加载完成后。 */
    @Synchronized
    private fun ensureRestored() {
        if (restored || !store.isLoaded) return
        restored = true
        // 正常只有一条运行中会话；脏数据时与 DAO 一致取最新一条。
        val running = sessions
            .filter { it.status == FocusStatus.RUNNING }
            .maxByOrNull { it.startedAt }
        runningId = running?.id
        // 暂停中的会话恢复后仍停在暂停态，不自动继续计时。
        runningSinceNanos = when {
            running == null -> null
            running.paused -> null
            else -> timer.nowNanos()
        }
    }

    @Synchronized
    private fun summaryOf(all: List<FocusSession>, today: LocalDate): FocusTodaySummary {
        ensureRestored()
        val completed = all.filter { it.date == today && it.status == FocusStatus.COMPLETED }
        val running = currentSession()
        val live = liveSeconds()

        // 归属昨天、结束于今天的会话：只读展示，不进入今天的合计。
        val carryOver = all
            .filter { session ->
                val ended = session.displayEndedAt
                session.date == today.minusDays(1) &&
                    session.status == FocusStatus.COMPLETED &&
                    ended != null &&
                    ended.atZone(clock.zone()).toLocalDate() == today
            }
            .maxByOrNull { it.displayEndedAt!! }

        return FocusTodaySummary(
            totalSeconds = completed.sumOf { it.activeSeconds },
            sessionCount = completed.size,
            running = running?.let {
                RunningSession(
                    id = it.id,
                    date = it.date,
                    startedAt = it.startedAt,
                    elapsedSeconds = it.activeSeconds + live,
                    state = if (it.paused) RunningState.PAUSED else RunningState.RUNNING,
                    targetSeconds = it.targetSeconds,
                )
            },
            carryOver = carryOver,
        )
    }

    /** 把本次运行段的秒数结算进 `activeSeconds`；暂停时间不在单调区间内。 */
    private fun settle(session: FocusSession): FocusSession =
        session.copy(activeSeconds = session.activeSeconds + liveSeconds())

    private fun liveSeconds(): Int =
        runningSinceNanos?.let { (timer.elapsedSince(it).toMillis() / 1000).toInt() } ?: 0

    private fun currentSession(): FocusSession? =
        runningId?.let { id ->
            sessions.firstOrNull { it.id == id && it.status == FocusStatus.RUNNING }
        }

    /** 重复提交结束时只返回刚结算的那一段，不二次累加。 */
    private fun lastCompleted(): WriteResult<FocusSession> {
        val id = lastSettledId ?: return WriteResult.Error(Reason.NO_RUNNING_SESSION)
        val settled = sessions.firstOrNull {
            it.id == id && it.status == FocusStatus.COMPLETED
        } ?: return WriteResult.Error(Reason.NO_RUNNING_SESSION)
        return WriteResult.Ok(settled)
    }
}
