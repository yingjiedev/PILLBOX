package com.pillbox.core.model.focus

import kotlinx.coroutines.flow.StateFlow

/**
 * 专注模块的持久化入口。
 *
 * 与 [com.pillbox.core.model.store.FocusSessionStore] 的区别：后者是逐条读写的存储原语，
 * 本接口给业务模块提供「内存快照 + 串行落库」的视图，让 [FocusService] 保持同步接口。
 * 真实实现见 `:core:data` 的 `RoomFocusStore`。
 */
interface FocusStore {

    /** 全部会话的内存快照，按开始时间升序；首次加载完成前为空列表。 */
    val sessions: StateFlow<List<FocusSession>>

    /** 首次加载是否完成；未完成时运行态尚未恢复。 */
    val isLoaded: Boolean

    /** 等待首次加载完成。 */
    suspend fun awaitLoaded()

    /** 按 `id` upsert；内存快照立即更新，落库在串行队列中执行。 */
    fun save(session: FocusSession)

    /**
     * 按 `id` 删除一条会话。
     *
     * 内存快照立即移除，落库在串行队列中执行；删除不存在的 `id` 是幂等的。
     */
    fun delete(id: String)

    /** 清空内存快照；数据库由清除数据流程统一处理，这里不再删行。 */
    fun clear()
}
