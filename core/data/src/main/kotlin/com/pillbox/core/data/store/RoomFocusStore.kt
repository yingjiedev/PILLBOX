package com.pillbox.core.data.store

import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.focus.FocusStorageState
import com.pillbox.core.model.focus.FocusStore
import com.pillbox.core.model.store.FocusSessionStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 内存快照同步更新。单个协程串行落库，包括重试与清除；锁只保护快照和队列。
 * 每个 id 只保留最新意图，包括正在执行和失败的操作。旧操作返回时以对象身份确认
 * 它是否仍有效，不能移除更新的操作，也不能把过期失败重新加入队列。
 */
class RoomFocusStore(
    private val store: FocusSessionStore,
    scope: CoroutineScope? = null,
) : FocusStore {

    private val worker = scope ?: CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val state = MutableStateFlow<List<FocusSession>>(emptyList())
    override val sessions: StateFlow<List<FocusSession>> = state.asStateFlow()
    private val progress = MutableStateFlow(FocusStorageState.LOADING)
    override val storageState = progress.asStateFlow()
    override val isLoaded: Boolean
        get() = progress.value.let { it != FocusStorageState.LOADING && it != FocusStorageState.LOAD_FAILED }

    private sealed class Operation(val failure: FocusStorageState) {
        var failed = false

        class Load : Operation(FocusStorageState.LOAD_FAILED)
        class Clear : Operation(FocusStorageState.CLEAR_FAILED)
        class Change(
            val id: String,
            val session: FocusSession?,
            val onCommitted: (() -> Unit)?,
        ) : Operation(
            if (session == null) FocusStorageState.DELETE_FAILED else FocusStorageState.SAVE_FAILED,
        )
    }

    private val lock = Any()
    private var job: Job? = null
    // 加载和清除必须成功后才能处理后续写入。单条失败不阻塞其他 id。
    private var barrier: Operation? = Operation.Load()
    private val pending = linkedMapOf<String, Operation.Change>()

    init {
        submit { }
    }

    override suspend fun awaitLoaded() {
        storageState.first { it != FocusStorageState.LOADING }
    }

    /** 等待当前队列处理完毕。失败的操作保留到显式重试或被新操作替换。 */
    override suspend fun awaitPendingWrites() {
        synchronized(lock) { job }?.join()
    }

    override fun save(session: FocusSession) = change(session.id, session)

    override fun saveCompletion(session: FocusSession, onCommitted: () -> Unit) =
        change(session.id, session, onCommitted)

    override fun delete(id: String) = change(id, null)

    private fun change(id: String, session: FocusSession?, onCommitted: (() -> Unit)? = null) = submit {
        if (progress.value == FocusStorageState.LOAD_FAILED) return
        pending.remove(id)
        pending[id] = Operation.Change(id, session, onCommitted)
        val others = state.value.filterNot { it.id == id }
        state.value = if (session == null) others else (others + session).sortedBy { it.startedAt }
    }

    override fun clear() = submit {
        pending.clear()
        barrier = Operation.Clear()
        state.value = emptyList()
    }

    override fun retry() = submit {
        if (barrier?.failed != true && pending.values.none { it.failed }) return
        barrier?.failed = false
        pending.values.forEach { it.failed = false }
    }

    override suspend fun reconcileSaves(sessionId: String?): Boolean {
        fun Operation.Change.matches() = session != null && (sessionId == null || id == sessionId)

        awaitPendingWrites()
        submit {
            if (barrier != null) return false
            // 对外状态仅展示最早的失败，不能据此判断本次结算是否需要重试。
            if (pending.values.none { it.matches() }) return true
            pending.values.forEach { if (it.matches()) it.failed = false }
        }
        awaitPendingWrites()
        return synchronized(lock) { barrier == null && pending.values.none { it.matches() } }
    }

    private inline fun submit(update: () -> Unit) {
        val next = synchronized(lock) {
            update()
            publishProgress()
            if (job != null) return
            worker.launch(start = CoroutineStart.LAZY) { drain() }.also { job = it }
        }
        next.start()
    }

    private suspend fun drain() {
        while (true) {
            val operation = synchronized(lock) {
                val next = barrier ?: pending.values.firstOrNull { !it.failed }
                if (next == null || next.failed) {
                    job = null
                    return
                }
                next
            }
            val history = try {
                execute(operation)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // SQL 异常可能含记录明细，只发布仍在队列中的操作类型。
                synchronized(lock) {
                    operation.failed = true
                    publishProgress()
                }
                continue
            }
            val callback = synchronized(lock) {
                if (operation === barrier) {
                    barrier = null
                    if (history != null) {
                        // 加载期间已保存或删除的 id 都以本地操作为准。
                        state.value = (history.filterNot { it.id in pending } + state.value)
                            .sortedBy { it.startedAt }
                    }
                }
                val committed = if (operation is Operation.Change && pending[operation.id] === operation) {
                    pending.remove(operation.id)?.onCommitted
                } else null
                publishProgress()
                committed
            }
            // 不能持队列锁回调业务层。通知失败也不能重放已提交的结算。
            try {
                callback?.invoke()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // 不记录用户数据或平台异常详情。
            }
        }
    }

    /** 只有首次加载或重读返回历史，所有 I/O 都在锁外执行。 */
    private suspend fun execute(operation: Operation): List<FocusSession>? {
        when (operation) {
            is Operation.Load -> return store.allSessions()
            is Operation.Clear -> store.clearSessions()
            is Operation.Change -> if (operation.session == null) {
                store.deleteSession(operation.id)
            } else {
                store.upsertSession(operation.session)
            }
        }
        return null
    }

    private fun publishProgress() {
        val failed = barrier?.takeIf { it.failed } ?: pending.values.firstOrNull { it.failed }
        progress.value = when {
            failed != null -> failed.failure
            barrier is Operation.Load -> FocusStorageState.LOADING
            barrier != null || pending.isNotEmpty() -> FocusStorageState.PENDING
            else -> FocusStorageState.SAVED
        }
    }
}
