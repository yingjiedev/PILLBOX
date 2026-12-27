package com.pillbox.app.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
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
    fun monthTotalsAddSecondsBeforeFormattingAndOpenLeapDayWithLargeText() {
        launch(
            listOf(
                session(leapDay.minusDays(1), seconds = 25),
                session(leapDay, 9, seconds = 20),
                session(leapDay, 13, seconds = 30),
                session(leapDay.plusDays(1), 11),
            ),
            narrow = true,
            now = leapDay.plusDays(1),
        )
        show("月统计").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        show("2024 年 3 月")
        show("下个月").assertIsNotEnabled()
        show("上个月").performClick()
        show("2024 年 2 月")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        show("月累计 1 分钟")
        show("完成 3 段 · 活跃 2 天")
        compose.onNodeWithContentDescription("查看2024年2月29日的会话，已完成 2 段")
            .performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp).assertHasClickAction().performClick()
        compose.onNodeWithContentDescription("2024年2月29日").assertIsSelected().assertIsDisplayed()
        compose.onNodeWithText("09:00 – 09:00").assertIsDisplayed()
        show("13:00 – 13:00")
        compose.onNodeWithText("11:00 – 11:10").assertDoesNotExist()
        show("下个月").assertIsEnabled().performClick()
        show("月累计 10 分钟")
        show("下个月").assertIsNotEnabled()
    }

    @Test
    fun previousDecemberKeepsNewYearSessionSeparateFromSameDayInEarlierYear() {
        val lastDay = LocalDate.of(2026, 12, 31)
        launch(
            listOf(session(lastDay, 23, 55), session(lastDay.minusYears(1), 11)),
            now = lastDay.plusDays(1),
        )
        show("2027 年 1 月")
        show("这个月还没有完成的专注记录。")
        compose.onNodeWithText("月累计", substring = true).assertDoesNotExist()
        show("上个月").performClick()
        show("2026 年 12 月")
        show("月累计 10 分钟")
        show("完成 1 段 · 活跃 1 天")
        jump("20251231")
        show("11:00 – 11:10")
        show("31 日").performClick()
        compose.onNodeWithContentDescription("2026年12月31日").assertIsSelected().assertIsDisplayed()
        compose.onNodeWithText("23:55 – 00:05").assertIsDisplayed()
        compose.onNodeWithText("11:00 – 11:10").assertDoesNotExist()
        show("上个月").performClick()
        show("2026 年 11 月")
        show("回到本月").performClick()
        show("2027 年 1 月")
        show("下个月").assertIsNotEnabled()
    }

    @Test
    fun movingAcrossMonthsThenDeletingUpdatesHistoryDayWeekMonthAndToday() {
        launch(listOf(session(today)))
        show("月累计 10 分钟")
        show("7 日").performClick()
        show("更正").performClick()
        compose.onNodeWithText("2026-12-07").performTextReplacement("2026-11-30")
        compose.onNodeWithText("保存").performClick()
        show("0 段已完成")
        show("这一周还没有完成的专注记录。")
        show("这个月还没有完成的专注记录。")
        show("上个月").performClick()
        show("月累计 10 分钟")
        show("上一周").performClick()
        show("本周累计 10 分钟")
        show("30 日").performClick()
        compose.onNodeWithContentDescription("2026年11月30日").assertIsSelected()
        show("删除").performClick()
        compose.onNodeWithText("确认删除").performClick()
        show("还没有历史记录")
        show("这一周还没有完成的专注记录。")
        show("这个月还没有完成的专注记录。")
        compose.onNodeWithText("30 日").assertDoesNotExist()
        compose.onNodeWithContentDescription("今日，今日页，查看当天服药、经期和专注摘要").performClick()
        show("已完成 0 段会话")
        show("本周还没有完成的专注记录")
    }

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

    private fun show(text: String) = compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()

    private fun dates() = compose.onNodeWithTag("focus-history-dates")

    private fun jump(input: String) {
        compose.onNodeWithText("定位日期").performScrollTo().performClick()
        enterDate(input)
    }

    private fun enterDate(input: String) {
        compose.onNode(hasSetTextAction()).performTextReplacement(input)
        compose.onNodeWithText("定位").performClick()
    }

    private fun launch(sessions: List<FocusSession>, narrow: Boolean = false, now: LocalDate = today) {
        val app = ApplicationProvider.getApplicationContext<PillboxApplication>()
        val zone = ZoneId.of("Asia/Shanghai")
        val clock = FixedClock(now.atTime(12, 0).atZone(zone).toInstant(), zone)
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

    private fun session(date: LocalDate, hour: Int = 9, minute: Int = 0, seconds: Int = 600): FocusSession {
        val start = SampleData.at(date.year, date.monthValue, date.dayOfMonth, hour, minute)
        return FocusSession(
            id = "synthetic-$start",
            date = date,
            startedAt = start,
            offsetMinutes = 480,
            endedAt = start.plusSeconds(seconds.toLong()),
            activeSeconds = seconds,
            status = FocusStatus.COMPLETED,
        )
    }
}
