package com.pillbox.core.data.store

import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.focus.FocusStore
import com.pillbox.core.model.store.FocusSessionStore
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 以 [FocusStore] 快照接口封装的 Room 实现。
 *
 * 业务模块保持同步读写：内存快照立即发布，落库在单线程队列里按提交顺序串行执行。
 * 开始、暂停、恢复与结束各写一次，后写覆盖先写，不会越序。
 */
class RoomFocusStore(
    private val store: FocusSessionStore,
    scope: CoroutineScope? = null,
) : FocusStore {

    private val worker = scope ?: CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val state = MutableStateFlow<List<FocusSession>>(emptyList())
    override val sessions: StateFlow<List<FocusSession>> = state.asStateFlow()

    @Volatile
    override var isLoaded: Boolean = false
        private set

    private val mutated = AtomicBoolean(false)
    private val generation = AtomicLong(0)
    private val loaded = CompletableDeferred<Unit>()
    private val writeMutex = Mutex()

    init {
        worker.launch {
            try {
                writeMutex.withLock {
                    val all = store.allSessions().sortedBy { it.startedAt }
                    // 加载完成前用户已写入时，以内存为准，避免覆盖刚提交的会话。
                    if (!mutated.get()) state.value = all
                }
            } finally {
                isLoaded = true
                loaded.complete(Unit)
            }
        }
    }

    override suspend fun awaitLoaded() = loaded.await()

    /** 等待已排队的写入完成；测试与需要确定落库结果的调用方使用。 */
    suspend fun awaitPendingWrites() {
        worker.launch { writeMutex.withLock { } }.join()
    }

    override fun save(session: FocusSession) {
        mutated.set(true)
        val token = generation.get()
        state.update { all ->
            (all.filterNot { it.id == session.id } + session).sortedBy { it.startedAt }
        }
        worker.launch {
            writeMutex.withLock {
                // 清除数据后，排队中的旧提交直接丢弃，避免把已删会话写回。
                if (generation.get() != token) return@withLock
                store.upsertSession(session)
            }
        }
    }

    override fun clear() {
        mutated.set(true)
        generation.incrementAndGet()
        state.value = emptyList()
    }
}
