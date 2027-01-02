package com.pillbox.app.navigation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.app.PillboxApp
import com.pillbox.app.PillboxApplication
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillBoard
import com.pillbox.core.model.medbox.PillboxRecords
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.period.BleedingPeriod
import com.pillbox.core.model.period.InMemoryPeriodStore
import com.pillbox.core.model.period.PeriodRecords
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.testing.InMemoryFocusStore
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 经期日期估算的界面流程。
 *
 * 对应 Issue #11 的验收条件：
 * 足够记录时以日期范围展示估算并说明依据；
 * 实际出血与估算使用不同样式和读屏文案；
 * 补录、删除记录和服药计划变化后重算。
 */
@RunWith(AndroidJUnit4::class)
class PeriodEstimateFlowTest {

    @get:Rule
    val compose = createComposeRule()

    private val periodStore = InMemoryPeriodStore()
    private val pillboxStore = InMemoryPillboxStore()

    private val app: PillboxApplication = ApplicationProvider.getApplicationContext()

    /** 三次周期长度均为 28 天的历史记录。 */
    private fun stableHistory(): List<BleedingPeriod> = listOf(
        BleedingPeriod("bl_1", LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 5)),
        BleedingPeriod("bl_2", LocalDate.of(2026, 9, 29), LocalDate.of(2026, 10, 3)),
        BleedingPeriod("bl_3", LocalDate.of(2026, 10, 27), LocalDate.of(2026, 10, 31)),
        BleedingPeriod("bl_4", LocalDate.of(2026, 11, 24), LocalDate.of(2026, 11, 28)),
    )

    @Test
    fun emptyHomeCardsOpenTheCalendarAndTimer() {
        launch(emptyList())
        tap("记录出血")
        compose.onNodeWithContentDescription("2026 年 12 月 1 日，周二").assertExists()
        compose.onNodeWithText("该日没有出血记录。").performScrollTo().assertIsDisplayed()
        openTab(PillboxTab.TODAY)
        openTab(PillboxTab.FOCUS)
        compose.onNodeWithText("开始专注").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun decemberDaysHaveIndividualTouchTargetsAndNoPhaseClaims() {
        launch(emptyList())
        compose.onNodeWithText("卵泡期", substring = true).assertDoesNotExist()
        openTab(PillboxTab.FOCUS)
        compose.onNodeWithText("卵泡期", substring = true).assertDoesNotExist()
        openTab(PillboxTab.PERIOD)
        compose.onNodeWithText("激素趋势", substring = true).assertDoesNotExist()
        for (day in 1..31) {
            compose.onNodeWithContentDescription("2026 年 12 月 $day 日，", substring = true)
                .assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp)
        }
        tapDay("2026 年 12 月 6 日，周日")
        compose.onNodeWithText("12月6日 周日").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("记录开始日").performScrollTo().assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun crossMonthRecordCanBeClosedAndDeletedFromTheCalendar() {
        launch(emptyList())
        openTab(PillboxTab.PERIOD)
        previousMonth()
        tapDay("2026 年 11 月 29 日，周日")
        tap("记录开始日")
        tap("回到今天")
        tapDay("2026 年 12 月 2 日，周三，已记录出血")
        compose.onNodeWithText("12月2日 周三").performScrollTo().assertIsDisplayed()
        tap("记录结束日")
        compose.onNodeWithText("实际出血 2 天").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("11 月 29 日 – 12 月 2 日 · 共 4 天").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("2026 年 12 月 3 日，周四").assertExists()
        openTab(PillboxTab.TODAY)
        compose.onNodeWithText("11月29日 至 12月2日").performScrollTo().assertIsDisplayed()
        openTab(PillboxTab.PERIOD)
        tapDay("2026 年 12 月 1 日，周二，已记录出血")
        compose.onNodeWithContentDescription("编辑出血记录").performScrollTo().performClick()
        tap("仍在进行")
        compose.onNodeWithText("保存修改").performClick()
        tap("记录结束日")
        compose.onNodeWithText("实际出血 1 天").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("2026 年 12 月 2 日，周三").assertExists()
        openTab(PillboxTab.TODAY)
        compose.onNodeWithText("11月29日 至 12月1日").performScrollTo().assertIsDisplayed()
        openTab(PillboxTab.PERIOD)
        tapDay("2026 年 12 月 1 日，周二，已记录出血")
        deleteSelectedInterval()
        compose.onNodeWithContentDescription("2026 年 12 月 1 日，周二").assertExists()
        previousMonth()
        compose.onNodeWithContentDescription("2026 年 11 月 29 日，周日").assertExists()
        compose.onNodeWithText("实际出血 0 天").performScrollTo().assertIsDisplayed()
        openTab(PillboxTab.TODAY)
        compose.onNodeWithText("暂无出血记录").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun ongoingBleedingAndLeapDayUseCalendarDates() {
        val current = BleedingPeriod("bl_2", LocalDate.parse("2026-12-06"), null)
        launch(listOf(current))
        openTab(PillboxTab.PERIOD)
        compose.onNodeWithText("出血第 2 天").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("12月6日开始").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("选择结束日").performScrollTo().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithContentDescription("2026 年 12 月 7 日，周一，今天，已记录出血").assertExists()
        repeat(14) {
            compose.onNodeWithContentDescription("下个月").performScrollTo().performClick()
        }
        compose.onNodeWithContentDescription("2028 年 2 月 29 日，周二").assertExists()
        tap("回到今天")
        compose.onNodeWithContentDescription("2026 年 12 月 31 日，周四").assertExists()
    }

    @Test
    fun bleedingDatesContinueIntoJanuary() {
        val interval = BleedingPeriod("bl_3", LocalDate.parse("2026-12-29"), LocalDate.parse("2027-01-03"))
        launch(listOf(interval), "2027-01-04T09:30:00+08:00")
        openTab(PillboxTab.PERIOD)
        compose.onNodeWithContentDescription("2027 年 1 月 3 日，周日，已记录出血").assertExists()
        previousMonth()
        compose.onNodeWithContentDescription("2026 年 12 月 31 日，周四，已记录出血").assertExists()
        tap("回到今天")
        compose.onNodeWithContentDescription("2027 年 1 月 1 日，周五，已记录出血").assertExists()
    }

    @Test
    fun showsEstimateRangeAndItsBasis() {
        launch(stableHistory())
        openTab(PillboxTab.PERIOD)

        // 估算以日期范围展示，并说明参考了哪些历史记录。
        compose.onNodeWithText("下次出血估算").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("预计下次出血：12 月 21 日 – 12 月 23 日").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("估算依据：参考 3 个周期，周期长度 28 到 28 天")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun estimatedDayAndRecordedDayUseDifferentReadout() {
        launch(stableHistory())
        openTab(PillboxTab.PERIOD)

        // 12-22 落在估算区间内，但不是实际出血记录。
        compose.onNodeWithContentDescription("2026 年 12 月 22 日，周二，估算可能开始出血")
            .performScrollTo()
            .assertIsDisplayed()
        compose.onNodeWithText("实际出血 0 天").performScrollTo().assertIsDisplayed()

        // 11-24 是实际记录过的出血日，读屏文案与估算不同。
        previousMonth()
        compose.onNodeWithContentDescription("2026 年 11 月 24 日，周二，已记录出血")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun backfillingARecordUpdatesTheEstimate() {
        launch(stableHistory())
        openTab(PillboxTab.PERIOD)

        compose.onNodeWithText("预计下次出血：12 月 21 日 – 12 月 23 日").performScrollTo().assertIsDisplayed()

        // 补录一次更早的出血：周期样本变多，依据随之改变。
        repeat(4) { previousMonth() }
        tapDay("2026 年 8 月 4 日，周二")
        tap("记录开始日")

        compose.onNodeWithContentDescription("估算依据：参考 4 个周期，周期长度 28 到 28 天")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun deletingARecordDropsBackToInsufficientHistory() {
        launch(stableHistory())
        openTab(PillboxTab.PERIOD)

        compose.onNodeWithText("下次出血估算").performScrollTo().assertIsDisplayed()

        // 删掉一段后只剩两个周期样本，不足以给出估算。
        previousMonth()
        tapDay("2026 年 11 月 24 日，周二，已记录出血")
        deleteSelectedInterval()

        compose.onNodeWithText("记录不足，暂不估算。").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun startingMedicationSwitchesToRecordFirstWording() {
        launch(stableHistory())
        openTab(PillboxTab.PERIOD)

        compose.onNodeWithText("预计下次出血：12 月 21 日 – 12 月 23 日").performScrollTo().assertIsDisplayed()

        // 建立药板后进入服药期间：不再给日期范围，只说明以实际记录为主。
        pillboxStore.save(
            PillboxRecords(
                boards = listOf(
                    PillBoard(
                        id = "brd_a",
                        startDate = LocalDate.of(2026, 11, 25),
                        createdAt = Instant.parse("2026-11-25T09:00:00+08:00"),
                    ),
                ),
                currentBoardId = "brd_a",
            ),
        )

        compose.onNodeWithText("服药期间暂不估算。").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("服药期间以实际记录为准，不再显示估算范围，也不代表用药效果或避孕结论。")
            .performScrollTo()
            .assertIsDisplayed()
        // 月历上不再出现估算标记。
        compose.onNodeWithContentDescription("2026 年 12 月 22 日，周二，估算可能开始出血")
            .assertDoesNotExist()
    }

    /** 启动应用；经期与药盒都用内存态存储。 */
    private fun launch(periods: List<BleedingPeriod>, instant: String = "2026-12-07T09:30:00+08:00") {
        val clock = FixedClock(Instant.parse(instant), ZoneId.of("Asia/Shanghai"))
        val pillbox = PillboxService(clock, pillboxStore)
        // 先写入记录，再启动界面，避免先闪出「记录不足」。
        periodStore.save(PeriodRecords(periods = periods))
        compose.setContent {
            PillboxTheme {
                PillboxApp(
                    storage = app.storage,
                    pillbox = pillbox,
                    period = PeriodService(clock, periodStore, medication = pillbox),
                    focus = FocusService(clock, InMemoryFocusStore()),
                    medicationClock = clock,
                )
            }
        }
    }

    /** 切到上个月。 */
    private fun previousMonth() {
        compose.onNodeWithContentDescription("上个月").performScrollTo().performClick()
    }

    /** 删除选中日期上的出血区间：先从编辑面板删除，再确认对话框。 */
    private fun deleteSelectedInterval() {
        compose.onNodeWithContentDescription("编辑出血记录").performScrollTo().performClick()
        tap("删除这段记录")
        compose.onNodeWithText("删除这段出血记录？").assertIsDisplayed()
        // 确认按钮在对话框内，用祖先限定避免选中背景里的同名按钮。
        compose.onNode(hasText("删除") and hasAnyAncestor(isDialog())).performClick()
    }

    private fun openTab(tab: PillboxTab) {
        compose.onNodeWithContentDescription(tab.title + "，" + tab.description).performClick()
    }

    private fun tap(text: String) {
        compose.onNodeWithText(text).performScrollTo().performClick()
    }

    private fun tapDay(description: String) {
        compose.onNodeWithContentDescription("上个月").performScrollTo()
        compose.onNodeWithContentDescription(description).performScrollTo().performClick()
    }
}
