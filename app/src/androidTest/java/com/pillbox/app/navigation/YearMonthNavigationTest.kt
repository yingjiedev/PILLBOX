package com.pillbox.app.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.app.PillboxApp
import com.pillbox.app.PillboxApplication
import com.pillbox.core.designsystem.component.YearMonthPickerButton
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.clock.FakeMonotonicTimer
import com.pillbox.core.model.clock.MutableClock
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillboxRecords
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.medbox.PillboxStore
import com.pillbox.core.model.period.InMemoryPeriodStore
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.model.store.StorageState
import com.pillbox.core.testing.InMemoryFocusStore
import com.pillbox.core.testing.SampleData
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class YearMonthNavigationTest {
    @get:Rule val compose = createComposeRule()
    private val clock = MutableClock(SampleData.at(2026, 12, 7, 18, 0), SampleData.ZONE)

    @Test
    fun controlledValueSurvivesCancelAndSameMonthConfirmationAtDoubleTextSize() {
        val choices = mutableListOf<YearMonth>()
        val first = YearMonth.of(2024, 2)
        val last = YearMonth.of(2026, 9)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                Box(Modifier.widthIn(max = 320.dp)) {
                    PillboxTheme {
                        YearMonthPickerButton(last, { choices.add(it) }, minimum = first, maximum = last)
                    }
                }
            }
        }

        val opener = compose.onNodeWithContentDescription("选择年月，2026 年 9 月")
        opener.assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        compose.onNodeWithContentDescription("下一年").assertIsNotEnabled()
        month(2026, 10).assertIsNotEnabled()
        year("0000")
        compose.onNodeWithText("确定").assertIsNotEnabled()
        year("2024")
        compose.onNodeWithContentDescription("上一年").assertIsNotEnabled()
        month(2024, 1).assertIsNotEnabled()
        month(2024, 2).performClick()
        compose.onNodeWithText("取消").assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle { assertEquals(emptyList<YearMonth>(), choices) }

        opener.performClick()
        month(2026, 9).assertIsSelected()
        compose.onNodeWithText("确定").assertHeightIsAtLeast(48.dp).performClick()
        opener.performClick()
        year("2024")
        month(2024, 2).performClick()
        compose.onNodeWithText("确定").performClick()
        compose.runOnIdle { assertEquals(listOf(last, first), choices) }
        // 未向组件传入新值时，按钮仍然反映调用方的值。
        opener.assertIsDisplayed()
    }

    @Test
    fun historicalLeapDaySupportsBackfillWhileFuturePlansStayReadOnly() {
        val previous = SampleData.boardC().copy(
            startDate = LocalDate.of(2024, 2, 20),
            createdAt = SampleData.at(2024, 2, 20, 9, 0),
        )
        val current = SampleData.boardA()
        val snapshot = PillboxRecords(listOf(previous, current), current.id)
        val store = InMemoryPillboxStore(snapshot)
        launch(PillboxTab.MEDBOX, pills = store)
        jump("选择药盒回顾年月，2026 年 12 月", 2024, 2)
        show("已记录 0 天 · 未记录 10 天")
        show("查看计划日历").performClick()
        show("点有计划的日期查看药片详情。")
        compose.onNodeWithContentDescription("计划日 2024-02-29，活性片，第 10 粒，未记录")
            .performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("2024年2月29日").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("补记服药").assertIsDisplayed()
        compose.onNodeWithText("关闭").performClick()

        jump("选择药盒回顾年月，2024 年 2 月", 2027, 1)
        show("这个月没有服药计划。")
        compose.onNodeWithText("已记录 0 天 · 未记录 10 天").assertDoesNotExist()
        show("上个月").performClick()
        show("未来计划 15 天")
        show("点有计划的日期查看药片详情。")
        compose.onNodeWithContentDescription("计划日 2026-12-22，安慰剂，第 28 粒，计划中")
            .performScrollTo().performClick()
        compose.onNodeWithText("标记已服用").assertDoesNotExist()
        compose.onNodeWithText("关闭").performClick()
        assertEquals(snapshot, store.records.value)
    }

    @Test
    fun pillHistoryLoadRetryAndClearNeverShowPhantomPlanDays() {
        val board = SampleData.boardA()
        val store = object : PillboxStore {
            override val records = MutableStateFlow(PillboxRecords())
            override val storageState = MutableStateFlow(StorageState.LOAD_FAILED)
            override fun retry() {
                records.value = PillboxRecords(listOf(board), board.id)
                storageState.value = StorageState.SAVED
            }
            override fun save(records: PillboxRecords): Boolean {
                this.records.value = records
                return true
            }
        }
        launch(PillboxTab.MEDBOX, pills = store)
        compose.onNodeWithText("这个月没有服药计划。").assertDoesNotExist()
        show("重试药盒").performClick()
        jump("选择药盒回顾年月，2026 年 12 月", 2026, 11)
        show("已记录 0 天 · 未记录 6 天")
        compose.runOnIdle { store.clear() }
        compose.onNodeWithText("已记录 0 天 · 未记录 6 天").assertDoesNotExist()
        compose.onNodeWithText("药盒月度回顾").assertDoesNotExist()
    }

    @Test
    fun selectingFocusMonthPreservesPausedTimerAndIndependentWeekSelection() {
        val leapDay = LocalDate.of(2024, 2, 29)
        val first = SampleData.baseFocusSession()
        val short = listOf(9, 13).map { hour ->
            val start = SampleData.at(2024, 2, 29, hour, 0)
            first.copy(id = "leap-$hour", date = leapDay, startedAt = start, endedAt = start.plusSeconds(35), activeSeconds = 35)
        }
        val store = InMemoryFocusStore(short + first + SampleData.cancelledFocusSession())
        val focus = FocusService(clock, store, FakeMonotonicTimer())
        focus.start(1_500)
        focus.pause()
        val paused = focus.todaySummary().running
        assertNotNull(paused)
        launch(PillboxTab.FOCUS, focus = focus)
        compose.reviewControl("2026年12月7日").assertIsSelected()
        compose.reviewControl("上一周").performClick()
        show("11月30日 – 12月6日")
        compose.selectReviewTab("月")
        compose.assertMonthTotal("25 分钟", 1, 1)
        jump("选择专注统计年月，2026 年 12 月", 2024, 2)
        compose.assertMonthTotal("1 分钟", 2, 1)
        compose.reviewControl("2024年2月29日").assertHeightIsAtLeast(48.dp).performClick().assertIsSelected()
        compose.assertReviewSession("09:00 – 09:00", "35 秒")
        compose.selectReviewTab("周")
        show("11月30日 – 12月6日")
        compose.selectReviewTab("月")
        compose.reviewControl("2024年2月29日").assertIsSelected()
        show("回到本月").performClick()
        compose.reviewControl("下个月").assertIsNotEnabled()
        compose.reviewControl("选择专注统计年月，2026 年 12 月").performClick()
        compose.onNodeWithContentDescription("下一年").assertIsNotEnabled()
        year("2027")
        compose.onNodeWithText("确定").assertIsNotEnabled()
        compose.onNodeWithText("取消").performClick()
        compose.reviewControl("2026年12月7日").assertIsSelected()
        assertEquals(paused, focus.todaySummary().running)
    }

    @Test
    fun countdownSettlesOnceWhileReadingAnEmptyPastMonth() {
        val timer = FakeMonotonicTimer()
        val store = InMemoryFocusStore()
        val focus = FocusService(clock, store, timer)
        focus.start(60)
        launch(PillboxTab.FOCUS, focus = focus)
        compose.selectReviewTab("月")
        jump("选择专注统计年月，2026 年 12 月", 2024, 2)
        show("这个月还没有完成的专注记录。")
        compose.runOnIdle {
            clock.advanceSeconds(65)
            timer.advanceSeconds(65)
        }
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasContentDescription("已完成 1 段，共 1 分钟")).fetchSemanticsNodes().isNotEmpty()
        }
        show("2024 年 2 月")
        show("这个月还没有完成的专注记录。")
        show("回到本月").performClick()
        compose.assertMonthTotal("1 分钟", 1, 1)
        assertEquals(60, store.sessions.value.single().activeSeconds)
        compose.runOnIdle { focus.onDataCleared() }
        show("这个月还没有完成的专注记录。")
        compose.onNodeWithContentDescription("月累计", substring = true).assertDoesNotExist()
        compose.reviewControl("2026年12月7日").assertIsNotSelected()
    }

    private fun launch(
        tab: PillboxTab,
        pills: PillboxStore = InMemoryPillboxStore(),
        focus: FocusService = FocusService(clock, InMemoryFocusStore()),
    ) {
        val app = ApplicationProvider.getApplicationContext<PillboxApplication>()
        val pillbox = PillboxService(clock, pills)
        val period = PeriodService(clock, InMemoryPeriodStore())
        compose.setContent { PillboxTheme { PillboxApp(app.storage, pillbox, period, focus, clock) } }
        compose.onNodeWithContentDescription("${tab.title}，${tab.description}").performClick()
    }

    private fun show(text: String) = compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()

    private fun month(year: Int, number: Int) = compose.onNodeWithContentDescription("$year 年 $number 月")
        .performScrollTo().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)

    private fun year(value: String) {
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performScrollTo().performTextReplacement(value)
    }

    private fun jump(opener: String, targetYear: Int, targetMonth: Int) {
        compose.onNodeWithContentDescription(opener).performScrollTo().performClick()
        year(targetYear.toString())
        month(targetYear, targetMonth).performClick()
        compose.onNodeWithText("确定").performClick()
    }
}
