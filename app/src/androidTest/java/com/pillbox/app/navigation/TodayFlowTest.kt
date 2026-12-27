package com.pillbox.app.navigation

import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.app.PillboxApp
import com.pillbox.app.PillboxApplication
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillboxRecords
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.period.InMemoryPeriodStore
import com.pillbox.core.model.period.PeriodRecords
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.model.reminder.ReminderSettings
import com.pillbox.core.testing.InMemoryFocusStore
import com.pillbox.core.testing.SampleData
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 今日页的关键流程。
 *
 * 覆盖 Issue #9 的验收条件：打卡与撤销、三类摘要、加号入口与药板缩略图入口。
 */
@RunWith(AndroidJUnit4::class)
class TodayFlowTest {

    @get:Rule
    val compose = createComposeRule()

    private val store = InMemoryPillboxStore(
        PillboxRecords(
            reminderSettings = ReminderSettings(enabled = true, time = LocalTime.of(21, 0)),
        ),
    )

    private val app: PillboxApplication = ApplicationProvider.getApplicationContext()

    @Test
    fun withoutBoardTheTodayPageOffersSetup() {
        launchAt("2026-12-07T02:00:00Z")
        compose.onNodeWithText("还没有设置药板").assertIsDisplayed()
        compose.onNodeWithText("去设置药板").assertIsDisplayed()
        // 未建药板时不显示药板缩略图。
        compose.onNodeWithText("实心圆点：已服用　空心圆点：未记录　方块：计划中　粗边框：今天")
            .assertDoesNotExist()
    }

    @Test
    fun marksAndUndoesTodaysPillFromTheTodayPage() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13)

        compose.onNodeWithText("第 13 粒").assertIsDisplayed()
        compose.onNodeWithText("未记录").assertIsDisplayed()
        compose.onNodeWithText("活性片 · 21:00 提醒").assertIsDisplayed()

        tap("标记已服用")
        compose.onNodeWithText("已服用 ✓").assertHasNoClickAction().performTouchInput { click() }
        compose.onNodeWithText("已服用").assertIsDisplayed()
        assertEquals(1, store.records.value.logs.size)

        tap("撤销记录")
        compose.onNodeWithText("未记录").assertIsDisplayed()
        assertEquals(0, store.records.value.logs.size)
    }

    @Test
    fun showsTheBoardThumbnailAndOpensTheMedbox() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13)

        compose.onNodeWithText("2026-11-25 至 2026-12-22 · 点按进入药盒").assertIsDisplayed()
        tap("2026-11-25 至 2026-12-22 · 点按进入药盒")
        // 缩略图进入药盒页：药盒页显示当前药板与区间。
        compose.onNodeWithText("当前药板").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun theThumbnailPaintsPlannedPillsSoTheyAreNotBlank() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13)

        // 缩略图整体读屏描述：整块一次性朗读，不逐格重复。
        compose.onNodeWithContentDescription("计划中 15 粒", substring = true).assertExists()

        // 「计划中」的格子必须真的画出来：找出缩略图里强调色容器的像素。
        val thumbnail = compose.onNodeWithContentDescription("药板缩略图", substring = true)
            .performScrollTo()
        val bitmap = thumbnail.captureToImage().asAndroidBitmap()
        var plannedPixels = 0
        for (x in 0 until bitmap.width) {
            for (y in 0 until bitmap.height) {
                if (bitmap.getPixel(x, y) == 0xFFFBDDD9.toInt()) plannedPixels++
            }
        }
        // 15 个圆点各约 26dp；这里只要求明显大于 0，防止整排计划格不可见。
        assertTrue("计划中的格子应当可见，实际像素数：$plannedPixels", plannedPixels > 200)
    }

    @Test
    fun theQuickAddEntryOffersMedicationPeriodAndSymptom() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13)

        compose.onNodeWithContentDescription("快速记录").performClick()
        compose.onNodeWithText("补记服药").assertIsDisplayed()
        compose.onNodeWithText("记录经期").assertIsDisplayed()
        compose.onNodeWithText("记录症状").assertIsDisplayed()
    }

    @Test
    fun showsPeriodAndFocusSummaries() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13)

        // 经期瓦片：昨天开始出血，今天是第 2 天。
        compose.onNodeWithText("第 2 天").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("自 2026-12-06").performScrollTo().assertIsDisplayed()
        // 专注瓦片：当日累计时长。
        compose.onNodeWithText("25 分钟").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("已完成 1 段会话").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun startsAFocusSessionFromTheTodayPage() {
        launchAt("2026-12-07T02:00:00Z", startingIndex = 13)

        tap("开始专注")
        compose.onNodeWithText("进行中").performScrollTo().assertIsDisplayed()
    }

    private fun launchAt(instant: String, startingIndex: Int? = null) {
        val clock = FixedClock(Instant.parse(instant), ZoneId.of("Asia/Shanghai"))
        val pillbox = PillboxService(clock, store)
        startingIndex?.let { pillbox.createBoard(clock.today(), it) }
        // 经期用内存模块，喂入「昨天开始出血」，与今日页的期望摘要一致。
        val period = PeriodService(
            clock = clock,
            store = InMemoryPeriodStore(
                PeriodRecords(periods = listOf(SampleData.ongoingBleedingSince(clock.today()))),
            ),
        )
        // 专注同样喂入当日已完成的一段会话，供「今日累计」摘要断言。
        val focus = FocusService(
            clock,
            InMemoryFocusStore(listOf(SampleData.completedFocusSessionOn(clock.today(), clock))),
        )
        compose.setContent { PillboxTheme { PillboxApp(app.storage, pillbox, period, focus, clock) } }
    }

    private fun tap(text: String) {
        compose.onNodeWithText(text).performClick()
    }
}
