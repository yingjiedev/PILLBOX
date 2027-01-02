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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.launch

/** 手动补记与更正表单共用的整分钟范围，先校验再换算为秒。 */
val MANUAL_FOCUS_MINUTES = 1..(24 * 60)

/**
 * 专注模块实现。
 *
 * 计时用单调时钟推进；前台检查到点结算并定期落库。
 * 同次开机内从倒计时截止点恢复，设备重启后暂停。
 *
 * 界面用 [observeTodaySummary] / [observeSessionsOn] 订阅快照，
 * 运行中的秒数由调用方按需刷新 [todaySummary] 取得。
 */
class FocusService(
    private val clock: Clock,
    private val store: FocusStore,
    private val timer: MonotonicTimer = SystemMonotonicTimer(),
    private val bootCount: Int? = null,
    private val alerts: FocusAlerts? = null,
    val breaks: BreakService? = null,
) : FocusModule, DataClearTarget {

    /** 运行中会话的标识；无会话时为 null。 */
    private var runningId: String? = null

    /** 本次运行段的单调起点；暂停期间为 null。 */
    private var runningSinceNanos: Long? = null

    /** 是否已从存储恢复过运行态。 */
    private var restored = false

    /** 最近一次结算的会话标识；用于重复提交结束时返回同一段。 */
    private var lastSettledId: String? = null

    // 同一进程内晚到的表单回调不能重建刚删除的记录。只保留请求标识，清除数据时一并丢弃。
    private val deletedManualIds = mutableSetOf<String>()

    private val sessions: List<FocusSession> get() = store.sessions.value

    /** 操作成功只表示快照已更新。持久化进度和待重试操作由存储层独占。 */
    val storageState get() = store.storageState

    fun retryStorage() = store.retry()

    /** 写入信号：快照每次变化（加载、开始、暂停、结算、清除）自增一次。 */
    override val version: Flow<Int> =
        store.sessions.map { Unit }.scan(0) { count, _ -> count + 1 }

    /** 今日摘要流；首次加载完成、开始/暂停/结束与跨日时自动更新。 */
    fun observeTodaySummary(today: LocalDate): Flow<FocusTodaySummary> =
        store.sessions.map { summaryOf(it, today) }

    /** 指定日期的会话流，按计时开始或手动补记提交的时点升序排列。 */
    fun observeSessionsOn(date: LocalDate): Flow<List<FocusSession>> =
        store.sessions.map { all -> all.filter { it.date == date }.sortedBy { it.startedAt } }

    /**
     * 指定日期所在周的统计流。
     *
     * 周从周一开始（[FocusWeek.FIRST_DAY_OF_WEEK]）。计时按开始日整段归属，
     * 手动补记按用户指定日期归属。
     */
    fun observeWeekSummary(date: LocalDate): Flow<FocusWeekSummary> =
        store.sessions.map { all -> FocusWeeklyStats.summarize(all, date) }

    /** 指定日期所在周的统计，只读。 */
    override fun weekSummary(date: LocalDate): FocusWeekSummary =
        FocusWeeklyStats.summarize(sessions, date)

    /** null 选全部，空串选无标签（包括已删除的标签）。今日进度和计时始终使用完整记录。 */
    fun reviewSessions(tags: List<FocusTag>, filter: String?): List<FocusSession> {
        if (filter == null) return sessions
        val known = tags.mapTo(hashSetOf()) { it.id }
        return sessions.filter { it.tagId?.takeIf(known::contains).orEmpty() == filter }
    }

    /** 与日、周统计共用当前快照，不另存月合计。 */
    fun monthSummary(month: YearMonth): FocusMonthSummary =
        FocusMonthlyStats.summarize(sessions, month)

    /** 闭区间内的会话，按计时开始或手动补记提交的时点升序排列。 */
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
    suspend fun runForegroundTimer() = coroutineScope {
        breaks?.let { rest ->
            launch {
                store.storageState.first { store.isLoaded }
                ensureRestored()
                rest.runForegroundTimer()
            }
        }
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

    /** 前台恢复、权限变化和系统重排共用。核对到点后才允许再次排期。 */
    @Synchronized
    fun refreshAlert() {
        ensureRestored()
        if (!store.isLoaded) return
        val session = currentSession()
        if (session == null || session.paused || session.deadlineNanos == null) {
            alerts?.cancel()
            breaks?.refreshAlert()
            return
        }
        if (settleOrComplete(session).status == FocusStatus.RUNNING) {
            alerts?.schedule(session.id, session.deadlineNanos)
        }
    }

    @Synchronized
    fun onBreakAlarm(focusId: String, deadlineNanos: Long) {
        ensureRestored()
        if (!store.isLoaded || storageState.value == FocusStorageState.CLEAR_FAILED) return
        breaks?.onAlarm(focusId, deadlineNanos)
    }

    @Synchronized
    fun onAlarm(sessionId: String, deadlineNanos: Long) {
        ensureRestored()
        val session = currentSession(sessionId) ?: return
        if (session.paused || session.deadlineNanos != deadlineNanos) return
        refreshAlert()
    }

    @Synchronized
    private fun activeSessionId(): String? {
        ensureRestored()
        return currentSession()?.takeUnless { it.paused }?.id
    }

    /** 离开前台时核对到点或保存已完成的整秒，缩小进程被回收时的丢失窗口。 */
    fun flush() {
        checkpoint(1)
        if (store.isLoaded) breaks?.flush()
    }

    @Synchronized
    private fun checkpoint(minSeconds: Long, sessionId: String? = null) {
        ensureRestored()
        val running = currentSession(sessionId) ?: return
        if (running.paused) return

        val live = liveDuration()
        val updated = settleOrComplete(running, live)
        if (updated.status == FocusStatus.COMPLETED) return
        if (live.seconds < minSeconds || updated.activeSeconds == running.activeSeconds) return

        // 只推进已提交存储的整秒，保留小数部分，避免多次切后台累积计时误差。
        runningSinceNanos = runningSinceNanos?.plus(live.seconds * NANOS_PER_SECOND)
        store.save(updated)
    }

    @Synchronized
    override fun todaySummary(): FocusTodaySummary = summaryOf(sessions, clock.today())

    @Synchronized
    override fun sessionsOn(date: LocalDate): List<FocusSession> =
        sessions.filter { it.date == date }.sortedBy { it.startedAt }

    /**
     * 手动补记已完成的专注。打开表单时生成一次 [requestId]，重复提交沿用同一个标识。
     * 已接收的写入由 [retryStorage] 重试落库。补记不恢复、结算或改动正在计时的会话。
     */
    fun addManual(requestId: String, date: LocalDate, minutes: Int): WriteResult<FocusSession> =
        addManual(requestId, date, minutes, null)

    @Synchronized
    fun addManual(requestId: String, date: LocalDate, minutes: Int, tagId: String?): WriteResult<FocusSession> {
        if (!store.isLoaded || storageState.value == FocusStorageState.CLEAR_FAILED || requestId.isBlank()) {
            return WriteResult.Error(Reason.WRITE_FAILED)
        }
        if (minutes !in MANUAL_FOCUS_MINUTES) return WriteResult.Error(Reason.INVALID_DURATION)
        val seconds = minutes * 60
        if (requestId in deletedManualIds) return WriteResult.Error(Reason.SESSION_NOT_FOUND)
        sessions.firstOrNull { it.id == requestId }?.let { prior ->
            // 已保存的原请求即使在切换时区后重试，也不重算归属日或覆盖后续更正。
            val sameRequest = prior.manual && prior.status == FocusStatus.COMPLETED &&
                prior.date == date && prior.activeSeconds == seconds && prior.tagId == tagId
            return if (sameRequest) WriteResult.Ok(prior) else WriteResult.Error(Reason.WRITE_FAILED)
        }
        val submitted = clock.now().atZone(clock.zone())
        if (date > submitted.toLocalDate()) return WriteResult.Error(Reason.FUTURE_SESSION)
        val entry = FocusSession(
            id = requestId,
            date = date,
            startedAt = submitted.toInstant(),
            offsetMinutes = submitted.offset.totalSeconds / 60,
            activeSeconds = seconds,
            status = FocusStatus.COMPLETED,
            manual = true,
            tagId = tagId,
        )
        store.save(entry)
        return WriteResult.Ok(entry)
    }

    override fun start(presetSeconds: Int): WriteResult<FocusSession> = start(presetSeconds, null)

    fun start(presetSeconds: Int, tagId: String?): WriteResult<FocusSession> = startSession(presetSeconds, tagId)

    fun startFree(): WriteResult<FocusSession> = startFree(null)

    fun startFree(tagId: String?): WriteResult<FocusSession> = startSession(null, tagId)

    @Synchronized
    private fun startSession(targetSeconds: Int?, tagId: String?): WriteResult<FocusSession> {
        ensureRestored()
        // 已有会话时重复开始返回同一段，便于安全重试。
        currentSession()?.let { return WriteResult.Ok(it) }
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        if (targetSeconds != null && targetSeconds <= 0) return WriteResult.Error(Reason.INVALID_DURATION)
        if (breaks?.prepareForFocus() == false) {
            return WriteResult.Error(if (breaks.saveFailed.value) Reason.WRITE_FAILED else Reason.SESSION_RUNNING)
        }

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
            tagId = tagId,
        )
        runningId = session.id
        lastSettledId = null
        return WriteResult.Ok(beginSegment(session))
    }

    private fun beginSegment(session: FocusSession): FocusSession {
        val now = timer.nowNanos()
        runningSinceNanos = now
        val deadline = session.targetSeconds?.let { now + (it - session.activeSeconds) * NANOS_PER_SECOND }
        val running = session.copy(paused = false, bootCount = bootCount, deadlineNanos = deadline)
        store.save(running)
        if (deadline != null) alerts?.schedule(session.id, deadline)
        return running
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
        runningSinceNanos = null
        store.save(settled.copy(paused = true, deadlineNanos = null, bootCount = null))
        alerts?.cancel()
        return WriteResult.Ok(Unit)
    }

    override fun resume(): WriteResult<Unit> = resume(null)

    @Synchronized
    fun resume(sessionId: String?): WriteResult<Unit> {
        ensureRestored()
        val session = currentSession(sessionId)
            ?: return WriteResult.Error(Reason.NO_RUNNING_SESSION)
        if (!session.paused) {
            // 已在运行：只补齐单调起点，不重复落库。
            if (runningSinceNanos == null) runningSinceNanos = timer.nowNanos()
            return WriteResult.Ok(Unit)
        }

        beginSegment(session)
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
        live: Duration = liveDuration(),
        finish: Boolean = false,
    ): FocusSession {
        val active = elapsedSeconds(session, live.seconds)
        val reachedTarget = active == session.targetSeconds
        if (!finish && !reachedTarget) return session.copy(activeSeconds = active)

        // 锁屏或调度延迟只推迟检查。减去本次运行段超出的时间，保留此前的暂停和进程退出间隔。
        val overdue = if (reachedTarget) {
            live.minusSeconds((active - session.activeSeconds).toLong())
        } else {
            Duration.ZERO
        }
        val settled = session.copy(
            activeSeconds = active,
            endedAt = clock.now().minus(overdue),
            status = FocusStatus.COMPLETED,
            deadlineNanos = null,
            bootCount = null,
            paused = false,
        )
        runningId = null
        runningSinceNanos = null
        lastSettledId = settled.id
        store.save(settled)
        alerts?.cancel()
        if (reachedTarget) {
            breaks?.offer(settled)
            alerts?.notifyCompletion(session.id)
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
            deadlineNanos = null,
            bootCount = null,
            paused = false,
        )
        runningId = null
        runningSinceNanos = null
        lastSettledId = null
        store.save(cancelled)
        alerts?.cancel()
        return WriteResult.Ok(Unit)
    }

    /**
     * 更正一段已结束的会话。
     *
     * - 计时会话改归属日时整段平移到该日期，开始钟点保持不变，
     *   因此「归属日 = 开始时刻所在的本地日期」仍然成立。
     * - 计时会话改累计时长时，结束时刻按「开始 + 新时长」重算，暂停时间不单独还原。
     * - 手动补记不含起止钟点，时长以整分钟为单位。
     * - 只有明确更改标签时才替换或清空原标签。
     *
     * 运行中与已取消的会话不能更正：前者由计时流程持有，后者本就不计入合计。
     */
    @Synchronized
    override fun updateSession(edit: FocusSessionEdit): WriteResult<FocusSession> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        val existing = sessions.firstOrNull { it.id == edit.id }
            ?: return WriteResult.Error(Reason.SESSION_NOT_FOUND)
        if (!existing.manual) ensureRestored()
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
        val tagId = if (edit.changeTag) edit.tagId else existing.tagId
        if (existing.manual) {
            if (edit.activeSeconds % 60 != 0 || edit.activeSeconds / 60 !in MANUAL_FOCUS_MINUTES) {
                return WriteResult.Error(Reason.INVALID_DURATION)
            }
            if (storageState.value == FocusStorageState.CLEAR_FAILED) return WriteResult.Error(Reason.WRITE_FAILED)
            val updated = existing.copy(date = edit.date, activeSeconds = edit.activeSeconds, tagId = tagId)
            if (updated != existing) store.save(updated)
            return WriteResult.Ok(updated)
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
            tagId = tagId,
        )
        if (updated != existing) store.save(updated)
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
        val existing = sessions.firstOrNull { it.id == id }
            ?: return WriteResult.Ok(Unit)
        if (!existing.manual) ensureRestored()
        if (existing.status == FocusStatus.RUNNING) {
            return WriteResult.Error(Reason.SESSION_RUNNING)
        }
        if (existing.manual && storageState.value == FocusStorageState.CLEAR_FAILED) {
            return WriteResult.Error(Reason.WRITE_FAILED)
        }
        store.delete(id)
        breaks?.removeSource(id)
        if (existing.manual) deletedManualIds += id
        // 刚结算完就被删掉时，不要再让「重复结束」返回它。
        if (lastSettledId == id) lastSettledId = null
        return WriteResult.Ok(Unit)
    }

    /** 回到「无记录、无运行中会话」状态。 */
    @Synchronized
    override fun onDataCleared() {
        runningId = null
        runningSinceNanos = null
        lastSettledId = null
        restored = true
        deletedManualIds.clear()
        try {
            breaks?.onDataCleared()
        } finally {
            try {
                alerts?.reset()
            } finally {
                // 平台撤回失败也不能跳过清除屏障，否则在途写入可能恢复已删除的会话。
                store.clear()
            }
        }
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
        breaks?.reconcile(sessions)
        if (running == null || running.paused) return
        if (running.bootCount != null && running.bootCount != bootCount) {
            store.save(running.copy(paused = true, deadlineNanos = null, bootCount = null))
            alerts?.cancel()
            return
        }
        if (bootCount != null && running.deadlineNanos != null && running.targetSeconds != null) {
            // 检查点已经计入 activeSeconds，恢复时只补剩余的运行段。
            runningSinceNanos = running.deadlineNanos - (running.targetSeconds - running.activeSeconds) * NANOS_PER_SECOND
        } else if (bootCount != null && running.bootCount == null) {
            // 旧库只保留活跃秒数，不能从墙钟推算进程退出期间的时长。
            beginSegment(running)
        } else {
            runningSinceNanos = timer.nowNanos()
        }
    }

    @Synchronized
    private fun summaryOf(all: List<FocusSession>, today: LocalDate): FocusTodaySummary {
        ensureRestored()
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
                    elapsedSeconds = elapsedSeconds(it, liveDuration().seconds),
                    state = if (it.paused) RunningState.PAUSED else RunningState.RUNNING,
                    targetSeconds = it.targetSeconds,
                    tagId = it.tagId,
                )
            },
            carryOver = carryOver,
        )
    }

    private fun elapsedSeconds(session: FocusSession, live: Long): Int =
        (session.activeSeconds + live).coerceAtMost((session.targetSeconds ?: Int.MAX_VALUE).toLong()).toInt()

    private fun liveDuration(): Duration =
        runningSinceNanos?.let { timer.elapsedSince(it).coerceAtLeast(Duration.ZERO) } ?: Duration.ZERO

    private fun currentSession(expectedId: String? = null): FocusSession? =
        runningId?.takeIf { expectedId == null || it == expectedId }?.let { id ->
            sessions.firstOrNull { it.id == id && it.status == FocusStatus.RUNNING }
        }

    /** 重复提交结束时只返回刚结算的那一段，不二次累加。 */
    private fun lastCompleted(expectedId: String?): WriteResult<FocusSession> {
        val id = lastSettledId?.takeIf { expectedId == null || it == expectedId }
            ?: return WriteResult.Error(Reason.NO_RUNNING_SESSION)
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
