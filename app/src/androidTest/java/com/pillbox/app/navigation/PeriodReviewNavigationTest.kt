package com.pillbox.app.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.app.PillboxApp
import com.pillbox.app.PillboxApplication
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.period.BleedingPeriod
import com.pillbox.core.model.period.EnergyLevel
import com.pillbox.core.model.period.InMemoryPeriodStore
import com.pillbox.core.model.period.MoodLevel
import com.pillbox.core.model.period.PainLevel
import com.pillbox.core.model.period.PeriodRecords
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.model.period.PeriodStore
import com.pillbox.core.model.period.SleepLevel
import com.pillbox.core.model.period.SymptomDay
import com.pillbox.core.model.store.StorageState
import com.pillbox.core.testing.InMemoryFocusStore
import com.pillbox.core.testing.SampleData
import com.pillbox.feature.period.PeriodScreen
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PeriodReviewNavigationTest {
    @get:Rule val compose = createComposeRule()

    private val clock = FixedClock(SampleData.at(2026, 12, 31, 12, 0), SampleData.ZONE)
    private val leapDay = LocalDate.of(2024, 2, 29)
    private val full = SymptomDay(
        LocalDate.of(2026, 12, 8), PainLevel.MILD, MoodLevel.CALM, EnergyLevel.LOW, SleepLevel.NORMAL,
    )
    private val records = PeriodRecords(
        periods = listOf(SampleData.ongoingBleeding()),
        symptoms = listOf(
            SampleData.baseSymptom(),
            full,
            SymptomDay(leapDay, mood = MoodLevel.LOW),
            SymptomDay(full.date.minusYears(1), pain = PainLevel.SEVERE),
        ),
    )
    private val store = InMemoryPeriodStore(records)

    @Test
    fun filtersS6RespectsUnfilledValuesAndEditsTheWholeOriginalDayAtDoubleTextSize() {
        launch(large = true)
        show("有快记 2 天")
        show("筛选").performClick()
        show("痛经 · 已填 2 天")
        show("情绪 · 已填 1 天")
        show("精力 · 已填 1 天")
        show("睡眠 · 已填 1 天")
        option("精力，一般，0 天")
        option("睡眠，一般，1 天")
        option("痛经，无痛经，1 天")
        option("痛经，轻度痛经，1 天").performClick()
        show("痛经 · 轻度痛经 · 1 天")
        compose.onNodeWithText("12 月 7 日").assertDoesNotExist()
        show("筛选").performClick()
        option("痛经，轻度痛经，1 天").assertIsSelected()
        compose.onNodeWithText("关闭").performClick()
        show("12 月 8 日").performClick()
        for (value in listOf("痛经当前取值：轻度痛经", "情绪当前取值：平稳", "精力当前取值：偏低", "睡眠当前取值：一般")) {
            compose.onNodeWithContentDescription(value).performScrollTo().assertIsDisplayed()
        }
        assertEquals(records, store.records.value)
        option("痛经，中度痛经").performClick()
        closeSheet()
        compose.onNodeWithContentDescription("2026 年 12 月 8 日，周二，已记录出血").assertIsSelected()
        show("痛经 · 轻度痛经 · 0 天")
        show("本月没有符合筛选条件的快记。")
        show("清除筛选").performClick()
        show("12 月 7 日").performClick()
        option("痛经，无痛经").assertIsSelected().performClick()
        closeSheet()
        show("有快记 1 天")
        assertEquals(full.copy(pain = PainLevel.MODERATE), store.records.value.symptoms.single { it.date == full.date })
    }

    @Test
    fun cancelKeepsFilterAndDateWhileBothMonthEntrancesHandleLeapDayAndFuture() {
        launch()
        show("筛选").performClick()
        option("痛经，无痛经，1 天").performClick()
        chooseMonth("选择月历年月，2026 年 12 月", 2024, 2, cancel = true)
        show("痛经 · 无痛经 · 1 天")
        compose.onNodeWithContentDescription("2026 年 12 月 31 日，周四，今天，已记录出血").assertIsSelected()
        show("记症状").performClick()
        chooseMonth("选择快记年月，2026 年 12 月", 2024, 2)
        compose.onNodeWithContentDescription("情绪当前取值：低落").performScrollTo().assertIsDisplayed()
        assertEquals(records, store.records.value)
        option("痛经，轻度痛经").performClick()
        closeSheet()
        assertEquals(PainLevel.MILD, store.records.value.symptoms.single { it.date == leapDay }.pain)
        compose.onNodeWithText("清除筛选").assertDoesNotExist()
        compose.onNodeWithContentDescription("2024 年 2 月 29 日，周四").assertIsSelected()
        show("2024 年 2 月回顾")
        show("2 月 29 日 · 当前")

        chooseMonth("选择月历年月，2024 年 2 月", 2025, 12)
        show("筛选").performClick()
        option("痛经，重度痛经，1 天").performClick()
        show("12 月 8 日").performClick()
        compose.onNodeWithContentDescription("痛经当前取值：重度痛经").performScrollTo().assertIsDisplayed()
        chooseMonth("选择快记年月，2025 年 12 月", 2027, 1)
        compose.onNodeWithContentDescription("痛经，轻度痛经").assertDoesNotExist()
        compose.onNodeWithText("1 月 8 日还没到，未来日期不能提前填写快记。").assertIsDisplayed()
        closeSheet()
        show("本月没有出血或快记记录。")
        compose.onNodeWithText("快记历史").assertDoesNotExist()
        show("回到今天").performClick()
        compose.onNodeWithContentDescription("2026 年 12 月 31 日，周四，今天，已记录出血").assertIsSelected()
        show("有快记 2 天")
        compose.onNodeWithText("清除筛选").assertDoesNotExist()
    }

    @Test
    fun unavailableHistoryIsNotAnEmptyMonthAndRetryAndClearRefreshResults() {
        val delayed = object : PeriodStore {
            override val records = MutableStateFlow(PeriodRecords())
            override val storageState = MutableStateFlow(StorageState.LOAD_FAILED)
            override fun retry() {
                records.value = this@PeriodReviewNavigationTest.records
                storageState.value = StorageState.SAVED
            }
            override fun save(records: PeriodRecords): Boolean {
                this.records.value = records
                return true
            }
        }
        val app = ApplicationProvider.getApplicationContext<PillboxApplication>()
        val pills = PillboxService(clock, InMemoryPillboxStore())
        val period = PeriodService(clock, delayed)
        val focus = FocusService(clock, InMemoryFocusStore())
        compose.setContent { PillboxTheme { PillboxApp(app.storage, pills, period, focus, clock) } }
        val tab = PillboxTab.PERIOD
        compose.onNodeWithContentDescription("${tab.title}，${tab.description}").performClick()
        compose.onNodeWithText("本月没有出血或快记记录。").assertDoesNotExist()
        show("重试经期").performClick()
        show("筛选").performClick()
        option("睡眠，一般，1 天").performClick()
        show("睡眠 · 一般 · 1 天")
        compose.runOnIdle { period.onDataCleared() }
        show("本月没有出血或快记记录。")
        compose.onNodeWithText("筛选").assertDoesNotExist()
        compose.onNodeWithText("清除筛选").assertDoesNotExist()
        compose.onNodeWithText("12 月 8 日").assertDoesNotExist()
    }

    @Test
    fun adjacentDaysSwitchTheCalendarAndReviewWithoutChangingRecords() {
        launch()
        compose.onNodeWithText("回到今天").assertDoesNotExist()
        option("2027 年 1 月 1 日，周五").performClick()
        compose.onNodeWithContentDescription("选择月历年月，2027 年 1 月").assertExists()
        compose.onNodeWithContentDescription("2027 年 1 月 1 日，周五").assertIsSelected()
        show("2027年1月1日 周五")
        compose.onNodeWithText("记症状").assertDoesNotExist()
        compose.onNodeWithText("记录结束日").assertDoesNotExist()
        show("月度回顾").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        // 不再执行滚动，确认是页头入口将回顾带入视口。
        compose.onNodeWithText("2027 年 1 月回顾").assertIsDisplayed()
        compose.onNodeWithText("本月没有出血或快记记录。").assertIsDisplayed()

        val today = "2026 年 12 月 31 日，周四，今天，已记录出血"
        option(today).performClick()
        compose.onNodeWithContentDescription("选择月历年月，2026 年 12 月").assertExists()
        compose.onNodeWithContentDescription(today).assertIsSelected()
        show("月度回顾").performClick()
        compose.onNodeWithText("2026 年 12 月回顾").assertIsDisplayed()
        compose.onNodeWithText("有快记 2 天").assertIsDisplayed()
        assertEquals(records, store.records.value)
    }

    @Test
    fun movingOneColumnKeepsTheSelectedDayAndOpensItsOwnSymptoms() {
        launch(large = true)
        show("周一至周六")
        option("向后一列").performClick()
        show("周二至周日")
        option("向前一列").performClick()
        compose.onNodeWithContentDescription("2026 年 12 月 8 日，", substring = true)
            .performScrollTo().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).performClick()
        show("记症状").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithContentDescription("选择快记年月，2026 年 12 月").assertIsDisplayed()
        compose.onNodeWithContentDescription("痛经当前取值：轻度痛经").performScrollTo().assertIsDisplayed()
        for (description in listOf(
            "痛经，无痛经", "痛经，轻度痛经", "痛经，中度痛经", "痛经，重度痛经",
            "情绪，平稳", "情绪，低落", "情绪，烦躁",
            "精力，精力充沛", "精力，一般", "精力，偏低",
            "睡眠，睡眠好", "睡眠，一般", "睡眠，睡眠差",
        )) {
            option(description)
        }
        closeSheet()
        compose.onNodeWithContentDescription("2026 年 12 月 8 日，周二，已记录出血").assertIsSelected()
        assertEquals(records, store.records.value)
    }

    @Test
    fun phoneWidthFitsTheWholeWeekAndDateWhileChangingCalendarMode() {
        val day = LocalDate.of(2026, 12, 29)
        val period = PeriodService(clock, InMemoryPeriodStore())
        lateinit var inputMode: InputModeManager
        compose.setContent {
            inputMode = LocalInputModeManager.current
            // 按测试窗口换算密度，小设备也能容纳 360 dp 的目标视口。
            val density = LocalDensity.current
            BoxWithConstraints {
                val target = minOf(density.density, constraints.maxWidth / 360f)
                CompositionLocalProvider(LocalDensity provides Density(target, 1f)) {
                    PillboxTheme { PeriodScreen(period, today = day, modifier = Modifier.width(360.dp)) }
                }
            }
        }
        compose.onNodeWithContentDescription("2026 年 12 月 1 日，周二").assertIsDisplayed()
        compose.onNodeWithContentDescription("切换至周历").assertIsDisplayed()
        compose.onNodeWithContentDescription("向后一列").assertDoesNotExist()
        for (date in listOf("2026 年 12 月 28 日，周一", "2027 年 1 月 3 日，周日")) {
            compose.onNodeWithContentDescription(date).assertIsDisplayed()
                .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        }
        val lines = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("12月29日 周二")
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(lines) }
        assertEquals(1, lines.single().lineCount)
        compose.onNodeWithContentDescription("2026 年 12 月 28 日，周一").performClick()
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        for (view in listOf("周历", "月历")) {
            option("切换至$view").performSemanticsAction(SemanticsActions.RequestFocus)
                .assertIsFocused().performSemanticsAction(SemanticsActions.OnClick)
            val firstDay = compose.onNodeWithContentDescription("2026 年 12 月 1 日，周二")
            if (view == "周历") firstDay.assertDoesNotExist() else firstDay.assertExists()
            compose.onNodeWithContentDescription("2026 年 12 月 28 日，周一").assertIsSelected()
        }
        show("回到今天").performClick()
        compose.onNodeWithContentDescription("2026 年 12 月 29 日，周二，今天").assertIsSelected()
    }

    @Test
    fun largeEditorRevealsTheSelectedWeekOnOpenAndWhenSwitchingEndpoints() {
        val start = LocalDate.of(2026, 11, 30)
        val end = LocalDate.of(2026, 12, 29)
        val snapshot = PeriodRecords(periods = listOf(BleedingPeriod("range", start, end)))
        val rangeStore = InMemoryPeriodStore(snapshot)
        val period = PeriodService(clock, rangeStore)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                PillboxTheme { PeriodScreen(period, today = clock.today(), initialDate = end) }
            }
        }
        option("编辑出血记录").performClick()
        val endCell = compose.onNodeWithContentDescription("编辑日期，2026 年 12 月 29 日，周二")
        endCell.assertIsSelected().assertIsDisplayed()
        show("开始  11 月 30 日").performClick()
        compose.onNodeWithContentDescription("编辑日期，2026 年 11 月 30 日，周一")
            .assertIsSelected().assertIsDisplayed()
        show("结束  12 月 29 日").performClick()
        endCell.assertIsSelected().assertIsDisplayed()
        compose.onNodeWithText("保存修改").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("取消").assertIsDisplayed().performClick()
        assertEquals(snapshot, rangeStore.records.value)
    }

    @Test
    fun clockRollbackKeepsPreviouslyRecordedFutureDateReadOnly() {
        val date = clock.today().plusDays(1)
        val snapshot = PeriodRecords(
            periods = listOf(BleedingPeriod("after-clock-change", date, date)),
        )
        val rolledBack = InMemoryPeriodStore(snapshot)
        val period = PeriodService(clock, rolledBack)
        compose.setContent {
            PillboxTheme { PeriodScreen(period = period, today = clock.today(), initialDate = date) }
        }
        show("未来日期的已有记录仅供查看。")
        compose.onNodeWithContentDescription("编辑出血记录").assertDoesNotExist()
        compose.onNodeWithText("记录结束日").assertDoesNotExist()
        compose.onNodeWithText("删除").assertDoesNotExist()
        assertEquals(snapshot, rolledBack.records.value)
    }

    private fun launch(large: Boolean = false) {
        val period = PeriodService(clock, store)
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides if (large) Density(density.density, 2f) else density) {
                Box(if (large) Modifier.widthIn(max = 320.dp) else Modifier) {
                    PillboxTheme { PeriodScreen(period = period, today = clock.today()) }
                }
            }
        }
    }

    private fun show(text: String) = compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()

    private fun option(description: String) = compose.onNodeWithContentDescription(description)
        .performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)

    private fun closeSheet() {
        compose.onNodeWithContentDescription("关闭状态快记").assertIsDisplayed().performClick()
    }

    private fun chooseMonth(opener: String, year: Int, month: Int, cancel: Boolean = false) {
        val button = compose.onNodeWithContentDescription(opener)
        if (opener.startsWith("选择月历")) button.performScrollTo()
        button.assertIsDisplayed().performClick()
        compose.onNode(hasSetTextAction()).performScrollTo().performTextReplacement(year.toString())
        compose.onNodeWithContentDescription("$year 年 $month 月").performScrollTo().performClick()
        compose.onNodeWithText(if (cancel) "取消" else "确定").performClick()
    }
}
