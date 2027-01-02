package com.pillbox.core.model.focus

import java.time.LocalDate

/**
 * 用户对已结束会话的更正。
 *
 * - [date]：归属日。计时会话更正后整段平移到该日期，开始钟点保持不变，
 *   因此「归属日 = 开始时刻所在的本地日期」这条约定仍然成立。
 * - [activeSeconds]：累计活跃时长。更正后结束时刻按「开始 + 新时长」重算，
 *   暂停时间不单独还原。
 *
 * - [changeTag] 为 true 时采用 [tagId]，包括明确选择无标签。其他更正保留原标签。
 *
 * 手动补记的时长须为整分钟，不平移提交时点或推算结束时点。
 * 运行中的会话由计时流程管理，不能通过这里修改。
 */
data class FocusSessionEdit(
    val id: String,
    val date: LocalDate,
    val activeSeconds: Int,
    val tagId: String? = null,
    val changeTag: Boolean = false,
)
