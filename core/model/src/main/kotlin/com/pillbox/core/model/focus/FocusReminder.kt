package com.pillbox.core.model.focus

/** 同一会话继续计时后，旧截止点不再有效。与系统日期、时区无关。 */
data class FocusDeadline(val sessionId: String, val elapsedNanos: Long)

/** 平台负责权限与通知渠道。所有操作只作用于专注，不能因权限变化中断计时。 */
interface FocusReminder {
    /** null 只撤销闹钟，保留已送达的通知。 */
    fun replace(deadline: FocusDeadline?)
    fun post()
    fun clear()

    object None : FocusReminder {
        override fun replace(deadline: FocusDeadline?) = Unit
        override fun post() = Unit
        override fun clear() = Unit
    }
}

internal fun FocusSession.deadline(): FocusDeadline? {
    if (status != FocusStatus.RUNNING || paused) return null
    val anchor = runningSinceNanos ?: return null
    val remaining = (targetSeconds ?: return null).toLong() - activeSeconds
    return FocusDeadline(id, anchor + remaining.coerceAtLeast(0) * 1_000_000_000L)
}
