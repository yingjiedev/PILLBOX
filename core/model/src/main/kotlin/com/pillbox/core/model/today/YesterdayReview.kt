package com.pillbox.core.model.today

import com.pillbox.core.model.contract.PillboxModule
import com.pillbox.core.model.medbox.PillRecordState
import com.pillbox.core.model.medbox.PillTodaySummary
import com.pillbox.core.model.store.StorageState
import java.time.LocalDate

/** 仅作提示与导航的身份，不是服药记录。忽略只保存本地键，不修改药板或排期。 */
data class YesterdayPrompt(val boardId: String, val date: LocalDate) {
    val ignoreKey: String get() = "$date:$boardId"
}

/** 昨日提示与更早的补记入口分别派生，忽略其中一个不影响另一个。 */
data class YesterdayReview(
    val prompt: YesterdayPrompt? = null,
    val earlierDate: LocalDate? = null,
)

private fun PillboxModule.promptFor(date: LocalDate, ignoredKey: String?): YesterdayPrompt? {
    val state = (summaryOn(date) as? PillTodaySummary.Configured)?.state ?: return null
    if (state.planDate != date || state.record != PillRecordState.NotRecorded) return null
    return YesterdayPrompt(state.boardId, date).takeUnless { it.ignoreKey == ignoredKey }
}

/**
 * 使用明确的本地日历日，不能从今天是否有计划推断昨天，也不把更早的空白日当成昨天。
 * 历史入口沿用药板的可补记规则；换板后，前天可能已不在今日的缩略图中。
 */
fun PillboxModule.yesterdayReview(today: LocalDate, ignoredKey: String? = null): YesterdayReview {
    if (today == LocalDate.MIN || storageState.value != StorageState.SAVED) return YesterdayReview()
    val yesterday = today.minusDays(1)
    val prompt = promptFor(yesterday, ignoredKey)
    val history = thumbnail(yesterday)
    val earlier = history?.latestMissingDateBefore(yesterday)
        ?: if (yesterday > LocalDate.MIN && history != null && history.startDate >= yesterday) {
            thumbnail(yesterday.minusDays(1))?.latestMissingDateBefore(yesterday)
        } else null
    return if (storageState.value == StorageState.SAVED) YesterdayReview(prompt, earlier) else YesterdayReview()
}

/** 点击时重新核对本地日期、板 ID 和记录状态。沿用 onOpenPillDate，只传原计划日。 */
fun PillboxModule.yesterdayTarget(
    prompt: YesterdayPrompt,
    today: LocalDate,
    ignoredKey: String? = null,
): LocalDate? {
    if (today == LocalDate.MIN || prompt.date != today.minusDays(1)) return null
    if (storageState.value != StorageState.SAVED || promptFor(prompt.date, ignoredKey) != prompt) return null
    return prompt.date.takeIf { storageState.value == StorageState.SAVED }
}
