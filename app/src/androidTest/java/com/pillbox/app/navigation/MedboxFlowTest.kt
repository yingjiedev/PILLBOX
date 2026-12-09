package com.pillbox.app.navigation

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.app.PillboxApp
import com.pillbox.app.PillboxApplication
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.period.InMemoryPeriodStore
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.testing.InMemoryFocusStore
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
    fun createsAnOpenedPackAndShowsMarkAndUndoOnToday() {
        launchAt("2026-12-07T02:00:00Z")
        compose.onNodeWithText("还没有设置药板").assertIsDisplayed()
        openTab(PillboxTab.MEDBOX)
        tap("建立药板")
        compose.onNodeWithText("当天粒序（1–28）").performTextReplacement("13")
        tap("保存药板")

        tap("今天 · 第 13 粒 · 未记录")
        tap("标记已服用")
        compose.onNodeWithText("实际服用 2026-12-07 10:00:00").assertIsDisplayed()
        tap("关闭")
        openTab(PillboxTab.TODAY)
        compose.onNodeWithText("第 13 粒").assertIsDisplayed()
        compose.onNodeWithText("已服用").assertIsDisplayed()

        openTab(PillboxTab.MEDBOX)
        tap("今天 · 第 13 粒 · 已服用")
        tap("撤销记录")
        tap("关闭")
        openTab(PillboxTab.TODAY)
        compose.onNodeWithText("未记录").assertIsDisplayed()
    }

    @Test
    fun backfillsAndCorrectsActualTimeThroughThePlanDate() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13)
        openTab(PillboxTab.MEDBOX)
        // 点阵里的每一粒由读屏描述定位：粒序、日期、类型与状态在同一个节点上。
        compose.onNodeWithContentDescription("第 12 粒", substring = true)
            .performScrollTo()
            .performClick()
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
    fun confirmsNextPackAndOpensPreviousPackOnItsDateRoute() {
        launchAt("2026-12-22T02:00:00Z", startingIndex = 28)
        openTab(PillboxTab.MEDBOX)
        compose.onNodeWithText("确认下一板").performScrollTo().performClick()
        compose.onNodeWithText("下一板第 1 粒日期").assertIsDisplayed()
        tap("保存药板")
        compose.onNodeWithText("2026-11-25 至 2026-12-22").performScrollTo().performClick()
        compose.onNodeWithText("计划日期 2026-11-25").assertIsDisplayed()
        compose.onNodeWithText("补记服药").assertDoesNotExist()
        tap("关闭")
        compose.onNodeWithContentDescription(tabDescription(PillboxTab.MEDBOX)).assertIsSelected()
        tap("返回当前药板")
        compose.onNodeWithText("2026-12-23 至 2027-01-19").performScrollTo().assertIsDisplayed()
        assertEquals(2, store.records.value.boards.size)
    }

    @Test
    fun rolloverOnTheLastDayStillRecordsTheFinalPill() {
        launchAt("2026-12-22T02:00:00Z", startingIndex = 28)
        openTab(PillboxTab.MEDBOX)
        compose.onNodeWithText("确认下一板").performScrollTo().performClick()
        tap("保存药板")

        // 新板成为当前板；今天的最后一粒仍属于上一板，通过「今天」入口补记。
        tap("今天 · 第 28 粒 · 未记录")
        tap("标记已服用")
        compose.onNodeWithText("实际服用 2026-12-22 10:00:00").assertIsDisplayed()
        tap("关闭")
        assertEquals(LocalDate.parse("2026-12-22"), store.records.value.logs.single().date)
    }

    private fun launchAt(instant: String, startingIndex: Int? = null) {
        val clock = FixedClock(Instant.parse(instant), ZoneId.of("Asia/Shanghai"))
        val pillbox = PillboxService(clock, store)
        val focus = FocusService(clock, InMemoryFocusStore())
        startingIndex?.let { pillbox.createBoard(clock.today(), it) }
        compose.setContent {
            PillboxTheme {
                PillboxApp(
                    storage = app.storage,
                    pillbox = pillbox,
                    period = PeriodService(clock, InMemoryPeriodStore()),
                    focus = focus,
                    medicationClock = clock,
                )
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
