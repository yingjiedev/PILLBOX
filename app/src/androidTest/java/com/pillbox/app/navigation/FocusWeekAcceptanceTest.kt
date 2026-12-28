package com.pillbox.app.navigation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.app.PillboxApp
import com.pillbox.app.PillboxApplication
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.clock.FakeMonotonicTimer
import com.pillbox.core.model.clock.MutableClock
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.period.InMemoryPeriodStore
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.testing.InMemoryFocusStore
import com.pillbox.core.testing.SampleData
import java.time.Duration
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** #39 第一阶段。按 S7 的实际起止时间结算，再从应用入口核对三个视图。 */
@RunWith(AndroidJUnit4::class)
class FocusWeekAcceptanceTest {
    @get:Rule
    val compose = createComposeRule()

    private val clock = MutableClock(SampleData.at(2026, 12, 7, 9, 30), ZoneId.of("Asia/Shanghai"))
    private val timer = FakeMonotonicTimer()
    private val focus = FocusService(clock, InMemoryFocusStore(), timer)

    @Test
    fun runningAcrossSundayMidnightExplainsTheSameDayAsSettlement() {
        advanceTo(13, 23, 50)
        check(focus.start(30 * 60) is WriteResult.Ok)
        advanceMinutes(15)
        launch()
        openFocus()
        show("开始于 12 月 13 日，跨午夜会话仍按开始日归属。")
        show("结束后计入开始当天，取消不计入合计。")
        show("提前结束").performClick()
        assertDaily("0 分钟", 0)
        show("上一段 15 分钟 开始于昨天，已计入昨日。")
        show("上一周").performClick()
        show("12 月 13 日 · 15 分钟 · 1 段")
    }

    @Test
    fun d2_1_2_10_midnightCountsOnlyOnMonday() {
        recordThroughTuesday()
        launch()
        assertToday("0 分钟", 0, "本周累计 1 小时 55 分钟 · 3 段")
        show("上一段 40 分钟 已计入昨日")

        openFocus()
        assertDaily("0 分钟", 0)
        show("周统计")
        show("12 月 7 日 至 12 月 13 日")
        show("3 段")
        show("本周累计 1 小时 55 分钟")
        show("月累计 1 小时 55 分钟")
        show("完成 3 段 · 活跃 1 天")
        show("12 月 7 日 · 1 小时 55 分钟 · 3 段")
        show("12 月 8 日 · 无记录")
        show(
            "周一为一周的开始，共七天。跨午夜的一段会话整段计入开始日，" +
                "不在周日与周一之间拆分；已取消的会话不计入。",
        )
        show("上一段 40 分钟 开始于昨天，已计入昨日。")
        selectDate("12/7")
        show("23:40 – 00:20")
        show("40 分钟 · 目标 40 分钟")
    }

    @Test
    fun d2_3_5_10_sundayStaysInPreviousWeekAndHistoryIsNewestFirst() {
        recordThroughTuesday()
        advanceTo(13, 23, 50)
        complete(30)
        launch()
        assertToday("0 分钟", 0, "本周还没有完成的专注记录")
        show("上一段 30 分钟 已计入昨日")

        openFocus()
        assertDaily("0 分钟", 0)
        show("上一段 30 分钟 开始于昨天，已计入昨日。")
        show("12 月 14 日 至 12 月 20 日")
        assertEmptyWeek()
        show("下一周").assertIsNotEnabled()
        show("上一周").performClick()
        show("12 月 7 日 至 12 月 13 日")
        show("本周累计 2 小时 25 分钟")
        show("月累计 2 小时 25 分钟")
        show("完成 4 段 · 活跃 2 天")
        show("4 段")
        show("12 月 7 日 · 1 小时 55 分钟 · 3 段")
        show("12 月 13 日 · 30 分钟 · 1 段")
        show("下一周").assertIsEnabled().performClick()
        show("12 月 14 日 至 12 月 20 日")
        assertEmptyWeek()
        show("下一周").assertIsNotEnabled()

        show("共 2 天有记录")
        selectDate("12/7")
        val sunday = compose.onNodeWithText("12/13").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val monday = compose.onNodeWithText("12/7").fetchSemanticsNode().boundsInRoot
        assertTrue("历史日期应倒序显示", sunday.right <= monday.left)
        show("09:30 – 09:55")
        show("25 分钟 · 目标 25 分钟")
        show("14:00 – 14:54")
        show("50 分钟 · 目标 50 分钟")
        show("16:00 – 16:10")
        show("取消前 10 分钟")
        show("23:40 – 00:20")
        selectDate("12/13")
        show("23:50 – 00:20")
        show("30 分钟 · 目标 30 分钟")
        compose.onNodeWithText("23:40 – 00:20").assertDoesNotExist()
    }

    @Test
    fun d2_4_emptyWeekDoesNotShowAZeroTotal() {
        launch()
        assertToday("0 分钟", 0, "本周还没有完成的专注记录")
        openFocus()
        assertDaily("0 分钟", 0)
        assertEmptyWeek()
        show("还没有历史记录")
    }

    @Test
    fun d2_6_editDurationRecalculatesBothPagesAndHistory() {
        recordMonday()
        launch()
        assertToday("1 小时 15 分钟", 2, "本周累计 1 小时 15 分钟 · 2 段")
        openFocus()
        assertDaily("1 小时 15 分钟", 2)
        show("本周累计 1 小时 15 分钟")
        selectDate("12/7")
        compose.onAllNodesWithText("更正")[0].performScrollTo().performClick()
        compose.onNode(hasSetTextAction() and hasText("25")).performTextReplacement("35")
        compose.onNodeWithText("保存").performClick()

        show("09:30 – 10:05")
        show("35 分钟 · 目标 25 分钟")
        compose.onNodeWithText("09:30 – 09:55").assertDoesNotExist()
        assertDaily("1 小时 25 分钟", 2)
        show("本周累计 1 小时 25 分钟")
        show("月累计 1 小时 25 分钟")
        show("完成 2 段 · 活跃 1 天")
        show("12 月 7 日 · 1 小时 25 分钟 · 2 段")
        openToday()
        assertToday("1 小时 25 分钟", 2, "本周累计 1 小时 25 分钟 · 2 段")
    }

    @Test
    fun d2_7_rejectFutureDateThenMovePausedSessionToPreviousWeek() {
        recordMonday()
        launch()
        openFocus()
        selectDate("12/7")
        compose.onAllNodesWithText("更正")[1].performScrollTo().performClick()
        compose.onNodeWithText("2026-12-07").performTextReplacement("2026-12-08")
        compose.onNodeWithText("保存").performClick()
        show("归属日期不能晚于今天。")
        assertEquals(listOf(SampleData.BASE_DATE), focus.sessionDates())

        compose.onNodeWithText("2026-12-08").performTextReplacement("2026-12-06")
        compose.onNodeWithText("保存").performClick()
        selectDate("12/7")
        compose.onNodeWithText("14:00 – 14:54").assertDoesNotExist()
        assertDaily("25 分钟", 1)
        show("本周累计 25 分钟")
        show("月累计 1 小时 15 分钟")
        show("完成 2 段 · 活跃 2 天")
        show("12 月 7 日 · 25 分钟 · 1 段")
        selectDate("12/6")
        show("14:00 – 14:54")
        show("50 分钟 · 目标 50 分钟")
        show("上一周").performClick()
        show("11 月 30 日 至 12 月 6 日")
        show("本周累计 50 分钟")
        show("12 月 6 日 · 50 分钟 · 1 段")
        openToday()
        assertToday("25 分钟", 1, "本周累计 25 分钟 · 1 段")
    }

    @Test
    fun d2_8_9_deleteOnceAndRetryMissingId() {
        recordMonday()
        val firstId = focus.sessionsOn(clock.today()).first().id
        launch()
        assertToday("1 小时 15 分钟", 2, "本周累计 1 小时 15 分钟 · 2 段")
        openFocus()
        selectDate("12/7")
        compose.onAllNodesWithText("删除")[0].performScrollTo().performClick()
        compose.onNodeWithText("确认删除").performClick()

        compose.onNodeWithText("09:30 – 09:55").assertDoesNotExist()
        show("14:00 – 14:54")
        show("50 分钟 · 目标 50 分钟")
        show("16:00 – 16:10")
        assertDaily("50 分钟", 1)
        show("本周累计 50 分钟")
        show("月累计 50 分钟")
        show("完成 1 段 · 活跃 1 天")
        show("12 月 7 日 · 50 分钟 · 1 段")
        val remaining = focus.sessionsOn(clock.today())
        assertEquals(2, remaining.size)
        assertEquals(WriteResult.Ok(Unit), focus.deleteSession(firstId))
        assertEquals(remaining, focus.sessionsOn(clock.today()))
        openToday()
        assertToday("50 分钟", 1, "本周累计 50 分钟 · 1 段")
    }

    private fun recordMonday() {
        complete(25) // F-1
        advanceTo(7, 14, 0)
        // F-2 墙钟经过 54 分钟，暂停 4 分钟。
        check(focus.start(50 * 60) is WriteResult.Ok)
        advanceMinutes(25)
        check(focus.pause() is WriteResult.Ok)
        advanceMinutes(4)
        check(focus.resume() is WriteResult.Ok)
        advanceMinutes(25)
        check(focus.finish() is WriteResult.Ok)
        advanceTo(7, 16, 0)
        check(focus.start(25 * 60) is WriteResult.Ok)
        advanceMinutes(10)
        check(focus.cancel() is WriteResult.Ok) // F-3
    }

    private fun recordThroughTuesday() {
        recordMonday()
        advanceTo(7, 23, 40)
        complete(40) // F-4
    }

    private fun complete(minutes: Int) {
        check(focus.start(minutes * 60) is WriteResult.Ok)
        advanceMinutes(minutes.toLong())
        check(focus.finish() is WriteResult.Ok)
    }

    private fun advanceTo(day: Int, hour: Int, minute: Int) {
        val target = SampleData.at(2026, 12, day, hour, minute)
        advanceMinutes(Duration.between(clock.now(), target).toMinutes())
    }

    private fun advanceMinutes(minutes: Long) {
        clock.advanceSeconds(minutes * 60)
        timer.advanceSeconds(minutes * 60)
    }

    private fun launch() {
        val app = ApplicationProvider.getApplicationContext<PillboxApplication>()
        val pillbox = PillboxService(clock, InMemoryPillboxStore())
        val period = PeriodService(clock, InMemoryPeriodStore())
        compose.setContent { PillboxTheme { PillboxApp(app.storage, pillbox, period, focus, clock) } }
    }

    private fun openFocus() {
        compose.onNodeWithContentDescription("专注，专注页，查看计时与今日累计").performClick()
    }

    private fun openToday() {
        compose.onNodeWithContentDescription("今日，今日页，查看当天服药、经期和专注摘要").performClick()
    }

    private fun show(text: String) = compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()

    private fun selectDate(label: String) {
        compose.onNodeWithTag("focus-history-dates").performScrollTo()
        compose.onNodeWithText(label).assertIsDisplayed().performClick().assertIsSelected()
    }

    private fun assertToday(duration: String, count: Int, week: String) {
        show(if (count == 0) "今日 $duration" else duration)
        show("已完成 $count 段会话")
        show(week)
    }

    private fun assertDaily(duration: String, count: Int) {
        // 预设按钮、今日会话也可能显示同一时长，只核对「今日专注」卡。
        compose.onNode(hasText(duration) and hasAnySibling(hasText("$count 段已完成")))
            .performScrollTo().assertIsDisplayed()
    }

    private fun assertEmptyWeek() {
        show("这一周还没有完成的专注记录。")
        compose.onNodeWithText("本周累计", substring = true).assertDoesNotExist()
    }
}
