package com.pillbox.core.model.focus

import com.pillbox.core.model.clock.MonotonicTimer
import com.pillbox.core.model.clock.SystemMonotonicTimer
import com.pillbox.core.model.store.DataClearTarget
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

enum class BreakPhase { CHOICE, RUNNING, PAUSED, COMPLETED }

data class BreakState(
    val focusId: String,
    val focusSeconds: Int,
    val phase: BreakPhase,
    val minutes: Int = 5,
    val remainingSeconds: Int = minutes * 60,
    val deadlineNanos: Long? = null,
)

private const val SECOND = 1_000_000_000L

/** 仅保存最后一次番茄的休息进度。phase 为空表示已处理，重放同一完成事件不再弹出。 */
data class BreakRecord(
    val focusId: String,
    val focusSeconds: Int,
    val phase: BreakPhase?,
    val minutes: Int = 5,
    val remainingNanos: Long = minutes * 60L * SECOND,
    val deadlineNanos: Long? = null,
    val bootCount: Int? = null,
) {
    init {
        require(focusId.isNotBlank() && focusSeconds > 0)
        require(minutes == 5 || minutes == 15)
        require(remainingNanos in 0L..(minutes * 60L * SECOND))
        require((phase == BreakPhase.RUNNING) == (deadlineNanos != null))
        require(bootCount == null || phase == BreakPhase.RUNNING && bootCount >= 0)
        require((phase == BreakPhase.COMPLETED) == (remainingNanos == 0L))
        if (deadlineNanos != null) require(deadlineNanos >= remainingNanos)
    }

    override fun toString(): String = "BreakRecord(…)"
}

interface BreakStore {
    fun load(): BreakRecord?
    fun save(record: BreakRecord?): Boolean
}

class InMemoryBreakStore(private var record: BreakRecord? = null) : BreakStore {
    override fun load(): BreakRecord? = record
    override fun save(record: BreakRecord?): Boolean {
        this.record = record
        return true
    }
}

/** 只操作休息的闹钟和通知。平台须使用独立的 PendingIntent 和通知标识。 */
interface BreakAlerts {
    fun schedule(focusId: String, deadlineNanos: Long)
    fun cancel()
    fun notifyCompletion(focusId: String)
    fun reset() = cancel()
}

/** 不写专注记录，不依赖日历和墙钟。所有入口共用一把锁，先保存完成状态，再通知。 */
class BreakService(
    private val store: BreakStore = InMemoryBreakStore(),
    private val timer: MonotonicTimer = SystemMonotonicTimer(),
    private val bootCount: Int? = null,
    private val alerts: BreakAlerts? = null,
) : DataClearTarget {
    private var saved = store.load()
    private val current = MutableStateFlow<BreakState?>(null)
    val state: StateFlow<BreakState?> = current.asStateFlow()
    private val failed = MutableStateFlow(false)
    val saveFailed: StateFlow<Boolean> = failed.asStateFlow()

    init {
        val record = saved
        if (record?.phase == BreakPhase.RUNNING && !sameBoot(record)) {
            // 不用墙钟补计关机间隔。即使保存失败，旧开机的截止点也不能再生效。
            saved = record.copy(phase = BreakPhase.PAUSED, bootCount = null, deadlineNanos = null)
            failed.value = !store.save(saved)
            alerts?.cancel()
        }
        publish()
    }

    /** 首次读取可信的专注历史后核对来源，避免已清除、删除或回滚的记录留下孤立闹钟。 */
    @Synchronized
    internal fun reconcile(sessions: List<FocusSession>) {
        val record = saved ?: return
        if (sessions.any { it.status == FocusStatus.RUNNING } ||
            sessions.none {
                it.id == record.focusId && it.status == FocusStatus.COMPLETED &&
                    it.targetSeconds == record.focusSeconds && it.endedAt != null && !it.manual
            }
        ) {
            clearRecord()
        } else {
            refreshAlert()
        }
    }

    @Synchronized
    fun offer(session: FocusSession): Boolean {
        if (session.manual || session.status != FocusStatus.COMPLETED ||
            session.endedAt == null || session.targetSeconds != session.activeSeconds || session.activeSeconds <= 0
        ) return false
        val record = saved
        if (record?.focusId == session.id) return true
        if (record?.phase != null) return false
        // 专注已结算，保存选择面板失败时仍可在本次进程中选择或跳过，操作成功前不排期。
        val choice = BreakRecord(session.id, session.activeSeconds, BreakPhase.CHOICE)
        if (commit(choice)) return true
        saved = choice
        publish()
        return false
    }

    @Synchronized
    fun start(focusId: String, minutes: Int): Boolean {
        if (minutes != 5 && minutes != 15) return false
        val record = matching(focusId) ?: return false
        if (record.phase != BreakPhase.CHOICE) {
            return record.minutes == minutes && record.phase == BreakPhase.RUNNING
        }
        return begin(record.copy(minutes = minutes, remainingNanos = minutes * 60L * SECOND))
    }

    @Synchronized
    fun pause(focusId: String): Boolean {
        val record = matching(focusId) ?: return false
        if (record.phase != BreakPhase.RUNNING) return record.phase == BreakPhase.PAUSED
        val left = remaining(record)
        if (left == 0L) return complete(record)
        val paused = record.copy(phase = BreakPhase.PAUSED, remainingNanos = left, deadlineNanos = null, bootCount = null)
        if (!commit(paused)) return false
        alerts?.cancel()
        return true
    }

    @Synchronized
    fun resume(focusId: String): Boolean {
        val record = matching(focusId) ?: return false
        if (record.phase != BreakPhase.PAUSED) return record.phase == BreakPhase.RUNNING
        return begin(record)
    }

    @Synchronized
    fun skip(focusId: String): Boolean = close(focusId, BreakPhase.CHOICE)

    @Synchronized
    fun dismiss(focusId: String): Boolean = close(focusId, BreakPhase.COMPLETED)

    @Synchronized
    fun cancel(focusId: String): Boolean {
        val record = matching(focusId) ?: return false
        if (record.phase == BreakPhase.RUNNING && remaining(record) == 0L) return complete(record)
        return close(focusId, BreakPhase.RUNNING, BreakPhase.PAUSED)
    }

    @Synchronized
    internal fun prepareForFocus(): Boolean {
        tick()
        val record = saved ?: return true
        return close(record.focusId, BreakPhase.CHOICE, BreakPhase.COMPLETED)
    }

    @Synchronized
    internal fun removeSource(focusId: String) {
        if (matching(focusId) != null) clearRecord()
    }

    @Synchronized
    override fun onDataCleared() {
        clearRecord()
        check(!failed.value) { "休息状态清除失败" }
    }

    private fun clearRecord() {
        saved = null
        current.value = null
        try {
            failed.value = !store.save(null)
        } finally {
            alerts?.reset()
        }
    }

    @Synchronized
    fun onAlarm(focusId: String, deadlineNanos: Long) {
        val record = matching(focusId) ?: return
        if (record.phase == BreakPhase.RUNNING && record.deadlineNanos == deadlineNanos) refreshAlert()
    }

    @Synchronized
    fun refreshAlert() {
        val record = saved ?: return
        if (record.phase != BreakPhase.RUNNING) return
        if (remaining(record) == 0L) complete(record)
        else alerts?.schedule(record.focusId, requireNotNull(record.deadlineNanos))
    }

    /** 每秒更新展示，每 30 秒保存一个重启检查点。恢复同一次开机只看单调截止点。 */
    @Synchronized
    fun tick() = update(flush = false)

    @Synchronized
    fun flush() = update(flush = true)

    suspend fun runForegroundTimer() {
        state.map { it?.takeIf { view -> view.phase == BreakPhase.RUNNING }?.focusId }
            .distinctUntilChanged().collectLatest { id ->
                if (id == null) return@collectLatest
                while (true) {
                    tick()
                    delay(1_000)
                }
            }
    }

    private fun update(flush: Boolean) {
        val record = saved ?: return
        if (record.phase != BreakPhase.RUNNING) return
        val left = remaining(record)
        if (left == 0L) {
            complete(record)
            return
        }
        if (left < record.remainingNanos && (flush || record.remainingNanos - left >= 30 * SECOND)) {
            commit(record.copy(remainingNanos = left))
        }
        publish()
    }

    private fun matching(id: String) = saved?.takeIf { it.focusId == id }

    private fun close(id: String, vararg allowed: BreakPhase): Boolean {
        val record = matching(id) ?: return false
        val phase = record.phase ?: return true
        if (phase !in allowed) return false
        if (!commit(BreakRecord(id, record.focusSeconds, phase = null))) return false
        alerts?.reset()
        return true
    }

    private fun begin(record: BreakRecord): Boolean {
        val now = timer.nowNanos()
        if (now < 0 || now > Long.MAX_VALUE - record.remainingNanos) return false
        val deadline = now + record.remainingNanos
        if (!commit(record.copy(phase = BreakPhase.RUNNING, bootCount = bootCount, deadlineNanos = deadline))) return false
        alerts?.schedule(record.focusId, deadline)
        return true
    }

    private fun complete(record: BreakRecord): Boolean {
        val done = record.copy(phase = BreakPhase.COMPLETED, remainingNanos = 0, deadlineNanos = null, bootCount = null)
        if (!commit(done)) return false
        alerts?.cancel()
        alerts?.notifyCompletion(record.focusId)
        return true
    }

    private fun commit(record: BreakRecord): Boolean {
        failed.value = !store.save(record)
        if (failed.value) return false
        saved = record
        publish()
        return true
    }

    private fun sameBoot(record: BreakRecord): Boolean = bootCount != null && bootCount == record.bootCount &&
        timer.nowNanos() >= requireNotNull(record.deadlineNanos) - record.remainingNanos

    private fun remaining(record: BreakRecord): Long {
        val deadline = record.deadlineNanos ?: return record.remainingNanos
        return (deadline - timer.nowNanos()).coerceIn(0L, record.remainingNanos)
    }

    private fun publish() {
        val record = saved
        current.value = if (record?.phase == null) null else BreakState(
            focusId = record.focusId,
            focusSeconds = record.focusSeconds,
            phase = record.phase,
            minutes = record.minutes,
            remainingSeconds = ((remaining(record) + SECOND - 1) / SECOND).toInt(),
            deadlineNanos = record.deadlineNanos,
        )
    }
}
