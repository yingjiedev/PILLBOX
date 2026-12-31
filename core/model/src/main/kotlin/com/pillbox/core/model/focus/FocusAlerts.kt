package com.pillbox.core.model.focus

/** 只安排一个正在运行的倒计时。截止点同时标识该会话的本次排期。 */
interface FocusAlerts {
    fun schedule(sessionId: String, deadlineNanos: Long)
    fun cancel()
    fun notifyCompletion(sessionId: String)
    fun reset()
}
