package com.pillbox.app.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.app.PillboxApp
import com.pillbox.app.PillboxApplication
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.focus.FocusStatus
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.period.InMemoryPeriodStore
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.testing.InMemoryFocusStore
import com.pillbox.core.testing.SampleData
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FocusHistoryJumpTest {
    @get:Rule val compose = createComposeRule()

    private val today = LocalDate.of(2026, 12, 7)
    private val leapDay = LocalDate.of(2024, 2, 29)

    @Test
    fun sameMonthAndDayHaveDistinctLabelsAndOnlyShowTheirOwnSessions() {
        launch(listOf(session(today), session(today.minusYears(1), 23, 55)))
        val recent = compose.onNodeWithContentDescription("2026年12月7日")
        val earlier = compose.onNodeWithContentDescription("2025年12月7日")
        recent.assert(hasText("2026年") and hasText("12/7")).assertIsSelected()
        earlier.assert(hasText("2025年") and hasText("12/7")).performClick()
        earlier.assertIsSelected()
        compose.onNodeWithText("23:55 – 00:05").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("09:00 – 09:10").assertDoesNotExist()
        compose.onNodeWithText("本周累计 10 分钟").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("1 段已完成").performScrollTo().assertIsDisplayed()
        dates().performScrollTo()
        recent.performClick()
        compose.onNodeWithText("09:00 – 09:10").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("23:55 – 00:05").assertDoesNotExist()
    }

    @Test
    fun jumpsToLeapDayAndRevealsItAgainOnNarrowLargeTextScreen() {
        launch(List(366) { session(leapDay.plusDays(it.toLong())) }, narrow = true)
        jump("20240229")
        val selected = compose.onNodeWithContentDescription("2024年2月29日")
        selected.assertIsSelected().assertIsDisplayed()
        dates().performScrollToIndex(0)
        selected.assertDoesNotExist()
        jump("2024-02-29")
        selected.assertIsSelected().assertIsDisplayed()
        compose.onNodeWithText("删除").performScrollTo().performClick()
        compose.onNodeWithText("确认删除").performClick()
        dates().performScrollTo()
        compose.onNodeWithContentDescription("2025年2月28日").assertIsSelected().assertIsDisplayed()
    }

    @Test
    fun invalidMissingAndFutureDatesKeepTheCurrentSelectionOnCancel() {
        launch(listOf(session(today), session(leapDay)))
        compose.onNodeWithText("定位日期").performClick()
        for ((input, message) in listOf(
            "20250229" to "请输入有效日期，例如 20240229。",
            "20261206" to "这一天没有专注记录。",
            "20261208" to "日期不能晚于今天。",
        )) {
            enterDate(input)
            compose.onNodeWithText(message).assertIsDisplayed()
        }
        compose.onNodeWithText("取消").performClick()
        compose.onNodeWithContentDescription("2026年12月7日").assertIsSelected()
    }

    @Test
    fun movingLastSessionFallsBackToLatestAndNewDateIsReachable() {
        launch(listOf(session(today), session(leapDay, 11)))
        jump("20240229")
        compose.onNodeWithText("更正").performScrollTo().performClick()
        compose.onNodeWithText("2024-02-29").performTextReplacement("2024-03-01")
        compose.onNodeWithText("保存").performClick()
        dates().performScrollTo()
        compose.onNodeWithContentDescription("2026年12月7日").assertIsSelected()
        compose.onNodeWithContentDescription("2024年2月29日").assertDoesNotExist()
        compose.onNodeWithText("11:00 – 11:10").assertDoesNotExist()
        jump("20240301")
        compose.onNodeWithText("11:00 – 11:10").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun emptyHistoryExplainsWhyThereIsNoJump() {
        launch(emptyList())
        compose.onNodeWithText("还没有历史记录").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("定位日期").assertDoesNotExist()
    }

    private fun dates() = compose.onNodeWithTag("focus-history-dates")

    private fun jump(input: String) {
        compose.onNodeWithText("定位日期").performScrollTo().performClick()
        enterDate(input)
    }

    private fun enterDate(input: String) {
        compose.onNode(hasSetTextAction()).performTextReplacement(input)
        compose.onNodeWithText("定位").performClick()
    }

    private fun launch(sessions: List<FocusSession>, narrow: Boolean = false) {
        val app = ApplicationProvider.getApplicationContext<PillboxApplication>()
        val clock = FixedClock(Instant.parse("2026-12-07T04:00:00Z"), ZoneId.of("Asia/Shanghai"))
        val pillbox = PillboxService(clock, InMemoryPillboxStore())
        val period = PeriodService(clock, InMemoryPeriodStore())
        val focus = FocusService(clock, InMemoryFocusStore(sessions))
        compose.setContent {
            val density = LocalDensity.current
            val scaled = if (narrow) Density(density.density, 2f) else density
            CompositionLocalProvider(LocalDensity provides scaled) {
                Box(if (narrow) Modifier.widthIn(max = 320.dp) else Modifier) {
                    PillboxTheme { PillboxApp(app.storage, pillbox, period, focus, clock) }
                }
            }
        }
        compose.onNodeWithContentDescription("专注，专注页，查看计时与今日累计").performClick()
        if (sessions.isNotEmpty()) dates().performScrollTo()
    }

    private fun session(date: LocalDate, hour: Int = 9, minute: Int = 0): FocusSession {
        val start = SampleData.at(date.year, date.monthValue, date.dayOfMonth, hour, minute)
        return FocusSession(
            id = "synthetic-$date",
            date = date,
            startedAt = start,
            offsetMinutes = 480,
            endedAt = start.plusSeconds(600),
            activeSeconds = 600,
            status = FocusStatus.COMPLETED,
        )
    }
}
