package com.pillbox.app.navigation

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.DpSize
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
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.period.BleedingAmount
import com.pillbox.core.model.period.BleedingPeriod
import com.pillbox.core.model.period.InMemoryPeriodStore
import com.pillbox.core.model.period.PeriodRecords
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.model.period.PeriodStore
import com.pillbox.core.testing.InMemoryFocusStore
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** #106 仅写入本用例的内存快照，跨日通过重建应用界面模拟，不修改系统时钟。 */
@RunWith(AndroidJUnit4::class)
class EndCheckFlowTest {
    @get:Rule val compose = createComposeRule()

    private val app: PillboxApplication = ApplicationProvider.getApplicationContext()
    private val store = InMemoryPeriodStore()
    private val today = LocalDate.of(2026, 12, 7)
    private val displayedDay = mutableStateOf(today)
    private val current = BleedingPeriod("open", today.minusDays(7))
    private val sample = PeriodRecords(periods = listOf(current))

    @Test
    fun onlyTodayPromptsAndThresholdCanBeCancelledDisabledOrRestored() {
        launch()
        compose.onNodeWithText("出血第 8 天").performScrollTo().assertIsDisplayed()
        assertPrompt(true)
        capture("due")
        // 历史日仍可编辑，不应出现按今天计算的询问。
        compose.onNodeWithContentDescription("2026 年 12 月 6 日，周日，已记录出血").performScrollTo().performClick()
        tag("106").assertDoesNotExist()
        compose.onNodeWithContentDescription("2026 年 12 月 7 日，周一，今天，已记录出血")
            .performScrollTo().performClick()
        control("settings").assert(hasStateDescription("从第 8 天开始提示")).performClick()
        control("threshold-8").assertIsSelected()
        capture("settings")
        control("threshold-5").performClick().assertIsSelected()
        control("cancel").performClick()
        assertPrompt(true)
        assertEquals(sample, store.records.value)

        setThreshold(10)
        assertPrompt(false)
        assertEquals(sample.copy(endCheckThreshold = 10), store.records.value)
        setThreshold(0)
        assertPrompt(false)
        control("settings").assert(hasStateDescription("关闭提示"))
        capture("off")
        // 关闭的只是询问，手动结束入口和当前出血记录都应保留。
        control("date").performClick()
        tag("picker").assertExists()
        control("cancel-date").performClick()
        assertEquals(sample.copy(endCheckThreshold = 0), store.records.value)
        reopenOn(today.plusDays(2))
        assertPrompt(false)
        setThreshold(5)
        assertPrompt(true)
        assertEquals(sample.copy(endCheckThreshold = 5), store.records.value)
    }

    @Test
    fun crossMonthSelectionRequiresConfirmationAndReturnsToTheEndDate() {
        val start = LocalDate.of(2026, 11, 26)
        val end = LocalDate.of(2026, 11, 29)
        val interval = current.copy(startDate = start)
        val before = PeriodRecords(
            periods = listOf(interval),
            amounts = mapOf(start to BleedingAmount.LIGHT),
        )
        launch(before)
        control("date").performClick()
        tag("picker").assertExists()
        tag("save").assertIsNotEnabled()
        tag("next").assertIsNotEnabled()
        tag("day-${today.plusDays(1)}").assertDoesNotExist()
        control("day-$today").performClick().assertIsSelected()
        tag("save").assertIsEnabled()
        control("cancel-date").performClick()
        tag("picker").assertDoesNotExist()
        assertEquals(before, store.records.value)

        control("date").performClick()
        tag("save").assertIsNotEnabled()
        control("prev").performClick()
        tag("prev").assertIsNotEnabled()
        tag("day-${start.minusDays(1)}").assertDoesNotExist()
        control("day-$end").performClick().assertIsSelected()
        tag("save").assertIsEnabled()
        control("next").performClick()
        tag("day-$today").assertExists()
        tag("save").assertIsNotEnabled()
        control("prev").performClick()
        control("day-$end").performClick().assertIsSelected()
        control("save").assertIsEnabled()
        capture("choose")
        assertEquals(before, store.records.value)
        control("save").performClick()
        tag("picker").assertDoesNotExist()
        tag("106").assertDoesNotExist()
        assertEquals(before.copy(periods = listOf(interval.copy(endDate = end))), store.records.value)
        compose.onNodeWithContentDescription("2026 年 11 月 29 日，周日，已记录出血").assertIsSelected()
        compose.onNodeWithText("11 月 26 日 – 11 月 29 日 · 共 4 天").performScrollTo().assertIsDisplayed()
        capture("saved")
    }

    @Test
    fun failedEndWriteKeepsTheChosenDateForRetry() {
        val failing = object : PeriodStore by store {
            var attempts = 0
            override fun save(records: PeriodRecords): Boolean {
                if (++attempts == 1) return false
                return store.save(records)
            }
        }
        launch(periodStore = failing)
        val end = today.minusDays(2)
        control("date").performClick()
        control("day-$end").performClick()
        control("save").performClick()
        tag("picker").assertExists()
        tag("day-$end").assertIsSelected()
        compose.onNodeWithText("未保存，请重试或返回核对记录。").performScrollTo().assertIsDisplayed()
        assertEquals(sample, store.records.value)
        capture("failure")
        control("save").performClick()
        tag("picker").assertDoesNotExist()
        assertEquals(2, failing.attempts)
        assertEquals(sample.copy(periods = listOf(current.copy(endDate = end))), store.records.value)
    }

    @Test
    fun laterReturnsTomorrowAndOngoingWaitsThreeCalendarDays() {
        launch()
        control("later").performClick()
        assertPrompt(false)
        val tomorrow = today.plusDays(1)
        val later = sample.copy(endCheckDeferrals = mapOf(current.id to tomorrow))
        assertEquals(later, store.records.value)
        control("undo").performClick()
        assertPrompt(true)
        assertEquals(sample, store.records.value)
        control("later").performClick()
        control("undo")
        assertEquals(later, store.records.value)
        capture("later")
        reopenOn(tomorrow)
        assertPrompt(true)
        control("ongoing").performClick()
        assertPrompt(false)
        val nextCheck = tomorrow.plusDays(3)
        val ongoing = sample.copy(endCheckDeferrals = mapOf(current.id to nextCheck))
        assertEquals(ongoing, store.records.value)
        capture("ongoing")
        reopenOn(nextCheck.minusDays(1))
        assertPrompt(false)
        reopenOn(nextCheck)
        assertPrompt(true)
        assertEquals(ongoing, store.records.value)
    }

    @Test
    fun narrowLargeTextKeepsSettingsAndManualEndReachable() {
        launch(narrow = true)
        assertPrompt(true)
        capture("narrow")
        control("settings").performClick()
        control("threshold-8").assertIsSelected()
        control("threshold-0").performClick().assertIsSelected()
        control("done").performClick()
        assertPrompt(false)
        control("date").performClick()
        tag("save").assertIsNotEnabled()
        control("day-$today").performClick()
        control("save").assertIsEnabled()
        capture("narrow-picker")
        control("save").performClick()
        tag("picker").assertDoesNotExist()
        tag("106").assertDoesNotExist()
        assertEquals(sample.copy(periods = listOf(current.copy(endDate = today)), endCheckThreshold = 0), store.records.value)
    }

    private fun setThreshold(value: Int) {
        control("settings").performClick()
        control("threshold-$value").performClick().assertIsSelected()
        control("done").performClick()
    }

    private fun assertPrompt(due: Boolean) {
        control("settings")
        control("date")
        for (action in listOf("ongoing", "later")) {
            if (due) control(action) else tag(action).assertDoesNotExist()
        }
    }

    private fun tag(part: String) = compose.onNodeWithTag("end-check-$part")

    private fun control(part: String): SemanticsNodeInteraction =
        tag(part).performScrollTo().assertIsDisplayed().assertHasClickAction().assertIsEnabled()
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)

    private fun launch(
        records: PeriodRecords = sample,
        narrow: Boolean = false,
        periodStore: PeriodStore = store,
    ) {
        store.save(records)
        compose.setContent {
            val day = displayedDay.value
            key(day) {
                val clock = remember {
                    val zone = ZoneId.of("Asia/Shanghai")
                    FixedClock(day.atTime(10, 0).atZone(zone).toInstant(), zone)
                }
                val pillbox = remember { PillboxService(clock, InMemoryPillboxStore()) }
                val period = remember { PeriodService(clock, periodStore, medication = pillbox) }
                val focus = remember { FocusService(clock, InMemoryFocusStore()) }
                val content: @Composable () -> Unit = {
                    PillboxTheme {
                        PillboxApp(
                            storage = app.storage, pillbox = pillbox, period = period,
                            focus = focus, medicationClock = clock,
                        )
                    }
                }
                if (narrow) {
                    DeviceConfigurationOverride(
                        DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 640.dp)) then
                            DeviceConfigurationOverride.FontScale(2f),
                    ) { content() }
                } else content()
            }
        }
        openPeriod()
    }

    private fun reopenOn(day: LocalDate) {
        compose.runOnIdle { displayedDay.value = day }
        compose.waitForIdle()
        openPeriod()
    }

    private fun openPeriod() {
        val tab = PillboxTab.PERIOD
        compose.onNodeWithContentDescription(tab.title + "，" + tab.description).performClick()
    }

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("captureEnding") != "true") return
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        compose.waitForIdle()
        instrumentation.waitForIdleSync()
        SystemClock.sleep(600)
        val frame = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        try {
            val dir = File(instrumentation.targetContext.filesDir, "ending-qa").apply { mkdirs() }
            File(dir, "ending-$name.png").outputStream().use {
                check(frame.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            frame.recycle()
        }
    }
}
