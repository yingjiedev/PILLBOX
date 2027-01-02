package com.pillbox.core.model.focus

import kotlinx.coroutines.flow.StateFlow

/** 每日目标只保存一个分钟数。0 表示关闭，改变目标不会修改专注会话。 */
data class FocusGoal(val minutes: Int = 0) {
    init { require(isValid(minutes)) }

    val enabled: Boolean get() = minutes > 0

    fun progress(summary: FocusTodaySummary): FocusGoalProgress =
        FocusGoalProgress(this, summary.totalSeconds)

    companion object {
        const val STEP = 5
        const val MAX_MINUTES = 24 * 60
        const val SUGGESTED_MINUTES = 90
        fun isValid(minutes: Int): Boolean = minutes in 0..MAX_MINUTES && minutes % STEP == 0
    }
}

/** 使用已完成会话的当天合计。达标以秒为准，不四舍五入，不截掉超出的时长。 */
data class FocusGoalProgress(val goal: FocusGoal, val totalSeconds: Int) {
    private val targetSeconds = goal.minutes * 60
    val fraction: Float get() = if (goal.enabled) (totalSeconds.toFloat() / targetSeconds).coerceIn(0f, 1f) else 0f
    val percent: Int get() = if (goal.enabled) (totalSeconds * 100L / targetSeconds).coerceIn(0L, 100L).toInt() else 0
    val remainingSeconds: Int get() = (targetSeconds - totalSeconds).coerceAtLeast(0)
    val extraSeconds: Int get() = if (goal.enabled) (totalSeconds - targetSeconds).coerceAtLeast(0) else 0
    val reached: Boolean get() = goal.enabled && totalSeconds >= targetSeconds

    /** 两个入口共用相同精度。整分钟时只在分母后显示单位。 */
    val dailyLabel: String
        get() {
            if (!goal.enabled) return "今日 ${duration(totalSeconds)}"
            val amount = if (totalSeconds % 60 == 0) (totalSeconds / 60).toString() else duration(totalSeconds)
            return "今日 $amount / ${goal.minutes} 分钟"
        }

    val statusLabel: String
        get() = when {
            !goal.enabled -> "未设置每日目标"
            !reached -> "还差 ${duration(remainingSeconds)}"
            extraSeconds > 0 -> "已超出目标 ${duration(extraSeconds)}"
            else -> "今日目标已完成"
        }

    private fun duration(seconds: Int): String = when {
        seconds % 60 == 0 -> "${seconds / 60} 分钟"
        seconds < 60 -> "$seconds 秒"
        else -> "${seconds / 60} 分 ${seconds % 60} 秒"
    }
}

/** 只持久化用户设置。今日进度来自专注摘要，跨日、补记或更正后无需另行同步计数器。 */
interface FocusGoalStore {
    val goal: StateFlow<FocusGoal>
    suspend fun save(value: FocusGoal): Boolean
    fun clear()
}
