package com.pillbox.core.model.focus

import com.pillbox.core.model.RecordId
import com.pillbox.core.model.clock.Clock
import com.pillbox.core.model.clock.MonotonicTimer
import com.pillbox.core.model.clock.SystemMonotonicTimer
import com.pillbox.core.model.contract.FocusModule
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.contract.WriteResult.Reason
import com.pillbox.core.model.store.DataClearTarget
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.scan

/**
 * 专注模块实现。
 *
 * 计时用单调时钟推进；前台检查到点结算并定期落库。
 * 同次开机沿用落盘的单调起点，无法确认时暂停。前台和闹钟共用结算入口。
 *
 * 界面用 [observeTodaySummary] / [observeSessionsOn] 订阅快照，
 * 运行中的秒数由调用方按需刷新 [todaySummary] 取得。
 */
class FocusService(
    private val clock: Clock,
    private val store: FocusStore,
    private val timer: MonotonicTimer = SystemMonotonicTimer(),
    private val reminder: FocusReminder = FocusReminder.None,
) : FocusModule, DataClearTarget {

    /** 运行中会话的标识；无会话时为 null。 */
    private var runningId: String? = null

    /** 清除期间不允许重排或投递已经在队列中的回调。 */
    private var clearing = false
    private var generation = 0L

    /** 是否已从存储恢复过运行态。 */
    private var restored = false

    /** 最近一次结算的会话标识；用于重复提交结束时返回同一段。 */
    private var lastSettledId: String? = null

    private val sessions: List<FocusSession> get() = store.sessions.value

    /** 操作成功只表示快照已更新。持久化进度和待重试操作由存储层独占。 */
    val storageState get() = store.storageState

    fun retryStorage() = store.retry()

    /** 写入信号：快照每次变化（加载、开始、暂停、结算、清除）自增一次。 */
    override val version: Flow<Int> =
        store.sessions.map { Unit }.scan(0) { count, _ -> count + 1 }

    /** 今日摘要流；首次加载完成、开始/暂停/结束与跨日时自动更新。 */
    fun observeTodaySummary(today: LocalDate): Flow<FocusTodaySummary> =
        store.sessions.map { summaryOf(today) }

    /** 指定日期的会话流，按开始时间升序。 */
    fun observeSessionsOn(date: LocalDate): Flow<List<FocusSession>> =
        store.sessions.map { all -> all.filter { it.date == date }.sortedBy { it.startedAt } }

    /**
     * 指定日期所在周的统计流。
     *
     * 周从周一开始（[FocusWeek.FIRST_DAY_OF_WEEK]）；会话按开始日整段归属，
     * 跨午夜会话不会被拆到相邻周。
     */
    fun observeWeekSummary(date: LocalDate): Flow<FocusWeekSummary> =
        store.sessions.map { all -> FocusWeeklyStats.summarize(all, date) }

    /** 指定日期所在周的统计，只读。 */
    override fun weekSummary(date: LocalDate): FocusWeekSummary =
        FocusWeeklyStats.summarize(sessions, date)

    /** 与日、周统计共用当前快照，不另存月合计。 */
    fun monthSummary(month: YearMonth): FocusMonthSummary =
        FocusMonthlyStats.summarize(sessions, month)

    /** 闭区间内的会话，按开始时间升序；只读。 */
    override fun sessionsIn(from: LocalDate, to: LocalDate): List<FocusSession> =
        sessions.filter { it.date >= from && it.date <= to }.sortedBy { it.startedAt }

    /**
     * 有会话记录的日期，按日期倒序。
     *
     * 历史回看用它列出可选的日期，不提供「今天」这类隐式参数。
     */
    override fun sessionDates(): List<LocalDate> =
        sessions.map { it.date }.distinct().sortedDescending()

    /** 有会话记录的日期流，按日期倒序。 */
    fun observeSessionDates(): Flow<List<LocalDate>> =
        store.sessions.map { all ->
            all.map { it.date }.distinct().sortedDescending()
        }

    /** 等待当前加载尝试结束，并在加载成功时恢复运行态。 */
    suspend fun awaitLoaded() {
        store.awaitLoaded()
        ensureRestored()
    }

    /**
     * 由应用前台生命周期收集。启动或回到前台时立即检查，运行中每秒检查一次。
     *
     * 首次加载（含重试）完成后才恢复计时。快照与加载状态分别发出信号，
     * 仅在运行会话变化时重启检查，周期落盘不会重启计时。
     */
    suspend fun runForegroundTimer() {
        combine(store.sessions, store.storageState) { _, _ -> activeSessionId() }
            .distinctUntilChanged()
            .collectLatest { id ->
                if (id == null) return@collectLatest
                while (true) {
                    checkpoint(CHECKPOINT_SECONDS, id)
                    delay(CHECK_INTERVAL_MILLIS)
                }
            }
    }

    @Synchronized
    private fun activeSessionId(): String? {
        ensureRestored()
        return currentSession()?.takeUnless { it.paused }?.id
    }

    /** 离开前台时核对到点或保存已完成的整秒，缩小进程被回收时的丢失窗口。 */
    fun flush() = checkpoint(1)

    @Synchronized
    private fun checkpoint(minSeconds: Long, sessionId: String? = null) {
        ensureRestored()
        val running = currentSession(sessionId) ?: return
        if (running.paused) return

        val live = liveDuration(running)
        val updated = settleOrComplete(running, live)
        if (updated.status == FocusStatus.COMPLETED) return
        if (live.seconds < minSeconds || updated.activeSeconds == running.activeSeconds) return

        // 只推进已提交存储的整秒，保留小数部分，避免多次切后台累积计时误差。
        store.save(updated.copy(
            runningSinceNanos = running.runningSinceNanos?.plus(live.seconds * NANOS_PER_SECOND),
        ))
    }

    @Synchronized
    override fun todaySummary(): FocusTodaySummary = summaryOf(clock.today())

    @Synchronized
    override fun sessionsOn(date: LocalDate): List<FocusSession> =
        sessions.filter { it.date == date }.sortedBy { it.startedAt }

    override fun start(presetSeconds: Int): WriteResult<FocusSession> = startSession(presetSeconds)

    fun startFree(): WriteResult<FocusSession> = startSession(null)

    @Synchronized
    private fun startSession(targetSeconds: Int?): WriteResult<FocusSession> {
        if (clearing || !store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        ensureRestored()
        // 已有会话时重复开始返回同一段，便于安全重试。
        currentSession()?.let { return WriteResult.Ok(it) }
        if (targetSeconds != null && targetSeconds <= 0) return WriteResult.Error(Reason.INVALID_DURATION)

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
            targetSeconds = targetSeconds,
            runningSinceNanos = timer.nowNanos(),
            bootCount = timer.bootCount(),
        )
        runningId = session.id
        lastSettledId = null
        store.save(session)
        replaceAlarm(session)
        return WriteResult.Ok(session)
    }

    override fun pause(): WriteResult<Unit> = pause(null)

    @Synchronized
    fun pause(sessionId: String?): WriteResult<Unit> {
        ensureRestored()
        val session = currentSession(sessionId)
            ?: return WriteResult.Error(Reason.NO_RUNNING_SESSION)
        if (session.paused) return WriteResult.Ok(Unit)

        val settled = settleOrComplete(session)
        if (settled.status == FocusStatus.COMPLETED) return WriteResult.Ok(Unit)
        store.save(settled.copy(paused = true, runningSinceNanos = null, bootCount = null))
        replaceAlarm(null)
        return WriteResult.Ok(Unit)
    }

    override fun resume(): WriteResult<Unit> = resume(null)

    @Synchronized
    fun resume(sessionId: String?): WriteResult<Unit> {
        ensureRestored()
        val session = currentSession(sessionId)
            ?: return WriteResult.Error(Reason.NO_RUNNING_SESSION)
        if (!session.paused) return WriteResult.Ok(Unit)
        val resumed = session.copy(
            paused = false,
            runningSinceNanos = timer.nowNanos(),
            bootCount = timer.bootCount(),
        )
        store.save(resumed)
        replaceAlarm(resumed)
        return WriteResult.Ok(Unit)
    }

    override fun finish(): WriteResult<FocusSession> = finish(null)

    @Synchronized
    fun finish(sessionId: String?): WriteResult<FocusSession> {
        ensureRestored()
        val running = currentSession(sessionId) ?: return lastCompleted(sessionId)
        return WriteResult.Ok(settleOrComplete(running, finish = true))
    }

    /** 核对本段进度。到点或手动结束时在同一把锁内完成结算，避免恢复时旧操作抢先取消。 */
    private fun settleOrComplete(
        session: FocusSession,
        live: Duration = liveDuration(session),
        finish: Boolean = false,
    ): FocusSession {
        val active = elapsedSeconds(session, live.seconds)
        val reachedTarget = !session.paused && active == session.targetSeconds
        if (!finish && !reachedTarget) return session.copy(activeSeconds = active)

        // 锁屏或调度延迟只推迟检查。减去本次运行段超出的时间，保留此前的暂停间隔。
        val overdue = if (reachedTarget) {
            live.minusSeconds((active - session.activeSeconds).toLong())
        } else {
            Duration.ZERO
        }
        val settled = session.copy(
            activeSeconds = active,
            endedAt = clock.now().minus(overdue),
            status = FocusStatus.COMPLETED,
            paused = false,
            runningSinceNanos = null,
            bootCount = null,
        )
        runningId = null
        lastSettledId = settled.id
        replaceAlarm(null)
        if (reachedTarget && !clearing) {
            val epoch = generation
            store.saveCompletion(settled) {
                synchronized(this) {
                    if (!clearing && generation == epoch && sessions.any { it == settled }) {
                        reminder.post()
                    }
                }
            }
        } else {
            store.save(settled)
        }
        return settled
    }

    override fun cancel(): WriteResult<Unit> = cancel(null)

    @Synchronized
    fun cancel(sessionId: String?): WriteResult<Unit> {
        ensureRestored()
        val running = currentSession(sessionId) ?: return WriteResult.Ok(Unit)

        val settled = settleOrComplete(running)
        if (settled.status == FocusStatus.COMPLETED) return WriteResult.Ok(Unit)
        val cancelled = settled.copy(
            endedAt = clock.now(),
            status = FocusStatus.CANCELLED,
            paused = false,
            runningSinceNanos = null,
            bootCount = null,
        )
        runningId = null
        lastSettledId = null
        store.save(cancelled)
        replaceAlarm(null)
        return WriteResult.Ok(Unit)
    }

    /**
     * 更正一段已结束的会话。
     *
     * 只开放归属日与累计时长两项：
     * - 改归属日时整段会话平移到该日期，开始钟点保持不变，
     *   因此「归属日 = 开始时刻所在的本地日期」仍然成立。
     * - 改累计时长时，结束时刻按「开始 + 新时长」重算；暂停时间不单独还原。
     *
     * 运行中与已取消的会话不能更正：前者由计时流程持有，后者本就不计入合计。
     */
    @Synchronized
    override fun updateSession(edit: FocusSessionEdit): WriteResult<FocusSession> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        ensureRestored()
        val existing = sessions.firstOrNull { it.id == edit.id }
            ?: return WriteResult.Error(Reason.SESSION_NOT_FOUND)
        if (existing.status == FocusStatus.RUNNING) {
            return WriteResult.Error(Reason.SESSION_RUNNING)
        }
        if (existing.status == FocusStatus.CANCELLED) {
            return WriteResult.Error(Reason.SESSION_NOT_EDITABLE)
        }
        if (edit.activeSeconds <= 0) {
            return WriteResult.Error(Reason.INVALID_DURATION)
        }
        if (edit.date > clock.today()) {
            return WriteResult.Error(Reason.FUTURE_SESSION)
        }
        // 换日期时按天数平移整段会话，保持开始钟点与墙钟跨度不变。
        val shiftDays = ChronoUnit.DAYS.between(existing.date, edit.date)
        val offset = ZoneOffset.ofTotalSeconds(existing.offsetMinutes * 60)
        val startedAt = LocalDateTime.ofInstant(existing.startedAt, offset)
            .plusDays(shiftDays)
            .toInstant(offset)
        // 时长没改时保留原来的墙钟跨度（其中可能含暂停）；
        // 改了时长就以「开始 + 新时长」为准，暂停时间不单独还原。
        val endedAt = if (edit.activeSeconds == existing.activeSeconds) {
            existing.endedAt?.let {
                LocalDateTime.ofInstant(it, offset).plusDays(shiftDays).toInstant(offset)
            }
        } else {
            startedAt.plusSeconds(edit.activeSeconds.toLong())
        }
        val updated = existing.copy(
            date = edit.date,
            startedAt = startedAt,
            endedAt = endedAt,
            activeSeconds = edit.activeSeconds,
        )
        store.save(updated)
        return WriteResult.Ok(updated)
    }

    /**
     * 删除一段会话。
     *
     * 删除不存在的会话幂等成功，便于重复点击安全重试。
     * 运行中的会话不能删除：先结束或取消它，再删记录。
     */
    @Synchronized
    override fun deleteSession(id: String): WriteResult<Unit> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        ensureRestored()
        val existing = sessions.firstOrNull { it.id == id }
            ?: return WriteResult.Ok(Unit)
        if (existing.status == FocusStatus.RUNNING) {
            return WriteResult.Error(Reason.SESSION_RUNNING)
        }
        store.delete(id)
        // 刚结算完就被删掉时，不要再让「重复结束」返回它。
        if (lastSettledId == id) lastSettledId = null
        return WriteResult.Ok(Unit)
    }

    /** 回到「无记录、无运行中会话」状态。 */
    @Synchronized
    override fun onDataCleared() {
        generation++
        reminder.clear()
        runningId = null
        lastSettledId = null
        restored = true
        store.clear()
    }

    /** 在全局清除事务前撤销提醒。调用方已由清除互斥锁串行化。 */
    suspend fun whileClearingData(clear: suspend () -> Unit) {
        val epoch = synchronized(this) {
            clearing = true
            generation++
            reminder.replace(null)
            generation
        }
        try {
            clear()
            // 无界面注册复位钩子时也要清空队列和已发出的通知。
            synchronized(this) { if (generation == epoch) onDataCleared() }
            store.awaitPendingWrites()
        } finally {
            synchronized(this) {
                clearing = false
                refreshReminder()
            }
        }
    }

    private fun replaceAlarm(session: FocusSession?) {
        if (!clearing) reminder.replace(session?.deadline())
    }

    /** 回到前台、权限或系统设置变化时核对。已过期的目标不交给系统再次唤醒。 */
    @Synchronized
    fun refreshReminder() {
        if (clearing || !store.isLoaded) return
        ensureRestored()
        currentSession()?.takeUnless { it.paused }?.let { settleOrComplete(it) }
        replaceAlarm(currentSession())
    }

    /** 必须先校验广播，再恢复，避免旧广播触发另一段会话的结算。 */
    @Synchronized
    private fun receive(expected: FocusDeadline) {
        if (clearing || !store.isLoaded) return
        val candidate = if (restored) currentSession() else latestRunning()
        if (candidate?.deadline() != expected) return
        ensureRestored()
        val running = currentSession() ?: return
        if (running.deadline() != expected) return
        if (timer.nowNanos() < expected.elapsedNanos) {
            replaceAlarm(running)
            return
        }
        settleOrComplete(running)
    }

    /** 广播在限定时间内等待异步写入与提交回调。读取失败不能解释为无会话。 */
    suspend fun reconcile(expected: FocusDeadline? = null): Boolean {
        if (storageState.value == FocusStorageState.LOAD_FAILED) store.retry()
        store.awaitLoaded()
        if (!store.isLoaded) return false
        if (expected == null) refreshReminder() else receive(expected)
        store.awaitPendingWrites()
        if (storageState.value == FocusStorageState.SAVE_FAILED) {
            store.retry()
            store.awaitPendingWrites()
        }
        return storageState.value == FocusStorageState.SAVED
    }

    private fun latestRunning() = sessions.filter { it.status == FocusStatus.RUNNING }
        .maxByOrNull { it.startedAt }

    @Synchronized
    private fun ensureRestored() {
        if (restored || !store.isLoaded) return
        restored = true
        val running = latestRunning() ?: return
        runningId = running.id
        if (running.paused) {
            replaceAlarm(null)
            return
        }
        val anchor = running.runningSinceNanos
        if (running.bootCount == null || running.bootCount != timer.bootCount() ||
            anchor == null || anchor < 0 || anchor > timer.nowNanos()
        ) {
            store.save(running.copy(paused = true, runningSinceNanos = null, bootCount = null))
            replaceAlarm(null)
            return
        }
        if (settleOrComplete(running).status == FocusStatus.RUNNING) replaceAlarm(running)
    }

    @Synchronized
    private fun summaryOf(today: LocalDate): FocusTodaySummary {
        ensureRestored()
        val all = sessions
        val completed = all.filter { it.date == today && it.status == FocusStatus.COMPLETED }
        val running = currentSession()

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
                    elapsedSeconds = elapsedSeconds(it, liveDuration(it).seconds),
                    state = if (it.paused) RunningState.PAUSED else RunningState.RUNNING,
                    targetSeconds = it.targetSeconds,
                )
            },
            carryOver = carryOver,
        )
    }

    private fun elapsedSeconds(session: FocusSession, live: Long): Int =
        (session.activeSeconds + live).coerceAtMost((session.targetSeconds ?: Int.MAX_VALUE).toLong()).toInt()

    private fun liveDuration(session: FocusSession): Duration =
        session.runningSinceNanos?.takeUnless { session.paused }
            ?.let { timer.elapsedSince(it).coerceAtLeast(Duration.ZERO) } ?: Duration.ZERO

    private fun currentSession(expectedId: String? = null): FocusSession? =
        runningId?.takeIf { expectedId == null || it == expectedId }?.let { id ->
            sessions.firstOrNull { it.id == id && it.status == FocusStatus.RUNNING }
        }

    /** 重复提交结束时只返回刚结算的那一段，不二次累加。 */
    private fun lastCompleted(expectedId: String?): WriteResult<FocusSession> {
        // 冷启动后只接受指明 id 的重试，不猜测历史最后一条。新会话不可被旧请求影响。
        val id = lastSettledId ?: expectedId?.takeIf { runningId == null }
            ?: return WriteResult.Error(Reason.NO_RUNNING_SESSION)
        if (expectedId != null && id != expectedId) return WriteResult.Error(Reason.NO_RUNNING_SESSION)
        val settled = sessions.firstOrNull {
            it.id == id && it.status == FocusStatus.COMPLETED
        } ?: return WriteResult.Error(Reason.NO_RUNNING_SESSION)
        return WriteResult.Ok(settled)
    }

    private companion object {
        const val NANOS_PER_SECOND = 1_000_000_000L
        const val CHECKPOINT_SECONDS = 30L
        const val CHECK_INTERVAL_MILLIS = 1_000L
    }
}
