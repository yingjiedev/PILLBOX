package com.pillbox.app.reminder

import android.content.Context
import com.pillbox.core.model.clock.Clock
import com.pillbox.core.model.medbox.PillBoard
import com.pillbox.core.model.reminder.RefillDecision
import com.pillbox.core.model.reminder.RefillPlan
import com.pillbox.core.model.reminder.RefillReminder
import com.pillbox.core.model.reminder.RefillSettings
import java.time.Instant
import java.time.LocalTime
import java.util.UUID
import kotlinx.coroutines.CancellationException

/** 数据尚未加载时回调返回 null。已确认没有当前药板时返回 RefillBoard(null, ...)。 */
internal data class RefillBoard(val board: PillBoard?, val nextBoardConfirmed: Boolean, val planEnded: Boolean)

internal interface RefillPlatform {
    fun canNotify(): Boolean
    fun schedule(boardId: String, revision: Long, triggerAt: Instant)
    fun cancelAlarm()
    fun post(): Boolean
    fun cancelNotification()
}

/** 在后台线程串行执行。排期和权限失败仅影响备药提示，不调用每日提醒的启停逻辑。 */
internal class RefillScheduler(
    private val store: RefillStore,
    private val platform: RefillPlatform,
    private val clock: Clock,
    private val source: () -> RefillBoard?,
) {
    constructor(context: Context, clock: Clock, source: () -> RefillBoard?) : this(
        RefillStore(context.noBackupFilesDir), AndroidRefillPlatform(context.applicationContext), clock, source,
    )

    fun read(): Result<RefillSnapshot> = access { store.read() }

    fun canNotify(): Boolean = access { platform.canNotify() }.getOrDefault(false)

    private var clearing = false

    /** 数据库事务失败时仍保留原设置。清除期间拒绝重排和延迟到达的广播。 */
    fun beginClear() = synchronized(lock) {
        cancelAll()
        clearing = true
    }

    fun finishClear(deleted: Boolean) = synchronized(lock) {
        try {
            if (deleted) store.clear()
        } finally {
            clearing = false
        }
    }

    fun update(settings: RefillSettings, expectedBoard: PillBoard? = null): Result<RefillSnapshot> = access {
        if (expectedBoard != null) check(source()?.board == expectedBoard)
        val old = store.read()
        // 清除后即使重新导入同一板，也不能使前一份排期的广播有效。
        val initial = if (old.settings != null) old.state else {
            old.state.copy(revision = UUID.randomUUID().mostSignificantBits ushr 2)
        }
        val pending = old.copy(settings = settings, state = initial)
        if (settings.enabled) {
            apply(old, evaluate(pending))
        } else {
            val state = if (initial.scheduled == null) initial else {
                initial.copy(revision = initial.revision + 1, scheduled = null)
            }
            apply(old, pending.copy(state = state, posted = null))
        }
    }

    /** 开机、系统时间变化、权限变化及药板保存后重排。相同版本复用一个系统闹钟。 */
    fun refresh(): Result<RefillSnapshot> = access {
        val old = store.read()
        if (old.settings == null) old else apply(old, evaluate(old))
    }

    fun decide(boardId: String, revision: Long, decision: RefillDecision): Result<RefillSnapshot> = access {
        val old = store.read()
        val configured = if (old.settings == null) old.copy(settings = DEFAULT_SETTINGS) else old
        val current = plan(configured, checkNotNull(source()), canNotify())
        val state = checkNotNull(current.decide(boardId, revision, decision))
        apply(old, configured.copy(state = state, posted = null))
    }

    /** 广播不携带可直接展示的内容。临近投递时重新读取药板、权限、时区和本地时间。 */
    fun deliver(boardId: String, revision: Long): Result<Boolean> = access {
        val old = store.read()
        val scheduled = old.state.scheduled ?: return@access false
        if (old.state.boardId != boardId || old.state.revision != revision) return@access false
        val current = plan(old, checkNotNull(source()), canNotify())
        val delivered = current.afterDelivery(boardId, revision)
        if (delivered == null) {
            apply(old, old.copy(state = current.state, posted = null))
            return@access false
        }
        if (!platform.post()) {
            // 系统可能在权限检查和 notify 之间撤权。
            apply(old, evaluate(old, allowed = false))
            return@access false
        }
        store.write(old.copy(state = delivered, posted = scheduled))
        platform.cancelAlarm()
        true
    }

    /** 先移除可供广播使用的状态，任何一步失败均可重复清理。 */
    fun clear(): Result<Unit> = access {
        try {
            store.clear()
        } finally {
            cancelAll()
        }
    }

    private fun plan(snapshot: RefillSnapshot, current: RefillBoard, allowed: Boolean): RefillPlan =
        RefillReminder.plan(
            board = current.board,
            settings = checkNotNull(snapshot.settings),
            state = snapshot.state,
            now = clock.now().atZone(clock.zone()),
            nextBoardConfirmed = current.nextBoardConfirmed,
            planEnded = current.planEnded,
            canNotify = allowed,
        )

    private fun evaluate(snapshot: RefillSnapshot, allowed: Boolean = canNotify()): RefillSnapshot {
        val current = checkNotNull(source())
        val settings = checkNotNull(snapshot.settings)
        val plan = plan(snapshot, current, allowed)
        val posted = snapshot.posted?.takeIf {
            allowed && settings.enabled && !current.nextBoardConfirmed && !current.planEnded &&
                plan.state.delivered && plan.state.decision == null && plan.remainingDays > 0 &&
                current.board?.startDate == it.startDate && plan.endDate == it.endDate &&
                plan.reminderDate == it.date && settings.time == it.time
        }
        return snapshot.copy(state = plan.state, posted = posted)
    }

    private fun apply(old: RefillSnapshot, next: RefillSnapshot): RefillSnapshot {
        // 先递交新版本。系统设闹钟失败时，旧广播已失效，下次 refresh 会重试同一版本。
        if (next != old) store.write(next)
        val target = next.state.scheduled
        when {
            target != null -> {
                platform.cancelNotification()
                platform.schedule(checkNotNull(next.state.boardId), next.state.revision, target.triggerAt)
            }
            next.posted != null -> platform.cancelAlarm()
            else -> cancelAll()
        }
        return next
    }

    private fun cancelAll() {
        try {
            platform.cancelAlarm()
        } finally {
            platform.cancelNotification()
        }
    }

    private fun <T> access(block: () -> T): Result<T> = synchronized(lock) {
        try {
            check(!clearing)
            Result.success(block())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
    }

    companion object {
        const val NOTIFICATION_TAG = "pillbox_refill"
        val DEFAULT_SETTINGS = RefillSettings(false, 3, LocalTime.of(10, 0))
        private val lock = Any()
    }
}
