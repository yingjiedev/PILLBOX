package com.pillbox.core.data.store

import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.focus.FocusStore
import com.pillbox.core.model.store.FocusSessionStore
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
 * 开始、暂停、恢复、结束与周期刷新各写一次，后写覆盖先写，不会越序。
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

    private val generation = AtomicLong(0)
    private val loaded = CompletableDeferred<Unit>()
    private val writeMutex = Mutex()

    /** 保护内存快照与 generation 的成对更新，避免清除与写入在内存里互相覆盖。 */
    private val stateLock = Any()

    init {
        worker.launch {
            try {
                writeMutex.withLock {
                    val token = generation.get()
                    val all = store.allSessions().sortedBy { it.startedAt }
                    // 加载完成前可能已有写入或清除：只在代次未变时合并，避免丢掉历史或复活已清除记录。
                    synchronized(stateLock) {
                        if (generation.get() == token) {
                            state.update { current ->
                                (current + all).distinctBy { it.id }.sortedBy { it.startedAt }
                            }
                        }
                    }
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
        val token = generation.get()
        synchronized(stateLock) {
            // 清除发生在这次写入之前时，不再把会话放回内存快照。
            if (generation.get() == token) {
                state.update { all ->
                    (all.filterNot { it.id == session.id } + session).sortedBy { it.startedAt }
                }
            }
        }
        worker.launch {
            writeMutex.withLock {
                // 清除数据后，排队中的旧提交直接丢弃，避免把已删会话写回。
                if (generation.get() != token) return@withLock
                store.upsertSession(session)
            }
        }
    }

    override fun delete(id: String) {
        val token = generation.get()
        synchronized(stateLock) {
            // 清除发生在这次删除之前时，内存快照里已经没有这条会话，无需再移除。
            if (generation.get() == token) {
                state.update { all -> all.filterNot { it.id == id } }
            }
        }
        worker.launch {
            writeMutex.withLock {
                // 删除不像 upsert 那样受代次保护：
                // 清除只会把库内行删掉，本来就不存在「被复活」的风险；
                // 而跳过删除会让清除前排队中的删除落空，留下已删会话的行。
                // 队列里的顺序保证删除排在 upsert 之后，不会删掉刚写回的行。
                store.deleteSession(id)
            }
        }
    }

    override fun clear() {
        val clearedIds = synchronized(stateLock) {
            // 只删除清除前已存在的会话；清除后新建的会话不在列表里，不会被误删。
            val ids = state.value.mapTo(mutableSetOf()) { it.id }
            generation.incrementAndGet()
            state.value = emptyList()
            ids
        }
        worker.launch {
            writeMutex.withLock {
                // 与写入走同一队列：在途 upsert 先完成，再删除，避免清除后行复活。
                clearedIds.forEach { store.deleteSession(it) }
            }
        }
    }
}
