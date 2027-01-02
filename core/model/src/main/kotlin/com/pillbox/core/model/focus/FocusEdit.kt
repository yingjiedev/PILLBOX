package com.pillbox.core.model.focus

import java.time.LocalDate

/**
 * 用户对已结束会话的更正。
 *
 * 只开放两项可更正的内容：
 *
 * - [date]：归属日。计时会话更正后整段平移到该日期，开始钟点保持不变，
 *   因此「归属日 = 开始时刻所在的本地日期」这条约定仍然成立。
 * - [activeSeconds]：累计活跃时长。更正后结束时刻按「开始 + 新时长」重算，
 *   暂停时间不单独还原。
 *
 * 手动补记只更新归属日和整分钟时长，不平移提交时点或推算结束时点。
 * 运行中的会话由计时流程管理，不能通过这里修改。
 */
data class FocusSessionEdit(
    val id: String,
    val date: LocalDate,
    val activeSeconds: Int,
)
