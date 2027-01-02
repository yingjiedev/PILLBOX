package com.pillbox.app.navigation

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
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
import com.pillbox.core.designsystem.component.ReminderBell
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.clock.FakeMonotonicTimer
import com.pillbox.core.model.clock.MutableClock
import com.pillbox.core.model.focus.BreakPhase
import com.pillbox.core.model.focus.BreakRecord
import com.pillbox.core.model.focus.BreakService
import com.pillbox.core.model.focus.BreakStore
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.focus.FocusStatus
import com.pillbox.core.model.focus.FocusStore
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.period.InMemoryPeriodStore
import com.pillbox.core.model.period.PeriodService
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** #114 从专注入口开始，合成会话只保存在内存。专注与休息共用可控的单调时钟。 */
@RunWith(AndroidJUnit4::class)
class FocusBreakFlowTest {
    @get:Rule val compose = createComposeRule()

    private val day = LocalDate.of(2027, 1, 25)
    private val zone = ZoneId.of("Asia/Shanghai")
    private val clock = MutableClock(day.atTime(10, 0).atZone(zone).toInstant(), zone)
    private val timer = FakeMonotonicTimer()
    private val disk = RestDisk()
    private val breaks = BreakService(disk, timer, bootCount = 1)
    private val focus = FocusService(clock, Sessions(), timer, bootCount = 1, breaks = breaks)
    private var countdownStarts = 0

    @Test
    fun shortBreakPausesResumesAndReturnsToNextRoundWithoutAutoStart() {
        launch()
        finishPomodoro()
        compose.onNodeWithText("休息多久？").assert(hasStateDescription("已完成 25 分钟专注"))
        control("short").assertIsSelected().assert(hasText("短休")).assert(hasText("5 分钟"))
        control("long").assertIsNotSelected()
        control("skip")
        control("start").assert(hasText("开始 5 分钟休息"))
        capture("choice")
        control("start").performClick()
        tag("sheet").assertDoesNotExist()
        dial("休息中", "05:00")
        advance(72)
        dial("休息中", "03:48")
        capture("running")
        control("pause").performClick()
        advance(600)
        dial("休息已暂停", "03:48")
        capture("paused")
        control("resume").performClick()
        advance(227)
        dial("休息中", "00:01")
        advance(1)
        dial("休息结束", "00:00")
        tag("pause").assertDoesNotExist()
        tag("cancel").assertDoesNotExist()
        control("next")
        capture("complete")
        control("next").performClick()
        assertIdle()
        assertTotals(1)
        capture("ready")
        show("开始专注").performClick()
        compose.runOnIdle {
            assertEquals(2, countdownStarts)
            assertEquals(1500, focus.todaySummary().running?.targetSeconds)
        }
    }

    @Test
    fun longBreakCanBeCancelledAndAnOldCallbackCannotCancelAnotherRound() {
        launch()
        finishPomodoro()
        control("long").performClick().assertIsSelected().assert(hasText("15 分钟"))
        control("short").assertIsNotSelected()
        control("start").assert(hasText("开始 15 分钟休息"))
        capture("long")
        control("start").performClick()
        advance(30)
        dial("休息中", "14:30")
        val cancel = control("cancel")
        val replay = checkNotNull(cancel.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        cancel.performClick()
        assertIdle()
        assertTotals(1)
        capture("cancelled")
        finishPomodoro()
        control("short").assertIsSelected()
        control("start").performClick()
        compose.runOnIdle { replay() }
        dial("休息中", "05:00")
        control("pause").performClick()
        control("cancel").performClick()
        assertIdle()
        assertTotals(2)
    }

    @Test
    fun skipDoesNotReopenAndEarlyFinishDoesNotOfferABreak() {
        launch()
        finishPomodoro()
        control("skip").performClick()
        assertIdle()
        openTab(PillboxTab.TODAY)
        openTab(PillboxTab.FOCUS)
        assertIdle()
        assertTotals(1)
        show("开始专注").performClick()
        advance(90)
        show("结束并计入").performClick()
        assertIdle()
        assertEquals(1590, focus.todaySummary().totalSeconds)
        assertEquals(2, focus.todaySummary().sessionCount)
    }

    @Test
    fun failedStartAndFailedSystemBackPreserveChoiceUntilRetry() {
        launch()
        finishPomodoro()
        control("long").performClick()
        compose.runOnIdle { disk.reject = true }
        control("start").performClick()
        tag("error").performScrollTo().assertIsDisplayed()
        control("long").assertIsSelected()
        capture("error")
        compose.pressSystemBack()
        tag("error").performScrollTo().assertIsDisplayed()
        control("long").assertIsSelected()
        assertEquals(BreakPhase.CHOICE, breaks.state.value?.phase)
        compose.runOnIdle { disk.reject = false }
        control("start").performClick()
        dial("休息中", "15:00")
        control("cancel").performClick()
        finishPomodoro()
        compose.pressSystemBack()
        assertIdle()
        assertTotals(2)
    }

    @Test
    fun narrowDoubleFontKeepsBreakChoicesAndTimerActionsReachable() {
        launch(narrow = true)
        finishPomodoro()
        control("skip")
        control("long").performClick().assertIsSelected()
        control("short").assertIsNotSelected()
        capture("narrow")
        control("start").assert(hasText("开始 15 分钟休息"))
        capture("narrow-start")
        control("start").performClick()
        dial("休息中", "15:00")
        control("pause").performClick()
        control("resume")
        control("cancel")
        capture("narrow-paused")
        control("resume").performClick()
        advance(900)
        control("next").performClick()
        assertIdle()
        assertTotals(1)
    }

    private fun finishPomodoro() {
        show("开始专注").performClick()
        show("暂停")
        advance(1500)
        tag("sheet").assertIsDisplayed()
        assertEquals(BreakPhase.CHOICE, breaks.state.value?.phase)
    }

    private fun advance(seconds: Long) {
        compose.runOnIdle {
            timer.advanceSeconds(seconds)
            clock.advanceSeconds(seconds)
            focus.flush()
        }
    }

    private fun assertIdle() {
        show("开始专注")
        tag("sheet").assertDoesNotExist()
        tag("timer").assertDoesNotExist()
        compose.runOnIdle {
            assertNull(focus.todaySummary().running)
            assertNull(breaks.state.value)
        }
    }

    private fun assertTotals(rounds: Int) {
        compose.runOnIdle {
            val sessions = focus.sessionsOn(day)
            assertEquals(rounds, countdownStarts)
            assertEquals(rounds, sessions.size)
            sessions.forEach {
                assertEquals(FocusStatus.COMPLETED, it.status)
                assertEquals(1500, it.activeSeconds)
            }
            assertEquals(rounds * 1500, focus.todaySummary().totalSeconds)
            assertEquals(rounds * 1500, focus.weekSummary(day).totalSeconds)
            assertEquals(rounds * 1500, focus.monthSummary(YearMonth.from(day)).totalSeconds)
        }
    }

    private fun dial(label: String, time: String) {
        compose.onNode(hasAnyAncestor(hasTestTag("break-timer")) and hasText(time))
            .performScrollTo().assertIsDisplayed().assert(hasText(label))
        compose.onNodeWithText("开始专注").assertDoesNotExist()
        compose.onNodeWithText("结束并计入").assertDoesNotExist()
    }

    private fun show(text: String) = compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()

    private fun tag(suffix: String) = compose.onNodeWithTag("break-$suffix")

    private fun control(suffix: String): SemanticsNodeInteraction =
        tag(suffix).performScrollTo().assertIsDisplayed().assertIsEnabled().assertHasClickAction()
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)

    private fun launch(narrow: Boolean = false) {
        val app = ApplicationProvider.getApplicationContext<PillboxApplication>()
        val pills = PillboxService(clock, InMemoryPillboxStore())
        val period = PeriodService(clock, InMemoryPeriodStore())
        compose.setContent {
            val content: @Composable () -> Unit = {
                PillboxTheme {
                    PillboxApp(
                        storage = app.storage,
                        pillbox = pills,
                        period = period,
                        focus = focus,
                        medicationClock = clock,
                        onCountdownStarted = { countdownStarts++ },
                        alertSettings = { ReminderBell("结束提醒", "已开启", true) {} },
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
        openTab(PillboxTab.FOCUS)
    }

    private fun openTab(tab: PillboxTab) {
        compose.onNodeWithContentDescription(tab.title + "，" + tab.description).performClick()
    }

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("captureBreak") != "true") return
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        compose.waitForIdle()
        instrumentation.waitForIdleSync()
        SystemClock.sleep(500)
        val frame = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        try {
            val dir = File(instrumentation.targetContext.filesDir, "break-qa").apply { mkdirs() }
            File(dir, "break-$name.png").outputStream().use {
                check(frame.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            frame.recycle()
        }
    }

    private class RestDisk : BreakStore {
        var reject = false
        private var saved: BreakRecord? = null
        override fun load() = saved
        override fun save(record: BreakRecord?): Boolean {
            if (reject) return false
            saved = record
            return true
        }
    }

    private class Sessions : FocusStore {
        override val sessions = MutableStateFlow(emptyList<FocusSession>())
        override val isLoaded = true
        override suspend fun awaitLoaded() = Unit
        override fun save(session: FocusSession) {
            sessions.value = sessions.value.filterNot { it.id == session.id } + session
        }
        override fun delete(id: String) { sessions.value = sessions.value.filterNot { it.id == id } }
        override fun clear() { sessions.value = emptyList() }
    }
}
