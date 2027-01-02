package com.pillbox.core.model.focus

import com.pillbox.core.model.OffsetMinutes
import java.time.Instant
import java.time.LocalDate

/**
 * 专注预设时长。
 *
 * 今日页的快捷开始使用 [QUICK_START_SECONDS]；
 * 专注页的完整预设与自定义时长由专注模块（#8）提供。
 */
object FocusPreset {

    /** 今日页快捷开始的默认时长：25 分钟。 */
    const val QUICK_START_SECONDS: Int = 25 * 60
}

/**
 * 专注会话状态。
 */
enum class FocusStatus {
    /** 运行中或暂停中。 */
    RUNNING,

    /** 正常结束。 */
    COMPLETED,

    /** 用户取消，不计入合计。 */
    CANCELLED,
}

/**
 * 专注会话。
 *
 * 计时会话按开始日整段归属，手动补记以用户指定的 [date] 为准。
 *
 * @param id 客户端生成的标识。
 * @param date 归属的本地日历日期。
 * @param startedAt 计时开始时点。手动补记使用实际提交时点排序，不能用作专注开始时点。
 * @param offsetMinutes 写入时的本地偏移，用于按当时钟点展示历史。
 * @param endedAt 结束时点。运行中和手动补记为 null。
 * @param activeSeconds 累计活跃秒数，以单调累计为准，暂停时间不计入。
 * @param status 会话状态。
 * @param paused 是否处于暂停中。暂停不改变 [status]，恢复时从 [activeSeconds] 继续；
 *   该标记落库，进程重启后仍显示暂停态而不是自动继续计时。
 * @param targetSeconds 预设或自定义的目标时长；运行中的倒计时达到目标时结算。
 *   `null` 表示自由计时，旧版会话的缺省值为 `null`。
 */
data class FocusSession(
    val id: String,
    val date: LocalDate,
    val startedAt: Instant,
    val offsetMinutes: OffsetMinutes,
    val endedAt: Instant? = null,
    val activeSeconds: Int = 0,
    val status: FocusStatus = FocusStatus.RUNNING,
    val paused: Boolean = false,
    val targetSeconds: Int? = null,
    /** 单调时间只能在同一次开机内比较。 */
    val bootCount: Int? = null,
    val deadlineNanos: Long? = null,
    /** 手动补记只有归属日和时长，历史计时会话默认为 false。 */
    val manual: Boolean = false,
    /** 仅保存标签标识。空值和目录已删除的标识均按无标签展示，不改变历史时长。 */
    val tagId: String? = null,
) {
    /** 手动补记不提供起止钟点，避免把提交时点当成专注时间展示。 */
    val displayStartedAt: Instant?
        get() = if (manual) null else startedAt

    /**
     * 展示用的结束点。
     *
     * 系统时间被往回调整时 [endedAt] 可能早于 [startedAt]，
     * 此时按 [startedAt] + [activeSeconds] 兜底；运行中为 null。
     */
    val displayEndedAt: Instant?
        get() = if (manual) null else endedAt?.let {
            if (it.isBefore(startedAt)) {
                startedAt.plusSeconds(activeSeconds.toLong())
            } else {
                it
            }
        }
}

/**
 * 运行中的会话。
 *
 * @param id 会话标识。
 * @param date 归属的本地日历日期；可能早于今天，用于提示跨午夜会话。
 * @param startedAt 开始时点。
 * @param elapsedSeconds 已累计的活跃秒数，含当前运行段。
 * @param state 运行或暂停。
 * @param targetSeconds 目标时长；`null` 表示只累计正计时。
 */
data class RunningSession(
    val id: String,
    val date: LocalDate,
    val startedAt: Instant,
    val elapsedSeconds: Int,
    val state: RunningState,
    val targetSeconds: Int? = null,
    /** 跨午夜或恢复后仍使用本轮开始时选择的标签。 */
    val tagId: String? = null,
)

/** 运行态。 */
enum class RunningState {
    /** 运行中。 */
    RUNNING,

    /** 已暂停。 */
    PAUSED,
}

/**
 * 专注模块给今日页的摘要。
 *
 * @param totalSeconds 归属日为今天且已完成的会话合计秒数。
 * @param sessionCount 同上口径的会话数。
 * @param running 运行中或暂停中的会话；没有时为 null。
 * @param carryOver 归属日为昨天、结束于今天的会话，只读展示；没有时为 null。
 *   它不进入今天的合计，也不构成历史列表。
 */
data class FocusTodaySummary(
    val totalSeconds: Int,
    val sessionCount: Int,
    val running: RunningSession?,
    val carryOver: FocusSession? = null,
)
