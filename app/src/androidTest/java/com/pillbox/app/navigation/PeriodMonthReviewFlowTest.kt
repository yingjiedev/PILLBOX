package com.pillbox.app.navigation

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.period.BleedingPeriod
import com.pillbox.core.model.period.InMemoryPeriodStore
import com.pillbox.core.model.period.PeriodRecords
import com.pillbox.core.model.period.PeriodService
import com.pillbox.feature.period.PeriodScreen
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PeriodMonthReviewFlowTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun weekAndRangeEditorKeepDateDraftLocalUntilSaved() {
        val start = LocalDate.of(2026, 12, 1)
        launch(PeriodRecords(periods = listOf(BleedingPeriod("range", start, start.plusDays(5)))))
        compose.onNodeWithContentDescription("切换至周历").performScrollTo().performClick()
        tap("查看 12 月 6 日的出血记录")
        compose.onNodeWithContentDescription("2026 年 12 月 6 日，周日，已记录出血").assertIsSelected()
        openEditor()
        val earlier = compose.onNodeWithContentDescription("编辑日期，2026 年 12 月 4 日，周五")
        earlier.performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("共 4 天").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("取消").performClick()
        assertReview("2026 年 12 月", bleeding = 6, symptoms = 0)
        openEditor()
        earlier.performScrollTo().performClick()
        compose.onNodeWithText("保存修改").performClick()
        assertReview("2026 年 12 月", bleeding = 4, symptoms = 0)
        compose.onNodeWithContentDescription("2026 年 12 月 4 日，周五，已记录出血").assertIsSelected()
    }

    @Test
    fun switchesMonthsAndOpensTheOriginalBleedingDate() {
        launch(PeriodRecords(periods = listOf(
            BleedingPeriod("BL-1", LocalDate.parse("2026-11-29"), LocalDate.parse("2026-12-02")),
        )))

        assertReview("2026 年 12 月", bleeding = 2, symptoms = 0)
        tap("查看 12 月 2 日的出血记录")
        compose.onNodeWithText("12月2日 周三").assertIsDisplayed()
        compose.onNodeWithContentDescription("2026 年 12 月 2 日，周三，已记录出血").assertIsSelected()

        moveMonth("上个月")
        assertReview("2026 年 11 月", bleeding = 2, symptoms = 0)
        tap("查看 11 月 30 日的出血记录")
        compose.onNodeWithText("11月30日 周一").assertIsDisplayed()
        compose.onNodeWithContentDescription("2026 年 11 月 30 日，周一，已记录出血").assertIsSelected()

        moveMonth("下个月")
        moveMonth("下个月")
        assertReview("2027 年 1 月", bleeding = 0, symptoms = 0)
        compose.onNodeWithText("本月没有出血或快记记录。").assertIsDisplayed()
        compose.onNodeWithText("查看", substring = true).assertDoesNotExist()
    }

    @Test
    fun deletingAnOngoingIntervalKeepsTheSharedDayAndRetargetsTheReview() {
        // 12 月 2 日同时属于跨月区间和持续中的区间，快记独立保留。
        launch(PeriodRecords(periods = listOf(
            BleedingPeriod("BL-1", LocalDate.parse("2026-11-29"), LocalDate.parse("2026-12-02")),
            BleedingPeriod("overlap", LocalDate.parse("2026-12-02")),
        )))
        editSymptom("痛经，无痛经")
        assertReview("2026 年 12 月", bleeding = 7, symptoms = 1)
        moveMonth("下个月")
        assertReview("2027 年 1 月", bleeding = 0, symptoms = 0)
        moveMonth("上个月")
        compose.onNodeWithContentDescription("2026 年 12 月 1 日，周二，已记录出血")
            .performScrollTo().performClick()
        tap("查看 12 月 7 日的出血记录")
        compose.onNodeWithContentDescription("2026 年 12 月 7 日，周一，今天，已记录出血").assertIsSelected()
        compose.onNodeWithText("出血第 6 天").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("12月2日开始").performScrollTo().assertIsDisplayed()
        openEditor()
        tap("删除这段记录")
        compose.onNode(hasText("删除") and hasAnyAncestor(isDialog())).performClick()

        assertReview("2026 年 12 月", bleeding = 2, symptoms = 1)
        compose.onNodeWithText("查看 12 月 7 日的出血记录").assertDoesNotExist()
        compose.onNodeWithContentDescription("2026 年 12 月 7 日，周一，今天").assertIsSelected()
        tap("查看 12 月 2 日的出血记录")
        compose.onNodeWithContentDescription("2026 年 12 月 2 日，周三，已记录出血").assertIsSelected()
        compose.onNodeWithText("11 月 29 日 – 12 月 2 日 · 共 4 天").performScrollTo().assertIsDisplayed()
        tap("查看 12 月 7 日的快记")
        compose.onNodeWithContentDescription("痛经，无痛经").assertIsSelected()
        closeSheet()
        compose.onNodeWithText("12 月 7 日 · 当前").assertIsSelected()
    }

    @Test
    fun symptomEditsRecomputeCountsAndActionsFollowTheRecordedDate() {
        launch(PeriodRecords())

        editSymptom("痛经，无痛经")
        assertReview("2026 年 12 月", bleeding = 0, symptoms = 1)
        editSymptom("情绪，烦躁")
        assertReview("2026 年 12 月", bleeding = 0, symptoms = 1)

        moveMonth("上个月")
        assertReview("2026 年 11 月", bleeding = 0, symptoms = 0)
        moveMonth("下个月")
        compose.onNodeWithContentDescription("2026 年 12 月 6 日，周日").performScrollTo().performClick()
        val shortcut = compose.onNodeWithText("查看 12 月 7 日的快记")
        shortcut.performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithContentDescription("选择快记年月，2026 年 12 月").assertIsDisplayed()
        compose.onNodeWithContentDescription("痛经，无痛经").assertIsSelected().performScrollTo().performClick()
        compose.onNodeWithContentDescription("情绪，烦躁").assertIsSelected()
        closeSheet()
        compose.onNodeWithContentDescription("2026 年 12 月 7 日，周一，今天").assertIsSelected()
        compose.onNodeWithText("12 月 7 日 · 当前").assertIsSelected()

        assertReview("2026 年 12 月", bleeding = 0, symptoms = 1)
        editSymptom("情绪，烦躁")
        assertReview("2026 年 12 月", bleeding = 0, symptoms = 0)
        compose.onNodeWithText("查看 12 月 7 日的快记").assertDoesNotExist()
        compose.onNodeWithText("快记历史").assertDoesNotExist()
    }

    private fun launch(records: PeriodRecords) {
        val clock = FixedClock(Instant.parse("2026-12-07T02:00:00Z"), ZoneId.of("Asia/Shanghai"))
        val period = PeriodService(clock, InMemoryPeriodStore(records))
        compose.setContent {
            PillboxTheme { PeriodScreen(period = period, today = clock.today()) }
        }
    }

    private fun openEditor() {
        compose.onNodeWithContentDescription("编辑出血记录").performScrollTo().performClick()
    }

    private fun editSymptom(description: String) {
        tap("记症状")
        compose.onNodeWithContentDescription(description).performScrollTo().performClick()
        closeSheet()
    }

    private fun closeSheet() {
        compose.onNodeWithContentDescription("关闭状态快记").performClick()
    }

    private fun assertReview(month: String, bleeding: Int, symptoms: Int) {
        compose.onNodeWithText("${month}回顾")
            .performScrollTo()
            .assertIsDisplayed()
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
            .assert(hasText("实际出血 $bleeding 天") and hasText("有快记 $symptoms 天"))
    }

    private fun moveMonth(description: String) {
        compose.onNodeWithContentDescription(description).performScrollTo().performClick()
    }

    private fun tap(text: String) {
        compose.onNodeWithText(text).performScrollTo().performClick()
    }
}
