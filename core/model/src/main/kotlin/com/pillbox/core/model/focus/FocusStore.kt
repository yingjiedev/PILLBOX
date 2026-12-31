package com.pillbox.core.model.focus

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 快照整体的持久化进度。多条失败时显示队列中最早的失败类型，重试处理全部有效失败。
 * 仅 SAVED 表示快照与存储一致。失败和排队操作只在当前进程内保留。
 */
enum class FocusStorageState {
    LOADING,
    LOAD_FAILED,
    PENDING,
    SAVED,
    SAVE_FAILED,
    DELETE_FAILED,
    CLEAR_FAILED,
}

private val inMemoryState = MutableStateFlow(FocusStorageState.SAVED).asStateFlow()

/**
 * 专注模块的持久化入口。
 *
 * 与 [com.pillbox.core.model.store.FocusSessionStore] 的区别：后者是逐条读写的存储原语，
 * 本接口给业务模块提供「内存快照 + 串行落库」的视图，让 [FocusService] 保持同步接口。
 * 真实实现见 `:core:data` 的 `RoomFocusStore`。
 */
interface FocusStore {

    /** 按开始时间升序的内存快照。是否已落库以 [storageState] 为准。 */
    val sessions: StateFlow<List<FocusSession>>

    /** 同步内存实现默认无需等待落库。 */
    val storageState: StateFlow<FocusStorageState> get() = inMemoryState

    /** 是否已取得可信的初始快照。读取失败时仍为 false。 */
    val isLoaded: Boolean

    /** 等待当前加载尝试结束。失败时正常返回，调用方可检查 [isLoaded]。 */
    suspend fun awaitLoaded()

    /** 重试失败的加载或仍有效的变更。重复调用安全，没有失败时无操作。 */
    fun retry() = Unit

    /** 按 `id` upsert，先更新内存再串行落库。读取失败后需先 [retry] 恢复历史。 */
    fun save(session: FocusSession)

    /** 同步存储立即确认，异步存储须等对应变更成功且未被替换时确认一次。 */
    fun saveCompletion(session: FocusSession, onCommitted: () -> Unit) {
        save(session)
        onCommitted()
    }

    suspend fun awaitPendingWrites() = Unit

    /**
     * 等待保存及提交回调，失败时重试一次。闹钟只核对指定会话，系统重排传 null 核对全部保存。
     * 返回值只表示相关保存已处理，删除和清除仍由用户显式重试。
     */
    suspend fun reconcileSaves(sessionId: String?): Boolean = storageState.value == FocusStorageState.SAVED

    /**
     * 按 `id` 删除一条会话。
     *
     * 内存快照立即移除，落库在串行队列中执行。读取失败期间拒绝删除。
     */
    fun delete(id: String)

    /** 清空快照，撤销旧队列并清理可能在全局清除后才落库的会话。 */
    fun clear()
}
