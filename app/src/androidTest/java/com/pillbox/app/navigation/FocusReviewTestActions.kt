package com.pillbox.app.navigation

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp

/** 从「专注回顾」的真实控件进入对应周期。 */
internal fun ComposeTestRule.selectReviewTab(label: String) {
    onNodeWithText(label).performScrollTo().assertIsDisplayed()
        .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick().assertIsSelected()
}

internal fun ComposeTestRule.reviewControl(description: String) =
    onNodeWithContentDescription(description).performScrollTo().assertIsDisplayed()

internal fun ComposeTestRule.assertWeekTotal(duration: String, count: Int, days: Int) {
    reviewControl("本周累计 $duration，$count 段，活跃 $days 天")
}

internal fun ComposeTestRule.assertMonthTotal(duration: String, count: Int, days: Int) {
    reviewControl("月累计 $duration，$count 段，活跃 $days 天")
}

/** 今日摘要也可能有同一段时刻。用回顾行的完整读屏描述匹配，避免点错会话。 */
internal fun ComposeTestRule.reviewSession(range: String, duration: String) =
    onNodeWithContentDescription("$range，$duration", substring = true)

internal fun ComposeTestRule.assertReviewSession(range: String, duration: String, target: String? = null) {
    val row = reviewSession(range, duration).performScrollTo().assertIsDisplayed()
    if (target != null) row.assert(hasContentDescription("目标 $target", substring = true))
}

internal fun ComposeTestRule.openSessionMenu(range: String) {
    reviewControl("更多操作，$range").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
}
