package com.pillbox.app.navigation

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pillbox.app.AppPrivacyControls
import com.pillbox.app.FocusGoalPreferences
import com.pillbox.app.LocalAppPrivacy
import com.pillbox.app.PillboxApp
import com.pillbox.app.PillboxApplication
import com.pillbox.core.data.storage.DataResetFailedException
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.clock.FakeMonotonicTimer
import com.pillbox.core.model.clock.MutableClock
import com.pillbox.core.model.focus.FocusGoal
import com.pillbox.core.model.focus.FocusGoalStore
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.period.InMemoryPeriodStore
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.model.store.DataClearScope
import com.pillbox.core.testing.InMemoryFocusStore
import com.pillbox.core.testing.SampleData
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** #116 固定 1 月 25 日，计时、记录和可注入的目标偏好均不访问用户数据。 */
@RunWith(AndroidJUnit4::class)
class FocusGoalFlowTest {
    @get:Rule val compose = createComposeRule()
    private val app: PillboxApplication = ApplicationProvider.getApplicationContext()
    private val clock = MutableClock(SampleData.at(2027, 1, 25, 11, 30), SampleData.ZONE)
    private val day = mutableStateOf(clock.today())
    private val hidden = mutableStateOf(false)
    private val focus = FocusService(clock, InMemoryFocusStore(), FakeMonotonicTimer())
    private val goals = MemoryGoals()

    @Test
    fun todayAndFocusShareOneGoalAndPrivacyRemovesItsTextAndActions() = withCards {
        launch(minutes = 90, completed = 75)
        header("今日 75 / 90 分钟", "还差 15 分钟", 83)
        compose.onNodeWithText("开始专注").assertExists()
        capture("ring")
        control("edit").performClick()
        control("minus").performClick()
        tag("minutes").assert(hasText("85"))
        control("cancel").performClick()
        assertEquals(90, goals.goal.value.minutes)
        control("edit").performClick()
        tag("minutes").assert(hasText("90"))
        capture("editor")
        control("minus").performClick()
        control("save").performClick()
        header("今日 75 / 85 分钟", "还差 10 分钟", 88)
        tab(PillboxTab.TODAY)
        home("total").assert(hasText("今日 75 / 85 分钟"))
        home("status").assert(hasText("还差 10 分钟"))
        capture("today")
        compose.runOnIdle { hidden.value = true }
        compose.onNodeWithTag("today-private-FOCUS").assertExists()
        home("total").assertDoesNotExist()
        home("status").assertDoesNotExist()
        compose.onAllNodes(hasText("85 分钟", substring = true), useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithText("开始专注").assertDoesNotExist()
        capture("private")
        compose.runOnIdle { hidden.value = false }
        home("total").assert(hasText("今日 75 / 85 分钟"))
        compose.onNodeWithText("开始专注").performScrollTo().performClick()
        assertEquals(1500, focus.todaySummary().running?.targetSeconds)
        assertEquals(4500, focus.todaySummary().totalSeconds)
    }

    @Test
    fun manualSaveEditAndDeleteRecalculateBothScreensIncludingOverage() = withCards {
        launch(minutes = 20)
        header("今日 0 / 20 分钟", "还差 20 分钟", 0)
        compose.onNodeWithTag("manual-open-today").performScrollTo().performClick()
        compose.onNodeWithTag("manual-save").performScrollTo().performClick()
        header("今日 25 / 20 分钟", "已超出目标 5 分钟", 100)
        capture("over")
        tab(PillboxTab.TODAY)
        home("status").assert(hasText("已超出目标 5 分钟"))
        tab(PillboxTab.FOCUS)
        compose.onNodeWithTag("manual-menu").performScrollTo().performClick()
        compose.onNodeWithText("更正手动补记").performClick()
        compose.onNode(hasSetTextAction() and hasText("25")).performTextReplacement("20")
        compose.onNodeWithText("保存").performClick()
        header("今日 20 / 20 分钟", "今日目标已完成", 100)
        compose.onNodeWithTag("manual-menu").performScrollTo().performClick()
        compose.onNodeWithText("删除手动补记").performClick()
        compose.onNodeWithText("确认删除").performClick()
        header("今日 0 / 20 分钟", "还差 20 分钟", 0)
        tab(PillboxTab.TODAY)
        home("total").assert(hasText("今日 0 / 20 分钟"))
    }

    @Test
    fun validationFailureRetryAndDisableKeepSessionsUntouched() {
        launch(completed = 75)
        control("edit").assert(hasText("未设置每日目标")).performClick()
        tag("off").assertDoesNotExist()
        tag("minutes").assert(hasText("90"))
        for (invalid in listOf("", "0", "7", "1445")) {
            tag("minutes").performScrollTo().performTextReplacement(invalid)
            tag("save").assertIsNotEnabled()
        }
        tag("minutes").performTextReplacement("1440")
        tag("plus").assertIsNotEnabled()
        tag("minutes").performTextReplacement("5")
        tag("minus").assertIsNotEnabled()
        tag("minutes").performTextReplacement("90")
        tag("minutes").performImeAction()
        goals.failNext = true
        control("save").performClick()
        tag("error").performScrollTo().assertIsDisplayed()
        assertEquals(0, goals.goal.value.minutes)
        capture("failure")
        control("save").assert(hasText("重试")).performClick()
        header("今日 75 / 90 分钟", "还差 15 分钟", 83)
        control("edit").performClick()
        goals.failNext = true
        control("off").performClick()
        tag("error").assertExists()
        assertEquals(90, goals.goal.value.minutes)
        control("off").assert(hasText("重试关闭")).performClick()
        control("edit").assert(hasText("未设置每日目标")).assert(hasText("今日 75 分钟"))
        assertEquals(0, goals.goal.value.minutes)
        assertEquals(4500, focus.todaySummary().totalSeconds)
        assertEquals(3, focus.todaySummary().sessionCount)
        capture("off")
    }

    @Test
    fun reopeningOnTheNextDayResetsOnlyProgress() {
        launch(minutes = 90, completed = 75)
        val yesterday = day.value
        header("今日 75 / 90 分钟", "还差 15 分钟", 83)
        compose.runOnIdle {
            clock.advanceToNextMidnight()
            day.value = clock.today()
        }
        tab(PillboxTab.FOCUS)
        header("今日 0 / 90 分钟", "还差 90 分钟", 0)
        assertEquals(3, focus.sessionsOn(yesterday).size)
        assertEquals(90, goals.goal.value.minutes)
    }

    @Test
    fun narrowDoubleFontStillAllowsEditingAndStartingTheTimer() {
        launch(minutes = 90, completed = 75, narrow = true)
        header("今日 75 / 90 分钟", "还差 15 分钟", 83)
        capture("narrow")
        control("edit").performClick()
        control("off")
        control("minus")
        control("plus").performClick()
        control("save").assertWidthIsAtLeast(180.dp)
        capture("narrow-edit")
        control("save").performClick()
        header("今日 75 / 95 分钟", "还差 20 分钟", 78)
        compose.onNodeWithText("开始专注").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(1500, focus.todaySummary().running?.targetSeconds)
        header("今日 75 / 95 分钟", "还差 20 分钟", 78)
    }

    @Test
    fun isolatedPreferencesReloadClearAndRejectMalformedValues() {
        val name = "goal_test_116"
        val prefs = app.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            check(prefs.edit().clear().commit())
            val store = FocusGoalPreferences(prefs)
            assertEquals(FocusGoal(), store.goal.value)
            runBlocking { assertTrue(store.save(FocusGoal(90))) }
            val reopened = FocusGoalPreferences(prefs)
            assertEquals(FocusGoal(90), reopened.goal.value)
            runBlocking {
                for (scope in listOf(DataClearScope.MEDBOX, DataClearScope.PERIOD)) {
                    reopened.clearWithRecords(scope) {}
                    assertEquals(FocusGoal(90), reopened.goal.value)
                }
                val failed = runCatching { reopened.clearWithRecords(DataClearScope.FOCUS) { error("failed") } }
                assertTrue(failed.isFailure)
                assertEquals(FocusGoal(90), reopened.goal.value)
                reopened.clearWithRecords(DataClearScope.FOCUS) {}
                assertEquals(FocusGoal(), FocusGoalPreferences(prefs).goal.value)
                assertTrue(reopened.save(FocusGoal(90)))
                val reset = runCatching {
                    reopened.clearWithRecords(DataClearScope.ALL) { throw DataResetFailedException(emptyList()) }
                }
                assertTrue(reset.exceptionOrNull() is DataResetFailedException)
            }
            assertEquals(FocusGoal(), reopened.goal.value)
            assertEquals(FocusGoal(), FocusGoalPreferences(prefs).goal.value)
            check(prefs.edit().putInt("minutes", 1441).commit())
            assertEquals(FocusGoal(), FocusGoalPreferences(prefs).goal.value)
            check(prefs.edit().putString("minutes", "corrupt").commit())
            assertEquals(FocusGoal(), FocusGoalPreferences(prefs).goal.value)
        } finally {
            app.deleteSharedPreferences(name)
        }
    }

    private fun header(total: String, status: String, percent: Int) {
        control("edit").assert(hasText(total)).assert(hasText(status))
            .assert(hasStateDescription("今日目标进度 $percent%"))
    }

    private fun tag(id: String) = compose.onNodeWithTag("goal-$id")
    private fun home(id: String) = compose.onNodeWithTag("today-goal-$id", useUnmergedTree = true)
    private fun control(id: String) = tag(id).performScrollTo().assertIsDisplayed()
        .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)

    private fun tab(tab: PillboxTab) {
        compose.onNodeWithContentDescription(tab.title + "，" + tab.description).performClick()
    }

    private fun withCards(test: () -> Unit) {
        val cards = app.getSharedPreferences("today_cards", Context.MODE_PRIVATE)
        val before = cards.getString("visible", null)
        try {
            check(cards.edit().remove("visible").commit())
            test()
        } finally {
            check(cards.edit().putString("visible", before).commit())
        }
    }

    private fun launch(minutes: Int = 0, completed: Int = 0, narrow: Boolean = false) {
        goals.goal.value = FocusGoal(minutes)
        repeat(completed / 25) { focus.addManual("sample-$it", day.value, 25) }
        val pillbox = PillboxService(clock, InMemoryPillboxStore())
        val period = PeriodService(clock, InMemoryPeriodStore())
        compose.setContent {
            val content: @Composable () -> Unit = {
                val privacy = AppPrivacyControls(false, false, hidden.value, true, false, null, {}, {}, {})
                CompositionLocalProvider(LocalAppPrivacy provides privacy) {
                    key(day.value) {
                        PillboxTheme {
                            PillboxApp(
                                storage = app.storage, pillbox = pillbox, period = period, focus = focus,
                                medicationClock = clock, focusGoalStore = goals,
                            )
                        }
                    }
                }
            }
            if (narrow) {
                DeviceConfigurationOverride(
                    DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 640.dp)) then
                        DeviceConfigurationOverride.FontScale(2f),
                ) { content() }
            } else content()
        }
        tab(PillboxTab.FOCUS)
    }

    private class MemoryGoals : FocusGoalStore {
        override val goal = MutableStateFlow(FocusGoal())
        var failNext = false

        override suspend fun save(value: FocusGoal): Boolean {
            if (failNext) {
                failNext = false
                return false
            }
            goal.value = value
            return true
        }

        override fun clear() { goal.value = FocusGoal() }
    }

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("captureGoal") != "true") return
        val source = InstrumentationRegistry.getInstrumentation()
        compose.waitForIdle()
        source.waitForIdleSync()
        SystemClock.sleep(400)
        val bitmap = checkNotNull(source.uiAutomation.takeScreenshot())
        try {
            val dir = File(source.targetContext.filesDir, "goal-qa").apply { mkdirs() }
            File(dir, "goal-$name.png").outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            bitmap.recycle()
        }
    }
}
