package com.pillbox.app.navigation

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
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
        show("结束并计入").performClick()
        assertDaily("0 分钟", 0)
        show("上一段 15 分钟 开始于昨天，已计入昨日。")
        compose.reviewControl("上一周").performClick()
        assertDay(13, "15 分钟", 1)
    }

    @Test
    fun d2_1_2_10_midnightCountsOnlyOnMonday() {
        recordThroughTuesday()
        launch()
        assertToday("0 分钟", 0, "本周累计 1 小时 55 分钟 · 3 段")
        show("上一段 40 分钟 已计入昨日")

        openFocus()
        assertDaily("0 分钟", 0)
        show("专注回顾")
        show("12月7日 – 12月13日")
        compose.assertWeekTotal("1 小时 55 分钟", 3, 1)
        assertDay(7, "1 小时 55 分钟", 3)
        assertDay(8, "无记录")
        show("上一段 40 分钟 开始于昨天，已计入昨日。")
        compose.reviewControl("2026年12月7日").assertIsSelected()
        compose.assertReviewSession("23:40 – 00:20", "40 分钟", "40 分钟")
        compose.selectReviewTab("月")
        compose.assertMonthTotal("1 小时 55 分钟", 3, 1)
    }

    @Test
    fun d2_3_5_10_sundayStaysInPreviousWeekAndViewRecordsOpensLatestDay() {
        recordThroughTuesday()
        advanceTo(13, 23, 50)
        complete(30)
        launch()
        assertToday("0 分钟", 0, "本周还没有完成的专注记录")
        show("上一段 30 分钟 已计入昨日")

        openFocus()
        assertDaily("0 分钟", 0)
        show("上一段 30 分钟 开始于昨天，已计入昨日。")
        show("12月14日 – 12月20日")
        assertEmptyWeek()
        compose.reviewControl("下一周").assertIsNotEnabled()
        compose.reviewControl("上一周").performClick()
        show("12月7日 – 12月13日")
        compose.assertWeekTotal("2 小时 25 分钟", 4, 2)
        assertDay(7, "1 小时 55 分钟", 3)
        assertDay(13, "30 分钟", 1)
        compose.selectReviewTab("月")
        compose.assertMonthTotal("2 小时 25 分钟", 4, 2)
        compose.selectReviewTab("周")
        compose.reviewControl("下一周").assertIsEnabled().performClick()
        show("12月14日 – 12月20日")
        assertEmptyWeek()
        compose.reviewControl("下一周").assertIsNotEnabled()

        // 今天没有记录，查看记录应定位最近的周日，并允许展开同周更早的一天。
        show("查看记录").performClick()
        compose.reviewControl("2026年12月13日").assertIsSelected()
        compose.reviewControl("2026年12月7日").performClick().assertIsSelected()
        compose.assertReviewSession("09:30 – 09:55", "25 分钟", "25 分钟")
        compose.assertReviewSession("14:00 – 14:54", "50 分钟", "50 分钟")
        compose.assertReviewSession("16:00 – 16:10", "10 分钟", "25 分钟")
        show("已取消")
        compose.assertReviewSession("23:40 – 00:20", "40 分钟", "40 分钟")
        compose.reviewControl("2026年12月13日").performClick().assertIsSelected()
        compose.assertReviewSession("23:50 – 00:20", "30 分钟", "30 分钟")
        compose.reviewSession("23:40 – 00:20", "40 分钟").assertDoesNotExist()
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
        compose.assertWeekTotal("1 小时 15 分钟", 2, 1)
        compose.openSessionMenu("09:30 – 09:55")
        compose.onNodeWithText("更正").performClick()
        compose.onNode(hasSetTextAction() and hasText("25")).performTextReplacement("35")
        compose.onNodeWithText("保存").performClick()

        compose.assertReviewSession("09:30 – 10:05", "35 分钟", "25 分钟")
        compose.onNodeWithText("09:30 – 09:55").assertDoesNotExist()
        assertDaily("1 小时 25 分钟", 2)
        compose.assertWeekTotal("1 小时 25 分钟", 2, 1)
        assertDay(7, "1 小时 25 分钟", 2)
        compose.selectReviewTab("月")
        compose.assertMonthTotal("1 小时 25 分钟", 2, 1)
        openToday()
        assertToday("1 小时 25 分钟", 2, "本周累计 1 小时 25 分钟 · 2 段")
    }

    @Test
    fun d2_7_rejectFutureDateThenMovePausedSessionToPreviousWeek() {
        recordMonday()
        launch()
        openFocus()
        compose.openSessionMenu("14:00 – 14:54")
        compose.onNodeWithText("更正").performClick()
        compose.onNodeWithText("2026-12-07").performTextReplacement("2026-12-08")
        compose.onNodeWithText("保存").performClick()
        show("归属日期不能晚于今天。")
        assertEquals(listOf(SampleData.BASE_DATE), focus.sessionDates())

        compose.onNodeWithText("2026-12-08").performTextReplacement("2026-12-06")
        compose.onNodeWithText("保存").performClick()
        compose.reviewControl("2026年12月7日").assertIsSelected()
        compose.reviewSession("14:00 – 14:54", "50 分钟").assertDoesNotExist()
        assertDaily("25 分钟", 1)
        compose.assertWeekTotal("25 分钟", 1, 1)
        assertDay(7, "25 分钟", 1)
        compose.selectReviewTab("月")
        compose.assertMonthTotal("1 小时 15 分钟", 2, 2)
        compose.reviewControl("2026年12月6日").performClick().assertIsSelected()
        compose.assertReviewSession("14:00 – 14:54", "50 分钟", "50 分钟")
        compose.selectReviewTab("周")
        compose.reviewControl("上一周").performClick()
        show("11月30日 – 12月6日")
        compose.assertWeekTotal("50 分钟", 1, 1)
        assertDay(6, "50 分钟", 1)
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
        compose.openSessionMenu("09:30 – 09:55")
        compose.onNodeWithText("删除").performClick()
        compose.onNodeWithText("确认删除").performClick()

        compose.onNodeWithText("09:30 – 09:55").assertDoesNotExist()
        compose.assertReviewSession("14:00 – 14:54", "50 分钟", "50 分钟")
        compose.reviewControl("更多操作，16:00 – 16:10")
        assertDaily("50 分钟", 1)
        compose.assertWeekTotal("50 分钟", 1, 1)
        assertDay(7, "50 分钟", 1)
        compose.selectReviewTab("月")
        compose.assertMonthTotal("50 分钟", 1, 1)
        val remaining = focus.sessionsOn(clock.today())
        assertEquals(2, remaining.size)
        assertEquals(WriteResult.Ok(Unit), focus.deleteSession(firstId))
        assertEquals(remaining, focus.sessionsOn(clock.today()))
        openToday()
        assertToday("50 分钟", 1, "本周累计 50 分钟 · 1 段")
    }

    @Test
    fun relaxationEducationIsIdleOnlyAndDoesNotStartOrChangeTimer() {
        launch()
        openFocus()
        show("放松与冥想").performClick()
        show("暂无可展示的建议")
        compose.onNodeWithText("返回原页面").performClick()
        show("放松与冥想")
        show("开始专注").performClick()
        compose.onNodeWithText("放松与冥想").assertDoesNotExist()
        show("暂停").performClick()
        compose.onNodeWithText("放松与冥想").assertDoesNotExist()
        show("继续").performClick()
        compose.onNodeWithText("放松与冥想").assertDoesNotExist()
        show("结束并计入").performClick()
        show("放松与冥想")
    }

    @Test
    fun h3RelaxationEducationIsReadOnlyAndGuidesAreAccessible() {
        advanceTo(31, 10, 0)
        complete(25)
        val before = focus.sessionsOn(clock.today())
        val dates = focus.sessionDates()
        launch()
        openFocus()
        show("放松与冥想").assertHeightIsAtLeast(48.dp)
        captureHealthScreenshot("h3-relax-entry")
        show("放松与冥想").performClick()
        show("练习完全自愿，可以随时停止。不替代专业心理或医疗帮助。")
        show("需要时寻求支持")
        captureHealthScreenshot("h3-relax-overview")
        show("查看注意事项与来源").assertHeightIsAtLeast(48.dp).performClick()
        show("及时寻求帮助")
        compose.onNodeWithText("不用先完成冥想或记录", substring = true).performScrollTo().assertIsDisplayed()
        captureHealthScreenshot("h3-relax-help")
        show("证据来源与审校").performClick()
        compose.onNodeWithText("E11 ·", substring = true).performScrollTo().assertIsDisplayed()
        compose.pressSystemBack()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("返回健康知识")).fetchSemanticsNodes().isEmpty()
        }

        show("按自己的节奏呼吸").performClick()
        show("先了解何时需要求助")
        show("舒服的支撑姿势")
        compose.onNodeWithContentDescription("坐靠有支撑的椅子", substring = true)
            .performScrollTo().assertIsDisplayed()
        captureHealthScreenshot("h3-relax-breathe")
        show("按自己的节奏试试")
        compose.onNodeWithText("不要求闭眼、屏息", substring = true).performScrollTo().assertIsDisplayed()
        captureHealthScreenshot("h3-relax-breathe-steps")
        show("证据来源与审校").performClick()
        compose.onNodeWithText("E10 ·", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("返回健康知识").performClick()

        show("把注意力带回当下").performClick()
        show("选一个感官试试")
        captureHealthScreenshot("h3-relax-ground")
        compose.onNodeWithText("返回健康知识").performClick()
        show("给睡前留一点安静时间").performClick()
        show("睡前安静一下（示例）")
        captureHealthScreenshot("h3-relax-rest")
        compose.onNodeWithText("返回健康知识").performClick()
        show("给此刻的心情留个记录").performClick()
        show("记录示例（非本人记录）")
        captureHealthScreenshot("h3-relax-note")
        compose.onNodeWithText("返回健康知识").performClick()
        compose.pressSystemBack()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("健康建议，仅供参考")).fetchSemanticsNodes().isEmpty()
        }
        show("放松与冥想")
        assertDaily("25 分钟", 1)
        assertEquals(before, focus.sessionsOn(clock.today()))
        assertEquals(dates, focus.sessionDates())
        show("开始专注").performClick()
        compose.onNodeWithText("放松与冥想").assertDoesNotExist()
        show("暂停").performClick()
        compose.onNodeWithText("放松与冥想").assertDoesNotExist()
        show("继续").performClick()
        show("结束并计入").performClick()
        show("放松与冥想")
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

    private fun assertDay(day: Int, duration: String, count: Int? = null) {
        val row = compose.reviewControl("2026年12月${day}日")
        val state = row.fetchSemanticsNode().config[SemanticsProperties.StateDescription]
        assertTrue(state, duration in state)
        if (count != null) assertTrue(state, "$count 段" in state)
    }

    private fun assertToday(duration: String, count: Int, week: String) {
        show("今日 $duration")
        show("已完成 $count 段会话")
        show(week)
    }

    private fun assertDaily(duration: String, count: Int) {
        compose.onNodeWithContentDescription("已完成 $count 段，共 $duration")
            .performScrollTo().assertIsDisplayed()
    }

    private fun assertEmptyWeek() {
        show("这一周还没有完成的专注记录。")
        compose.onNodeWithContentDescription("本周累计", substring = true).assertDoesNotExist()
    }
}
