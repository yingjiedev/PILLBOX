package com.pillbox.app.navigation

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pillbox.app.PillboxApp
import com.pillbox.app.PillboxApplication
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillboxRecords
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.medbox.PillboxStore
import com.pillbox.core.model.period.InMemoryPeriodStore
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.testing.InMemoryFocusStore
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MedboxFlowTest {
    @get:Rule
    val compose = createComposeRule()

    private val store = InMemoryPillboxStore()

    private val app: PillboxApplication = ApplicationProvider.getApplicationContext()

    @Test
    fun everyPillHasItsOwnTouchTargetAndDate() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13)
        openTab(PillboxTab.MEDBOX)
        val start = LocalDate.of(2026, 11, 25)
        for (index in 1..28) {
            val date = start.plusDays(index - 1L)
            val kind = if (index <= 24) "活性片" else "安慰剂"
            compose.onNodeWithContentDescription("第 $index 粒，$date，$kind", substring = true)
                .assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp)
        }
        // 大字号药板同时需要纵向和横向滚动，先将药板下沿带到视口。
        compose.onNodeWithText("活性粉片").performScrollTo()
        compose.onNodeWithContentDescription("第 28 粒，", substring = true)
            .performScrollTo().performClick()
        compose.onNodeWithText("计划日期 2026-12-22").assertIsDisplayed()
    }

    @Test
    fun boardAndMonthFitSevenColumnsAt360Dp() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13, standardWidth = true)
        openTab(PillboxTab.MEDBOX)
        compose.onNodeWithText("本板记录").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("第 1 粒，2026-11-25，活性片，未记录")
            .performScrollTo().assertWidthIsAtLeast(48.dp)
        compose.onNodeWithContentDescription("第 7 粒，2026-12-01，活性片，未记录")
            .assertIsDisplayed().assertWidthIsAtLeast(48.dp)
        compose.onNodeWithText("全部记录").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("收起计划日历").assertIsDisplayed()
        compose.onNodeWithContentDescription("向后一列").assertDoesNotExist()
        compose.onNodeWithContentDescription("计划日 2026-12-06，活性片，第 12 粒，未记录")
            .performScrollTo().assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun leapDayHasItsOwnPill() {
        launchAt("2028-02-20T02:00:00Z", startingIndex = 1)
        openTab(PillboxTab.MEDBOX)
        compose.onNodeWithContentDescription("第 10 粒，2028-02-29，活性片，计划中").assertExists()
        compose.onNodeWithContentDescription("第 11 粒，2028-03-01，活性片，计划中").assertExists()
    }

    @Test
    fun datePickerKeepsLeapDayLocalAndDoesNotCommitTheBoard() {
        launchAt("2028-02-29T02:00:00Z")
        openTab(PillboxTab.MEDBOX)
        tap("建立药板")
        setupControl("选择开始记录日期").performClick()
        compose.onNodeWithContentDescription("2028年2月28日，星期一").performScrollTo().performClick()
        compose.pressSystemBack()
        compose.onNodeWithText("2月29日 — 3月27日").assertIsDisplayed()
        setupControl("选择开始记录日期").performClick()
        compose.onNodeWithContentDescription("2028年2月29日，星期二").assertIsSelected()
        compose.onNodeWithContentDescription("2028年2月28日，星期一").performScrollTo().performClick()
        tap("选用日期")
        compose.onNodeWithText("2月28日 — 3月26日").assertIsDisplayed()
        compose.pressSystemBack()
        compose.onNodeWithText("保存药板").assertDoesNotExist()
        compose.onNodeWithText("还没有设置药板").performScrollTo().assertIsDisplayed()
        assertEquals(PillboxRecords(), store.records.value)
    }

    @Test
    fun boardSetupPreviewsCrossYearAndRetriesWithoutTakingPills() {
        val failOnce = object : PillboxStore by store {
            var attempts = 0
            override fun save(records: PillboxRecords) = ++attempts > 1 && store.save(records)
        }
        launchAt("2027-01-02T02:00:00Z", pillStore = failOnce)
        openTab(PillboxTab.MEDBOX)
        compose.onNodeWithText("建立药板").performScrollTo().assertIsDisplayed()
        captureSetup("empty")
        tap("建立药板")
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.onNodeWithContentDescription("当天第 1 粒").assertIsDisplayed()
        setupControl("减少一粒").assertIsNotEnabled()
        compose.onNodeWithText("1月2日 — 1月29日").assertIsDisplayed()
        compose.onNodeWithText("每板自动接续，可在药盒关闭。不会自动打卡。").assertExists()
        captureSetup("default")
        val plus = setupControl("增加一粒")
        repeat(14) { plus.performClick() }
        compose.onNodeWithContentDescription("当天第 15 粒").assertIsDisplayed()
        compose.onNodeWithText("2026年12月19日 — 2027年1月15日").assertIsDisplayed()
        captureSetup("opened")
        val save = compose.onNodeWithText("保存药板").assertHeightIsAtLeast(48.dp)
        save.performClick()
        compose.onNodeWithText("保存失败，请重试。").assertIsDisplayed()
        compose.onNodeWithContentDescription("当天第 15 粒").assertExists()
        assertEquals(PillboxRecords(), store.records.value)
        captureSetup("error")
        save.performClick()
        compose.onNodeWithText("今天未记录").performScrollTo().assertIsDisplayed()
        captureSetup("result")
        val records = store.records.value
        assertEquals(listOf(LocalDate.of(2026, 12, 19), LocalDate.of(2027, 1, 16)), records.boards.map { it.startDate })
        assertEquals(PillboxRecords(boards = records.boards, currentBoardId = records.boards.first().id), records)
    }

    @Test
    fun narrowBoardSetupCanStartAtLastPillWithoutContinuingAnEndedBoard() {
        launchAt("2028-02-29T02:00:00Z", narrow = true)
        openTab(PillboxTab.MEDBOX)
        compose.onNodeWithText("建立药板").performScrollTo().performClick()
        setupControl("关闭建立药板")
        compose.onNodeWithText("保存药板").assertIsDisplayed()
        captureSetup("default", narrow = true)
        setupControl("选择开始记录日期").performClick()
        compose.onNodeWithContentDescription("2028年2月28日，星期一").performScrollTo().performClick()
        tap("选用日期")
        val plus = setupControl("增加一粒")
        repeat(27) { plus.performClick() }
        plus.assertIsNotEnabled()
        setupControl("减少一粒").performClick()
        compose.onNodeWithContentDescription("当天第 27 粒").assertIsDisplayed()
        plus.performClick()
        compose.onNodeWithContentDescription("当天第 28 粒").assertIsDisplayed()
        compose.onNodeWithText("2月1日 — 2月28日").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("本板已结束，不会自动接续或打卡。").performScrollTo().assertIsDisplayed()
        captureSetup("ended", narrow = true)
        compose.onNodeWithText("保存药板").showEndPlanNode().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("保存药板").assertDoesNotExist()
        assertEquals(LocalDate.of(2028, 2, 1), store.records.value.boards.single().startDate)
    }

    private fun setupControl(label: String) = compose.onNodeWithContentDescription(label)
        .showEndPlanNode().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)

    private fun captureSetup(name: String, narrow: Boolean = false) =
        captureBoard("captureSetup", "setup-qa", name, narrow)

    @Test
    fun createsAnOpenedPackAndShowsMarkAndUndoOnToday() {
        launchAt("2026-12-07T02:00:00Z")
        compose.onNodeWithText("创建药板").performScrollTo().assertIsDisplayed()
        openTab(PillboxTab.MEDBOX)
        tap("建立药板")
        val plus = setupControl("增加一粒")
        repeat(12) { plus.performClick() }
        tap("保存药板")

        compose.onNodeWithText("今天未记录").performScrollTo().assertIsDisplayed()
        assertEquals(2, store.records.value.boards.size)
        assertEquals(LocalDate.of(2026, 12, 23), store.records.value.boards.last().startDate)
        compose.onNodeWithText("标记已服用").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("今天已服用").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("更正记录").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("实际服用 2026-12-07 10:00:00").assertIsDisplayed()
        tap("关闭")
        openTab(PillboxTab.TODAY)
        compose.onNodeWithText("第 13 粒 · 活性片").assertIsDisplayed()
        compose.onNodeWithText("已服用").assertIsDisplayed()
        compose.onNodeWithText("10:00").assertIsDisplayed()

        openTab(PillboxTab.MEDBOX)
        compose.onNodeWithContentDescription("第 13 粒，2026-12-07，活性片，已服用", substring = true)
            .performScrollTo().performClick()
        tap("撤销记录")
        tap("关闭")
        compose.onNodeWithText("今天未记录").performScrollTo().assertIsDisplayed()
        openTab(PillboxTab.TODAY)
        compose.onNodeWithText("今日未记录").assertIsDisplayed()
    }

    @Test
    fun correctingAcrossNewYearKeepsThePlanDateAndBoardCount() {
        launchAt("2027-01-01T02:00:00Z", startingIndex = 2)
        openTab(PillboxTab.MEDBOX)
        compose.onNodeWithContentDescription("本板共 28 粒，已服用 0 粒").assertExists()
        compose.onNodeWithText("标记已服用").performScrollTo().performClick()
        tap("更正记录")
        tap("更正时间")
        compose.onNodeWithText("实际服用日期").performTextReplacement("2026-12-31")
        compose.onNodeWithText("实际服用时间").performTextReplacement("23:50")
        tap("保存记录")
        compose.onNodeWithText("计划日期 2027-01-01").assertIsDisplayed()
        tap("关闭")

        compose.onNodeWithText("2026年12月31日 23:50").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("本板共 28 粒，已服用 1 粒").assertExists()
        compose.onNodeWithContentDescription("第 1 粒，2026-12-31，活性片，未记录").assertExists()
        compose.onNodeWithContentDescription("第 2 粒，2027-01-01，活性片，已服用，实际时间 2026-12-31 23:50")
            .assertExists()
        assertEquals(LocalDate.parse("2027-01-01"), store.records.value.logs.single().date)
    }

    @Test
    fun boardCorrectionPreviewsAndSavesWithoutMovingHistory() {
        checkBoardCorrection(narrow = false)
    }

    @Test
    fun narrowBoardCorrectionRejectsConflictsAndCancels() {
        checkBoardCorrection(narrow = true)
    }

    private fun checkBoardCorrection(narrow: Boolean) {
        launchAt("2027-01-02T02:00:00Z", startingIndex = 2, narrow = narrow)
        openTab(PillboxTab.MEDBOX)
        compose.onNodeWithText("标记已服用").performScrollTo().performClick()
        compose.onNodeWithText("今天已服用").performScrollTo().assertIsDisplayed()
        val before = store.records.value
        val board = before.boards.single()
        assertEquals(LocalDate.of(2027, 1, 1), board.startDate)
        assertEquals(LocalDate.of(2027, 1, 2), before.logs.single().date)

        val entry = compose.onNodeWithText("更正药板")
        entry.performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        captureBoard("captureCorrection", "correction-qa", "entry", narrow)
        entry.performClick()
        compose.onNodeWithContentDescription("第 2 粒，活性片").assertIsSelected()
        val save = compose.onNodeWithText("保存更正")
        save.assertIsNotEnabled()

        // 更改首日会使打卡记录落到药板之外，必须先解决冲突。
        compose.onNodeWithContentDescription("修改首日").performScrollTo().assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp).performClick()
        compose.onNode(hasSetTextAction() and hasText("药板首日")).performTextReplacement("2027-01-03")
        tap("选用")
        compose.onNodeWithText("已有记录不在更正后的药板内，请调整首日或粒序。")
            .performScrollTo().assertIsDisplayed()
        save.performScrollTo().assertIsDisplayed().assertIsNotEnabled()
        captureBoard("captureCorrection", "correction-qa", "invalid", narrow)
        assertEquals(before, store.records.value)
        compose.onNodeWithContentDescription("返回药盒").performScrollTo().assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        entry.performScrollTo().assertIsDisplayed()
        assertEquals(before, store.records.value)

        entry.performClick()
        compose.onNodeWithText("1月2日 · 今天").assertExists()
        compose.onNodeWithContentDescription("第 3 粒，活性片").performScrollTo().assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick().assertIsSelected()
        compose.onNodeWithText("2026年12月31日").assertExists()
        compose.onNodeWithText("1月27日").assertExists()
        compose.onNodeWithText("1月2日  第2粒 → 第3粒").assertExists()
        captureBoard("captureCorrection", "correction-qa", "preview", narrow)
        save.performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("核对已有记录").assertIsDisplayed()
        tap("返回核对")
        assertEquals(before, store.records.value)

        // 更换参照日不应意外重置已选的新药板首日。
        compose.onNodeWithContentDescription("修改对应日期").performScrollTo().assertIsDisplayed().performClick()
        compose.onNode(hasSetTextAction() and hasText("对应日期")).performTextReplacement("2027-01-01")
        tap("选用")
        compose.onNodeWithContentDescription("第 2 粒，活性片").assertIsSelected()
        compose.onNodeWithText("2026年12月31日").assertExists()
        save.performScrollTo().performClick()
        tap("确认更正")
        compose.waitForIdle()
        // 窄屏药板内层只负责横向滚动，先由外层滚到药板下沿。
        compose.onNodeWithText("1–24 粒  活性片").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("第 3 粒，2027-01-02，活性片，已服用", substring = true)
            .performScrollTo().assertIsDisplayed()
        captureBoard("captureCorrection", "correction-qa", "result", narrow)
        val corrected = board.copy(startDate = LocalDate.of(2026, 12, 31))
        assertEquals(before.copy(boards = listOf(corrected)), store.records.value)
    }

    @Test
    fun backfillsDecemberFifthWithTheActualTime() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13)
        openTab(PillboxTab.MEDBOX)
        compose.onNodeWithContentDescription("第 11 粒，2026-12-05，活性片，未记录")
            .performScrollTo().assertIsDisplayed().performClick()
        tap("补记服药")
        compose.onNodeWithText("实际服用时间").performTextReplacement("18:42")
        tap("保存记录")
        compose.onNodeWithText("实际服用 2026-12-05 18:42:00").assertIsDisplayed()
        assertEquals(LocalDate.parse("2026-12-05"), store.records.value.logs.single().date)
    }

    @Test
    fun backfillsAndCorrectsActualTimeThroughThePlanDate() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13)
        openTab(PillboxTab.MEDBOX)
        // 每一粒的读屏描述包含粒序、日期、类型与状态。
        compose.onNodeWithContentDescription("第 12 粒，2026-12-06，活性片，未记录")
            .performScrollTo().assertIsDisplayed().performClick()
        tap("补记服药")
        compose.onNodeWithText("实际服用时间").performTextReplacement("22:15")
        tap("保存记录")
        compose.onNodeWithText("实际服用 2026-12-06 22:15:00").assertIsDisplayed()

        tap("更正时间")
        compose.onNodeWithText("实际服用日期").performTextReplacement("2026-12-07")
        compose.onNodeWithText("实际服用时间").performTextReplacement("00:05")
        tap("保存记录")
        compose.onNodeWithText("计划日期 2026-12-06").assertIsDisplayed()
        compose.onNodeWithText("实际服用 2026-12-07 00:05:00").assertIsDisplayed()
        assertEquals(LocalDate.parse("2026-12-06"), store.records.value.logs.single().date)
    }

    @Test
    fun calendarShortcutOpensTheMonthAndKeepsTheBoardReachable() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13)
        openTab(PillboxTab.MEDBOX)
        compose.onNodeWithContentDescription("确认下一板").assertDoesNotExist()
        compose.onNodeWithContentDescription("服药日历").assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("收起计划日历").assertIsDisplayed()
        compose.onNodeWithContentDescription("计划日 2026-12-06，活性片，第 12 粒，未记录")
            .assertIsDisplayed().performClick()
        compose.onNodeWithText("计划日期 2026-12-06").assertIsDisplayed()
        tap("关闭")
        compose.onNodeWithText("本板记录").performScrollTo().assertIsDisplayed()
        assertEquals(0, store.records.value.logs.size)
    }

    @Test
    fun tappingThePillOpensItsPlanAndBackfillChangesToCorrection() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13, standardWidth = true)
        openTab(PillboxTab.MEDBOX)
        val yesterday = compose.onNodeWithContentDescription("第 12 粒，2026-12-06，活性片，未记录")
            .performScrollTo().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        assertEquals("补记服药记录", yesterday.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        yesterday.performTouchInput { click(Offset(4.dp.toPx(), center.y)) }
        compose.onNodeWithText("计划日期 2026-12-06").assertIsDisplayed()
        tap("补记服药")
        compose.onNodeWithText("实际服用时间").performTextReplacement("22:15")
        tap("保存记录")
        tap("关闭")
        val recorded = compose.onNodeWithContentDescription(
            "第 12 粒，2026-12-06，活性片，已服用，实际时间 2026-12-06 22:15",
        )
        assertEquals("更正服药记录", recorded.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        recorded.performScrollTo().performClick()
        compose.onNodeWithText("更正时间").assertIsDisplayed()
        assertEquals(LocalDate.parse("2026-12-06"), store.records.value.logs.single().date)
    }

    @Test
    fun confirmsNextPackAndOpensPreviousPackOnItsDateRoute() {
        launchAt("2026-12-22T02:00:00Z", startingIndex = 28)
        openTab(PillboxTab.MEDBOX)
        compose.onNodeWithText("确认下一板").performScrollTo().performClick()
        compose.onNodeWithText("下一板第 1 粒日期").assertIsDisplayed()
        tap("保存药板")
        compose.onNodeWithText("2026-11-25 至 2026-12-22").performScrollTo().performClick()
        compose.onNodeWithText("2026年11月25日").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("补记服药").assertIsDisplayed()
        tap("关闭")
        val past = compose.onNodeWithContentDescription("第 27 粒，2026-12-21，安慰剂，未记录")
        assertEquals("补记服药记录", past.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        // 大字号时先将药板滚入页面，再在横向网格中定位第 27 粒。
        compose.onNodeWithText("1–24 粒  活性片").performScrollTo().assertIsDisplayed()
        past.performScrollTo()
        captureHealthScreenshot("history-board")
        past.assertIsDisplayed().performClick()
        compose.onNodeWithText("2026年12月21日").performScrollTo().assertIsDisplayed()
        tap("补记服药")
        compose.onNodeWithText("实际服用时间").performScrollTo().performTextReplacement("20:13")
        tap("保存记录")
        compose.onNodeWithText("实际服用 2026-12-21 20:13:00").performScrollTo().assertIsDisplayed()
        assertEquals(store.records.value.boards.first().id, store.records.value.logs.single().boardId)
        tap("关闭")
        compose.onNodeWithContentDescription(tabDescription(PillboxTab.MEDBOX)).assertIsSelected()
        compose.onNodeWithText("返回当前药板").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("12月23日 –", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("2027年1月19日", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("第 9 粒，2026-12-31，活性片，计划中").assertExists()
        compose.onNodeWithContentDescription("第 10 粒，2027-01-01，活性片，计划中").assertExists()
        assertEquals(2, store.records.value.boards.size)
    }

    @Test
    fun rolloverOnTheLastDayStillRecordsTheFinalPill() {
        launchAt("2026-12-22T02:00:00Z", startingIndex = 28)
        openTab(PillboxTab.MEDBOX)
        compose.onNodeWithText("确认下一板").performScrollTo().performClick()
        tap("保存药板")

        // 新板成为当前板；今天的最后一粒仍属于上一板，通过「今天」入口补记。
        compose.onNodeWithContentDescription("今天 · 上一板 · 第 28 粒 · 未记录", substring = true).performScrollTo().performClick()
        tap("标记已服用")
        compose.onNodeWithText("实际服用 2026-12-22 10:00:00").assertIsDisplayed()
        tap("关闭")
        assertEquals(LocalDate.parse("2026-12-22"), store.records.value.logs.single().date)
    }

    @Test
    fun endPlanRequiresConfirmationAndKeepsHistory() = checkEndPlan(narrow = false)

    @Test
    fun endPlanRemainsReachableWithLargeText() = checkEndPlan(narrow = true)

    private fun checkEndPlan(narrow: Boolean) {
        launchAt("2027-01-02T02:00:00Z", startingIndex = 2, narrow = narrow)
        openTab(PillboxTab.MEDBOX)
        compose.onNodeWithText("标记已服用").performScrollTo().performClick()
        compose.onNodeWithText("今天已服用").performScrollTo().assertIsDisplayed()
        val today = LocalDate.of(2027, 1, 2)
        val before = store.records.value
        val board = before.boards.single()
        assertEquals(today.minusDays(1), board.startDate)
        assertEquals(LocalDate.of(2027, 1, 28), board.endDate)
        assertEquals(today, before.logs.single().date)

        val entry = compose.onNodeWithText("结束记录计划")
        entry.performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        captureBoard("captureEndPlan", "end-plan-qa", "entry", narrow)
        entry.performClick()
        compose.onNodeWithText("核对计划").assertIsDisplayed()
        compose.onNodeWithText("1月3日至1月28日的计划").assertExists()
        compose.onNodeWithText("已有记录和补记入口").assertExists()
        captureBoard("captureEndPlan", "end-plan-qa", "preview", narrow)
        endPlanButton("修改").performClick()
        compose.onNodeWithText("可选 1月2日 至 1月28日").assertExists()
        compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().let { assertEquals(0, it.size) }
        compose.onNodeWithContentDescription(board.startDate.toString()).assertIsNotEnabled()
        compose.onNodeWithContentDescription(today.toString()).assertIsSelected().assertHeightIsAtLeast(48.dp)
        captureBoard("captureEndPlan", "end-plan-qa", "wheel", narrow)
        compose.onNodeWithContentDescription("最后记录日滚轮").performScrollToIndex(27)
        compose.onNodeWithContentDescription(board.endDate.toString()).assertIsSelected()
        compose.onNodeWithContentDescription("关闭日期选择").showEndPlanNode()
            .assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("1月3日至1月28日的计划").assertExists()
        assertEquals(before, store.records.value)

        // 选用新日期只刷新预览，退出核对页不写入。
        endPlanButton("返回修改").performClick()
        compose.onNodeWithContentDescription(today.plusDays(1).toString()).performClick()
        endPlanButton("使用 1月3日").performClick()
        compose.onNodeWithText("1月4日至1月28日的计划").assertExists()
        compose.onNodeWithContentDescription("返回药盒").showEndPlanNode()
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        entry.performScrollTo().assertIsDisplayed()
        assertEquals(before, store.records.value)

        entry.performClick()
        compose.onNodeWithText("1月3日至1月28日的计划").assertExists()
        endPlanButton("确认结束记录计划").performClick()
        compose.onNodeWithText("记录至 1月2日", substring = true).performScrollTo().assertIsDisplayed()
        captureBoard("captureEndPlan", "end-plan-qa", "result", narrow)
        compose.onNodeWithText("0 / 0").assertDoesNotExist()
        compose.onNodeWithContentDescription("向后一列").assertDoesNotExist()
        compose.onNodeWithText("确认下一板").performScrollTo().assertIsDisplayed()
        entry.assertDoesNotExist()
        compose.onNodeWithText("更正药板").assertDoesNotExist()
        val ended = board.copy(lastPlannedDate = today)
        assertEquals(before.copy(boards = listOf(ended)), store.records.value)
        compose.onNodeWithContentDescription("第 2 粒，2027-01-02，活性片，已服用", substring = true)
            .assertExists()
    }

    private fun SemanticsNodeInteraction.showEndPlanNode(): SemanticsNodeInteraction {
        // 弹窗的固定按钮没有滚动父节点，窄屏中的内容则需先滚入视口。
        if (!isDisplayed()) performScrollTo()
        return assertIsDisplayed()
    }

    private fun endPlanButton(label: String) = compose.onNodeWithText(label).showEndPlanNode()
        .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)

    /** 只在显式启用时截取合成数据。等待窗口呈现且相邻两帧一致，避免截到弹窗动画。 */
    private fun captureBoard(flag: String, folder: String, name: String, narrow: Boolean) {
        if (InstrumentationRegistry.getArguments().getString(flag) != "true") return
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        compose.waitForIdle()
        instrumentation.waitForIdleSync()
        SystemClock.sleep(600)
        val automation = instrumentation.uiAutomation
        var frame = checkNotNull(automation.takeScreenshot())
        try {
            repeat(16) {
                SystemClock.sleep(150)
                val next = checkNotNull(automation.takeScreenshot())
                val stable = frame.sameAs(next)
                frame.recycle()
                frame = next
                if (stable) {
                    val dir = File(instrumentation.targetContext.filesDir, folder).apply { mkdirs() }
                    val prefix = if (narrow) "narrow-" else ""
                    File(dir, "$prefix$name.png").outputStream().use { output ->
                        check(frame.compress(Bitmap.CompressFormat.PNG, 100, output))
                    }
                    return
                }
            }
            error("截图未稳定：$name")
        } finally {
            frame.recycle()
        }
    }

    @Test
    fun canReturnHomeAfterOpeningReminderDate() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13, openReminder = true)
        compose.onNodeWithText("计划日期 2026-12-07").assertIsDisplayed()
        tap("关闭")
        openTab(PillboxTab.TODAY)
        compose.onNodeWithContentDescription(tabDescription(PillboxTab.TODAY)).assertIsSelected()
        compose.onNodeWithText("标记已服用").assertIsDisplayed()
    }

    @Test
    fun doubleTextSizeKeepsLastPlaceboReachableOnANarrowScreen() {
        launchAt("2026-12-30T04:00:00Z", startingIndex = 2, narrow = true)
        openTab(PillboxTab.MEDBOX)
        compose.onNodeWithText("1–24 粒  活性片").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("第 28 粒，2027-01-25，安慰剂，计划中")
            .performScrollTo().assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("计划日期 2027-01-25").assertIsDisplayed()
        compose.onNodeWithText("标记已服用").assertDoesNotExist()
        assertEquals(0, store.records.value.logs.size)
    }

    @Test
    fun narrowBoardKeepsTheWholeCheckInButtonAfterTextWraps() {
        launchAt("2026-12-27T13:08:00Z", startingIndex = 14, narrow = true)
        openTab(PillboxTab.MEDBOX)
        compose.onNodeWithText("标记已服用").performScrollTo().assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performTouchInput { click() }
        compose.onNodeWithContentDescription("第 14 粒，2026-12-27，活性片，已服用", substring = true).assertExists()
        compose.onNodeWithText("更正记录").performScrollTo().assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        compose.onNodeWithText("计划日期 2026-12-27").assertDoesNotExist()
        assertEquals(1, store.records.value.logs.size)
    }

    @Test
    fun medicationEducationDoesNotChangePillBoardOrRecords() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13)
        openTab(PillboxTab.MEDBOX)
        val before = store.records.value
        compose.onNodeWithText("用药知识").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("用药请遵医嘱及随药说明书，不要依据本应用自行调整药量。")
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("返回原页面").performClick()
        compose.onNodeWithText("用药知识").performScrollTo().assertIsDisplayed()
        captureHealthScreenshot("medication-knowledge")
        assertEquals(before, store.records.value)
        compose.onNodeWithText("本板记录").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun h2MedicationEducationIsGeneralReadOnlyAndSourcesAreVisible() {
        launchAt("2026-12-31T02:00:00Z", startingIndex = 13)
        openTab(PillboxTab.MEDBOX)
        val before = store.records.value
        compose.onNodeWithText("用药知识").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("用药请遵医嘱及随药说明书，不要依据本应用自行调整药量。")
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("用药疑问与紧急求助").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("若突然胸痛", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("用药疑问与紧急求助").performScrollTo()
        captureHealthScreenshot("h2-medication-overview")
        compose.onNodeWithText("查看注意事项与来源").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("及时寻求帮助").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("以上信号不是完整", substring = true).performScrollTo().assertIsDisplayed()
        captureHealthScreenshot("h2-medication-help")
        compose.onNodeWithText("证据来源与审校").performScrollTo().performClick()
        compose.onNodeWithText("M08 ·", substring = true).performScrollTo().assertIsDisplayed()
        compose.pressSystemBack()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("尚未记录，先核实")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("尚未记录，先核实").performScrollTo().performClick()
        compose.onNodeWithText("提醒和打卡是记录工具", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("尚未记录，先核实").performScrollTo()
        captureHealthScreenshot("h2-medication-article")
        compose.onNodeWithText("核实前准备（示例）").performScrollTo().assertIsDisplayed()
        captureHealthScreenshot("h2-medication-example")
        compose.onNodeWithText("未记录不等于漏服", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("证据来源与审校").performScrollTo().performClick()
        compose.onNodeWithText("M13 ·", substring = true).performScrollTo().assertIsDisplayed()
        compose.pressSystemBack()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("返回健康知识")).fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithText("优思悦：核对药盒与说明书").performScrollTo().assertHeightIsAtLeast(48.dp)
            .assertIsDisplayed()
        captureHealthScreenshot("h2-yaz-entry")
        compose.onNodeWithText("优思悦：核对药盒与说明书").performClick()
        compose.onNodeWithText("如果你使用的是拜耳原研优思悦", substring = true).performScrollTo().assertIsDisplayed()
        captureHealthScreenshot("h2-yaz-article")
        compose.onNodeWithText("拿到新药盒时核对").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("本内容仅帮助核对信息", substring = true).performScrollTo().assertIsDisplayed()
        captureHealthScreenshot("h2-yaz-limits")
        compose.onNodeWithText("证据来源与审校").performScrollTo().performClick()
        compose.onNodeWithText("M14 ·", substring = true).performScrollTo().assertIsDisplayed()
        compose.pressSystemBack()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("返回健康知识")).fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithText("按已确认的计划记录").assertDoesNotExist()
        compose.onNodeWithText("了解药板与说明书").assertDoesNotExist()
        compose.pressSystemBack()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("健康建议，仅供参考")).fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithText("本板记录").performScrollTo().assertIsDisplayed()
        assertEquals(before, store.records.value)
    }

    @Test
    fun h2GeneralMedicationEducationIsAvailableWithoutABoard() {
        launchAt("2026-12-31T02:00:00Z")
        openTab(PillboxTab.MEDBOX)
        val before = store.records.value
        compose.onNodeWithText("用药知识").performScrollTo().performClick()
        compose.onNodeWithText("用药疑问与紧急求助").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("尚未记录，先核实").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("优思悦：核对药盒与说明书").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("按已确认的计划记录").assertDoesNotExist()
        compose.onNodeWithText("了解药板与说明书").assertDoesNotExist()
        compose.onNodeWithText("返回原页面").performClick()
        compose.onNodeWithText("还没有设置药板").performScrollTo().assertIsDisplayed()
        assertEquals(before, store.records.value)
    }

    @Test
    fun continuousBoardCanBeEnabledAndCancelledWithoutChangingToday() {
        verifyContinuous(narrow = false)
    }

    @Test
    fun continuousBoardRemainsReachableAtLargeFontAcrossNewYear() {
        verifyContinuous(narrow = true)
    }

    private fun verifyContinuous(narrow: Boolean) {
        launchAt(if (narrow) "2026-12-31T02:00:00Z" else "2027-01-25T02:00:00Z",
            startingIndex = if (narrow) 28 else 25, narrow = narrow)
        val before = store.records.value
        openTab(PillboxTab.MEDBOX)
        val entry = compose.onNodeWithText("自动接续下一板 · 已关闭").performScrollTo()
            .assertHeightIsAtLeast(48.dp).assertIsDisplayed()
        captureBoard("captureContinuity", "continuity-qa", "continuity-entry", narrow)
        entry.performClick()
        val toggle = compose.onNodeWithTag("continuous-board-switch")
        toggle.performScrollTo().assertIsOff().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        if (!narrow) {
            compose.onNodeWithText("自动接续下一板").performTouchInput { click() }
            toggle.assertIsOff()
            assertEquals(before, store.records.value)
        }
        toggle.performClick()
        toggle.assertIsOn()
        val next = before.boards.single().endDate.plusDays(1)
        assertEquals(next, store.records.value.boards.last().startDate)
        assertEquals(before.currentBoardId, store.records.value.currentBoardId)
        compose.onNodeWithText("下一板开始").performScrollTo().assertIsDisplayed()
        captureBoard("captureContinuity", "continuity-qa", "continuity-panel", narrow)
        compose.onNodeWithText("知道了").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("确认下一板").assertDoesNotExist()
        compose.onNodeWithText("自动接续下一板 · 已开启").performScrollTo().performClick()
        toggle.performScrollTo().assertIsOn().performClick()
        toggle.assertIsOff()
        compose.onNodeWithText("自动接续已关闭").performScrollTo().assertIsDisplayed()
        captureBoard("captureContinuity", "continuity-qa", "continuity-off", narrow)
        compose.onNodeWithText("知道了").performScrollTo().performClick()
        assertEquals(before, store.records.value)
        if (narrow) compose.onNodeWithText("确认下一板").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun explicitNotTakenNeedsConfirmationAndCanBeUndone() {
        launchAt("2027-01-25T02:00:00Z", startingIndex = 25)
        val original = store.records.value
        openTab(PillboxTab.MEDBOX)
        compose.onNodeWithContentDescription("第 25 粒，2027-01-25，安慰剂，未记录")
            .performScrollTo().performClick()
        fun show(label: String) = compose.onNodeWithText(label).showEndPlanNode()
        show("标记未服用").assertHeightIsAtLeast(48.dp)
        captureBoard("captureNotTaken", "not-taken-qa", "not-taken-entry", false)
        show("标记未服用").performClick()
        show("这一天未服用？")
        captureBoard("captureNotTaken", "not-taken-qa", "not-taken-confirm", false)
        show("取消").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(original, store.records.value)
        show("标记未服用").performClick()
        show("确认未服用").assertHeightIsAtLeast(48.dp).performClick()
        show("未服用")
        assertEquals(1, store.records.value.notTaken.size)
        assertEquals(original.logs, store.records.value.logs)
        show("关闭").performClick()
        compose.onNodeWithText("今天未服用").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("第 25 粒，2027-01-25，安慰剂，未服用").performScrollTo()
        captureBoard("captureNotTaken", "not-taken-qa", "not-taken-board", false)
        compose.onNodeWithText("已服用 0 天 · 未服用 1 天").performScrollTo().assertIsDisplayed()
        openTab(PillboxTab.TODAY)
        compose.onNodeWithText("未服用").performScrollTo().assertIsDisplayed()
        captureBoard("captureNotTaken", "not-taken-qa", "not-taken-today", false)
        compose.onNodeWithText("撤销记录").performScrollTo().performClick()
        compose.onNodeWithText("今日未记录").assertExists()
        assertEquals(original, store.records.value)
    }

    @Test
    fun explicitNotTakenReplacesAndRestoresTakenWithLargeText() {
        launchAt("2027-01-25T02:00:00Z", startingIndex = 25, narrow = true)
        compose.onNodeWithText("标记已服用").performScrollTo().performClick()
        openTab(PillboxTab.MEDBOX)
        compose.onNodeWithText("更正记录").performScrollTo().performClick()
        compose.onNodeWithText("标记未服用").showEndPlanNode().performClick()
        compose.onNodeWithText("原服用时间将被移除", substring = true).showEndPlanNode()
        val confirm = compose.onNodeWithText("确认未服用").showEndPlanNode()
        captureBoard("captureNotTaken", "not-taken-qa", "not-taken-confirm", true)
        confirm.performClick()
        assertEquals(0, store.records.value.logs.size)
        assertEquals(1, store.records.value.notTaken.size)
        compose.onNodeWithText("标记已服用").showEndPlanNode().performClick()
        assertEquals(1, store.records.value.logs.size)
        assertEquals(0, store.records.value.notTaken.size)
        compose.onNodeWithText("实际服用 2027-01-25 10:00:00").showEndPlanNode()
    }

    private fun launchAt(
        instant: String,
        startingIndex: Int? = null,
        openReminder: Boolean = false,
        narrow: Boolean = false,
        standardWidth: Boolean = false,
        pillStore: PillboxStore = store,
    ) {
        val clock = FixedClock(Instant.parse(instant), ZoneId.of("Asia/Shanghai"))
        val pillbox = PillboxService(clock, pillStore)
        val focus = FocusService(clock, InMemoryFocusStore())
        startingIndex?.let { pillbox.createBoard(clock.today(), it) }
        compose.setContent {
            val density = LocalDensity.current
            val display = when {
                narrow -> Density(density.density, 2f)
                standardWidth -> Density(density.density, 1f)
                else -> density
            }
            CompositionLocalProvider(LocalDensity provides display) {
                val viewport = when {
                    narrow -> Modifier.width(320.dp)
                    standardWidth -> Modifier.requiredWidth(360.dp)
                    else -> Modifier
                }
                Box(viewport) {
                    PillboxTheme {
                        PillboxApp(
                            storage = app.storage,
                            pillbox = pillbox,
                            period = PeriodService(clock, InMemoryPeriodStore()),
                            focus = focus,
                            medicationClock = clock,
                            pendingDate = if (openReminder) clock.today() else null,
                        )
                    }
                }
            }
        }
    }

    private fun openTab(tab: PillboxTab) {
        compose.onNodeWithContentDescription(tabDescription(tab)).performClick()
    }

    private fun tabDescription(tab: PillboxTab) = "${tab.title}，${tab.description}"

    private fun tap(text: String) {
        compose.onNodeWithText(text).performClick()
    }
}
