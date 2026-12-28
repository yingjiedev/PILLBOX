package com.pillbox.app.navigation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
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
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.period.EnergyLevel
import com.pillbox.core.model.period.InMemoryPeriodStore
import com.pillbox.core.model.period.MoodLevel
import com.pillbox.core.model.period.PainLevel
import com.pillbox.core.model.period.PeriodRecords
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.model.period.SleepLevel
import com.pillbox.core.model.period.SymptomDay
import com.pillbox.core.testing.InMemoryFocusStore
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 经期快记的界面流程。
 *
 * 对应 Issue #7 的验收条件：每项可单独填写、编辑与清除；
 * 「未填写」与「无痛经」在界面上可区分；
 * 切换日期显示对应记录，历史日期可补记。
 */
@RunWith(AndroidJUnit4::class)
class PeriodSymptomFlowTest {

    @get:Rule
    val compose = createComposeRule()

    private val periodStore = InMemoryPeriodStore()
    private val pillboxStore = InMemoryPillboxStore()

    private val app: PillboxApplication = ApplicationProvider.getApplicationContext()

    @Test
    fun fillsAndClearsOneSymptomWithoutTouchingTheOthers() {
        launchAt("2026-12-07T02:00:00Z")
        openTab(PillboxTab.PERIOD)

        // 四项初始都是未填写。
        assertValue("痛经", "未填写")
        assertValue("情绪", "未填写")

        // 主动选择「无痛经」。
        val choice = compose.onNodeWithText("无痛经").performScrollTo()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        val initialTop = choice.fetchSemanticsNode().positionInRoot.y
        choice.performClick()
        // 首次填写会让上方的月度回顾增加历史记录，操作区仍应停留在原位置。
        choice.assertIsSelected().assertIsDisplayed()
        assertEquals(initialTop, choice.fetchSemanticsNode().positionInRoot.y, 1f)
        assertValue("痛经", "无痛经")
        // 其余三项不受影响。
        assertValue("情绪", "未填写")
        assertValue("精力", "未填写")
        assertValue("睡眠", "未填写")

        // 再补填情绪，其余项不受影响。
        tap("烦躁")
        assertValue("情绪", "烦躁")
        assertValue("痛经", "无痛经")

        // 清除痛经后回到未填写，情绪保留。
        tap("清除痛经")
        assertValue("痛经", "未填写")
        assertValue("情绪", "烦躁")

        val symptom = periodStore.records.value.symptoms.single()
        assertNull(symptom.pain)
        assertEquals(MoodLevel.IRRITABLE, symptom.mood)
    }

    @Test
    fun switchingDateShowsThatDaysOwnRecord() {
        val december8 = SymptomDay(
            LocalDate.parse("2026-12-08"),
            pain = PainLevel.MILD,
            mood = MoodLevel.CALM,
            energy = EnergyLevel.LOW,
            sleep = SleepLevel.NORMAL,
        )
        periodStore.save(PeriodRecords(symptoms = listOf(december8)))
        launchAt("2026-12-08T02:00:00Z")
        openTab(PillboxTab.PERIOD)

        tapDay("2026 年 12 月 7 日，周一")
        tap("无痛经")
        assertValue("痛经", "无痛经")

        // 切到前一天：那一项应回到未填写，不串用 12-07 的记录。
        tapDay("2026 年 12 月 6 日，周日")
        assertValue("痛经", "未填写")

        // 从回顾打开最新快记，再从历史切回前一天。
        compose.onNodeWithText("有快记 2 天").performScrollTo().assertIsDisplayed()
        tap("查看 12 月 8 日的快记")
        compose.onNodeWithContentDescription("2026 年 12 月 8 日，周二，今天").assertIsSelected()
        assertValue("痛经", "轻度痛经")
        assertValue("情绪", "平稳")
        assertValue("精力", "偏低")
        assertValue("睡眠", "一般")
        tap("12 月 7 日")
        compose.onNodeWithText("12 月 7 日 · 当前").assertIsSelected()
        assertValue("痛经", "无痛经")
        assertValue("情绪", "未填写")
        assertValue("精力", "未填写")
        assertValue("睡眠", "未填写")
    }

    @Test
    fun backfillsAPastDateAndKeepsItInHistory() {
        launchAt("2026-12-07T02:00:00Z")
        openTab(PillboxTab.PERIOD)

        // 补记 11-30：先切到上个月。
        compose.onNodeWithContentDescription("上个月").performScrollTo().performClick()
        tapDay("2026 年 11 月 30 日，周一")
        tap("中度")

        // 记录写入库中，且能在历史里回看。
        val backfilled = periodStore.records.value.symptoms.single()
        assertEquals(LocalDate.parse("2026-11-30"), backfilled.date)
        assertEquals(PainLevel.MODERATE, backfilled.pain)
        compose.onNodeWithText("快记历史").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("下个月").performScrollTo().performClick()
        compose.onNodeWithText("有快记 0 天").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("快记历史").assertDoesNotExist()
        compose.onNodeWithContentDescription("上个月").performScrollTo().performClick()
        compose.onNodeWithText("有快记 1 天").performScrollTo().assertIsDisplayed()
        tap("查看 11 月 30 日的快记")
        compose.onNodeWithText("11 月 30 日 · 当前").assertIsSelected()
        assertValue("痛经", "中度痛经")
    }

    /** 断言某一项当前显示的取值。 */
    private fun assertValue(field: String, value: String) {
        compose.onNodeWithContentDescription("${field}当前取值：$value")
            .performScrollTo()
            .assertIsDisplayed()
    }

    private fun launchAt(instant: String) {
        val clock = FixedClock(Instant.parse(instant), ZoneId.of("Asia/Shanghai"))
        compose.setContent {
            PillboxTheme {
                PillboxApp(
                    storage = app.storage,
                    pillbox = PillboxService(clock, pillboxStore),
                    period = PeriodService(clock, periodStore),
                    focus = FocusService(clock, InMemoryFocusStore()),
                    medicationClock = clock,
                )
            }
        }
    }

    private fun openTab(tab: PillboxTab) {
        compose.onNodeWithContentDescription("${tab.title}，${tab.description}").performClick()
        if (tab == PillboxTab.PERIOD && compose.onAllNodesWithText("查看完整月历").fetchSemanticsNodes().isNotEmpty()) {
            tap("查看完整月历")
        }
    }

    private fun tap(text: String) {
        compose.onNodeWithText(text).performScrollTo().performClick()
    }

    private fun tapDay(description: String) {
        // 从快记面板回到月历，再在窄屏的横向网格内找到目标日期。
        compose.onNodeWithContentDescription("上个月").performScrollTo()
        compose.onNodeWithContentDescription(description).performScrollTo().performClick()
    }
}
