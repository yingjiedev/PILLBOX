package com.pillbox.app.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasSetTextAction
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
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillboxService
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
        compose.onNodeWithContentDescription("2026 年 12 月 8 日，周二，已记录出血").assertIsSelected()
        for (value in listOf("痛经当前取值：轻度痛经", "情绪当前取值：平稳", "精力当前取值：偏低", "睡眠当前取值：一般")) {
            compose.onNodeWithContentDescription(value).performScrollTo().assertIsDisplayed()
        }
        assertEquals(records, store.records.value)
        show("中度").performClick()
        show("痛经 · 轻度痛经 · 0 天")
        show("本月没有符合筛选条件的快记。")
        show("清除筛选").performClick()
        show("12 月 7 日").performClick()
        show("清除痛经").performClick()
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
        chooseMonth("选择快记年月，2026 年 12 月", 2024, 2)
        compose.onNodeWithText("清除筛选").assertDoesNotExist()
        compose.onNodeWithContentDescription("2024 年 2 月 29 日，周四").assertIsSelected()
        show("2024 年 2 月回顾")
        show("2 月 29 日 · 当前")
        compose.onNodeWithContentDescription("情绪当前取值：低落").performScrollTo().assertIsDisplayed()
        assertEquals(records, store.records.value)
        show("轻度").performClick()
        assertEquals(PainLevel.MILD, store.records.value.symptoms.single { it.date == leapDay }.pain)

        chooseMonth("选择月历年月，2024 年 2 月", 2025, 12)
        show("筛选").performClick()
        option("痛经，重度痛经，1 天").performClick()
        show("12 月 8 日").performClick()
        compose.onNodeWithContentDescription("痛经当前取值：重度痛经").performScrollTo().assertIsDisplayed()
        chooseMonth("选择快记年月，2025 年 12 月", 2027, 1)
        show("本月没有出血或快记记录。")
        compose.onNodeWithText("快记历史").assertDoesNotExist()
        compose.onNodeWithText("轻度").assertDoesNotExist()
        show("1 月 8 日还没到，未来日期不能提前填写快记。")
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
    fun movingOneColumnKeepsTheSelectedDayAndOpensItsOwnSymptoms() {
        launch(large = true)
        show("查看完整月历").performClick()
        option("向前一列").performClick()
        compose.onNodeWithContentDescription("2026 年 12 月 8 日，", substring = true)
            .performScrollTo().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).performClick()
        show("记症状").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("2026 年 12 月 8 日").assertIsDisplayed()
        compose.onNodeWithContentDescription("痛经当前取值：轻度痛经").performScrollTo().assertIsDisplayed()
        assertEquals(records, store.records.value)
    }

    @Test
    fun clockRollbackKeepsPreviouslyRecordedFutureDateReadOnly() {
        val date = clock.today().plusDays(1)
        val snapshot = PeriodRecords(
            periods = listOf(com.pillbox.core.model.period.BleedingPeriod("after-clock-change", date, date)),
        )
        val rolledBack = InMemoryPeriodStore(snapshot)
        val period = PeriodService(clock, rolledBack)
        compose.setContent {
            PillboxTheme { PeriodScreen(period = period, today = clock.today(), initialDate = date) }
        }
        show("未来日期的已有记录仅供查看。")
        compose.onNodeWithText("编辑").assertDoesNotExist()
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

    private fun chooseMonth(opener: String, year: Int, month: Int, cancel: Boolean = false) {
        compose.onNodeWithContentDescription(opener).performScrollTo().performClick()
        compose.onNode(hasSetTextAction()).performScrollTo().performTextReplacement(year.toString())
        compose.onNodeWithContentDescription("$year 年 $month 月").performScrollTo().performClick()
        compose.onNodeWithText(if (cancel) "取消" else "确定").performClick()
    }
}
