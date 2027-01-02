package com.pillbox.app.navigation

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pillbox.app.PillboxApp
import com.pillbox.app.PillboxApplication
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.clock.FakeMonotonicTimer
import com.pillbox.core.model.clock.MutableClock
import com.pillbox.core.model.focus.FocusGoal
import com.pillbox.core.model.focus.FocusGoalStore
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.focus.FocusStatus
import com.pillbox.core.model.focus.FocusTag
import com.pillbox.core.model.focus.FocusTagStore
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.period.InMemoryPeriodStore
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.testing.InMemoryFocusStore
import com.pillbox.core.testing.SampleData
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** #115 真实专注页入口，计时、标签和记录均为合成数据。 */
@RunWith(AndroidJUnit4::class)
class FocusTagFlowTest {
    @get:Rule val compose = createComposeRule()
    private val clock = MutableClock(SampleData.at(2027, 1, 25, 11, 30), SampleData.ZONE)
    private val day = clock.today()
    private val timer = FakeMonotonicTimer()
    private val store = InMemoryFocusStore()
    private val focus = FocusService(clock, store, timer)
    private val labels = MemoryTags()
    private var countdownStarts = 0

    @Test
    fun countdownKeepsReadingThroughPauseResumeAndCompletion() {
        // 与 A 稿一致，今日已专注 35 分钟，预设 25 分钟。
        focus.addManual("first", day, 25, "reading")
        focus.addManual("second", day, 10, "study")
        launch()
        control("start-none").assertIsSelected()
        control("start-reading").assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assert(hasText("阅读")).performClick().assertIsSelected()
        control("start-none").assertIsNotSelected()
        assertNull(focus.todaySummary().running)
        assertEquals(2100, focus.todaySummary().totalSeconds)
        val start = show("开始专注")
        capture("start")
        start.performClick()
        val running = store.sessions.value.single { it.status == FocusStatus.RUNNING }
        assertEquals("reading", running.tagId)
        assertEquals(1500, running.targetSeconds)
        assertEquals(1, countdownStarts)
        record("running", running.id).assert(hasText("阅读"))
        advance(180)
        show("暂停").performClick()
        assertTrue(store.sessions.value.single { it.id == running.id }.paused)
        record("running", running.id).performScrollTo().assertIsDisplayed().assert(hasText("阅读"))
        capture("paused")
        advance(60)
        show("继续").performClick()
        advance(120)
        show("结束并计入").performClick()
        val completed = focus.sessionsOn(day).single { it.id == running.id }
        assertEquals(FocusStatus.COMPLETED, completed.status)
        assertEquals("reading", completed.tagId)
        assertEquals(300, completed.activeSeconds)
        record("today", completed.id).performScrollTo().assertIsDisplayed().assert(hasText("阅读"))
        assertEquals(2400, focus.todaySummary().totalSeconds)
        compose.assertWeekTotal("40 分钟", 3, 1)
        control("filter-reading").performClick()
        compose.assertWeekTotal("30 分钟", 2, 1)
        record("review", completed.id).assert(hasText("阅读"))
    }

    @Test
    fun freeTimerAcceptsAnExplicitlyClearedChoice() {
        launch()
        show("自由计时").performClick()
        control("start-work").performClick().assertIsSelected()
        control("start-none").performClick().assertIsSelected()
        show("开始专注").performClick()
        val running = store.sessions.value.single()
        assertNull(running.targetSeconds)
        assertNull(running.tagId)
        record("running", running.id).assertDoesNotExist()
        assertEquals(0, countdownStarts)
        advance(120)
        show("结束并计入").performClick()
        assertEquals(120, focus.todaySummary().totalSeconds)
        control("filter-none").performClick().assertIsSelected()
        compose.assertWeekTotal("2 分钟", 1, 1)
        record("review", running.id).assertDoesNotExist()
        control("filter-study").performClick()
        show("这一周没有符合筛选条件的已完成记录。")
        capture("empty")
    }

    @Test
    fun manualTagCanBeCorrectedThenRemovedWithoutChangingTheRecordedTime() {
        launch()
        control("filter-reading").performClick()
        compose.onNodeWithTag("manual-open-today").performScrollTo().performClick()
        control("manual-none").assertIsSelected()
        control("manual-study").performClick().assertIsSelected()
        capture("manual")
        compose.onNodeWithTag("manual-save").performScrollTo().performClick()
        val first = store.sessions.value.single()
        control("filter-all").assertIsSelected()
        assertTrue(first.manual)
        assertEquals("study", first.tagId)
        assertEquals(1500, first.activeSeconds)
        assertNull(first.endedAt)
        record("today", first.id).assert(hasText("学习"))
        record("review", first.id).assert(hasText("学习"))
        compose.onNodeWithTag("manual-review-record").assert(hasContentDescription("标签，学习", substring = true))
        editManual()
        control("edit-study").assertIsSelected()
        control("edit-work").performClick().assertIsSelected()
        capture("edit")
        compose.onNodeWithText("保存").performClick()
        assertEquals(first.copy(tagId = "work"), store.sessions.value.single())
        record("today", first.id).assert(hasText("工作"))
        control("filter-study").performClick()
        show("这一周没有符合筛选条件的已完成记录。")
        control("filter-work").performClick()
        compose.assertWeekTotal("25 分钟", 1, 1)
        editManual()
        control("edit-work").assertIsSelected()
        control("edit-none").performClick()
        compose.onNodeWithText("保存").performClick()
        assertEquals(first.copy(tagId = null), store.sessions.value.single())
        control("filter-none").performClick()
        compose.assertWeekTotal("25 分钟", 1, 1)
        record("today", first.id).assertDoesNotExist()
        assertEquals(0, countdownStarts)
    }

    @Test
    fun weeklyAndMonthlyFiltersIncludeOrphanedIdsUnderUntaggedAndLeaveTodayAlone() {
        focus.addManual("read", day, 25, "reading")
        focus.addManual("study", day, 10, "study")
        focus.addManual("plain", day, 5, null)
        focus.addManual("orphan", day, 7, "deleted")
        focus.addManual("sunday", day.minusDays(1), 20, "reading")
        focus.addManual("december", day.minusMonths(1), 30, "reading")
        focus.startFree("work")
        timer.advanceSeconds(120)
        clock.advanceSeconds(120)
        focus.cancel()
        val original = store.sessions.value
        launch()
        control("filter-all").assertIsSelected()
        compose.assertWeekTotal("47 分钟", 4, 1)
        control("filter-reading").performClick().assertIsSelected()
        compose.assertWeekTotal("25 分钟", 1, 1)
        record("review", "read").assert(hasText("阅读"))
        record("review", "study").assertDoesNotExist()
        capture("week")
        compose.selectReviewTab("月")
        control("filter-reading").assertIsSelected()
        compose.assertMonthTotal("45 分钟", 2, 2)
        capture("month")
        control("filter-none").performClick()
        compose.assertMonthTotal("12 分钟", 2, 1)
        record("review", "orphan").assertDoesNotExist()
        control("filter-all").performClick()
        compose.assertMonthTotal("1 小时 7 分钟", 5, 2)
        compose.selectReviewTab("周")
        control("filter-work").performClick()
        show("这一周没有符合筛选条件的已完成记录。")
        compose.onNodeWithTag("goal-edit").assert(hasText("今日 47 分钟"))
        control("start-none").assertIsSelected()
        assertEquals(2820, focus.todaySummary().totalSeconds)
        assertEquals(original, store.sessions.value)
    }

    @Test
    fun managementRetriesFailedCreationRenamesExistingRecordsAndConfirmsDeletion() {
        focus.addManual("history", day, 35, "reading")
        val original = store.sessions.value
        launch()
        control("start-manage").performClick()
        control("add")
        capture("manage")
        control("add").performClick()
        for (invalid in listOf(" 阅读 ", "无标签", "12345678901234567")) {
            input(invalid)
            control("save").performClick()
            tag("error").performScrollTo().assertIsDisplayed()
            assertEquals(0, labels.createCalls)
        }
        input("写作")
        compose.runOnIdle { labels.failNext = true }
        control("save").performClick()
        tag("error").performScrollTo().assertIsDisplayed()
        tag("name").assert(hasText("写作"))
        assertEquals(3, labels.tags.value.size)
        capture("failure")
        control("save").performClick()
        control("rename-new1")
        assertEquals(2, labels.createCalls)
        assertEquals(1, labels.tags.value.count { it.name == "写作" })

        control("rename-reading").performClick()
        input("深度阅读")
        control("save").performClick()
        control("close").performClick()
        control("start-reading").assert(hasText("深度阅读"))
        record("today", "history").assert(hasText("深度阅读"))
        record("review", "history").assert(hasText("深度阅读"))
        assertEquals(original, store.sessions.value)

        control("start-manage").performClick()
        control("delete-reading").performClick()
        control("confirm-delete")
        capture("delete")
        control("cancel").performClick()
        assertTrue(labels.tags.value.any { it.id == "reading" })
        control("delete-reading").performClick()
        control("confirm-delete").performClick()
        control("close").performClick()
        tag("start-reading").assertDoesNotExist()
        tag("filter-reading").assertDoesNotExist()
        record("today", "history").assertDoesNotExist()
        control("filter-none").performClick()
        compose.assertWeekTotal("35 分钟", 1, 1)
        assertEquals(original, store.sessions.value)
    }

    @Test
    fun narrowDoubleFontKeepsSelectionManagementAndManualEditingReachable() {
        launch(narrow = true)
        control("start-none").assertIsSelected()
        control("start-reading").performClick().assertIsSelected()
        control("start-study")
        control("start-work")
        capture("narrow")
        control("start-manage").performClick()
        control("add")
        control("rename-reading")
        control("delete-work")
        capture("narrow-manage")
        control("close").performClick()
        compose.onNodeWithTag("manual-open-today").performScrollTo().performClick()
        control("manual-manage").performClick()
        control("close").performClick()
        control("manual-study").performClick().assertIsSelected()
        compose.onNodeWithTag("manual-save").performScrollTo().performClick()
        control("filter-study").performClick()
        compose.assertWeekTotal("25 分钟", 1, 1)
        editManual()
        control("edit-manage").performClick()
        control("close").performClick()
        control("edit-study").assertIsSelected()
        control("edit-none").performClick().assertIsSelected()
        capture("narrow-edit")
        compose.onNodeWithText("取消").performClick()
        assertEquals("study", store.sessions.value.single().tagId)
    }

    private fun input(text: String) {
        tag("name").performScrollTo().assertIsDisplayed().performTextReplacement(text)
    }

    private fun editManual() {
        compose.onNodeWithTag("manual-menu").performScrollTo().performClick()
        compose.onNodeWithText("更正手动补记").performClick()
    }

    private fun tag(part: String) = compose.onNodeWithTag("tag-$part")
    private fun record(area: String, id: String) =
        compose.onNodeWithTag("tag-$area-$id", useUnmergedTree = true)

    private fun control(part: String): SemanticsNodeInteraction =
        tag(part).performScrollTo().assertIsDisplayed().assertHasClickAction().assertIsEnabled()
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)

    private fun show(text: String) = compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()

    private fun advance(seconds: Long) {
        compose.runOnIdle {
            timer.advanceSeconds(seconds)
            clock.advanceSeconds(seconds)
        }
    }

    private fun launch(narrow: Boolean = false) {
        val app = ApplicationProvider.getApplicationContext<PillboxApplication>()
        val pillbox = PillboxService(clock, InMemoryPillboxStore())
        val period = PeriodService(clock, InMemoryPeriodStore())
        val goals = object : FocusGoalStore {
            override val goal = MutableStateFlow(FocusGoal())
            override suspend fun save(value: FocusGoal): Boolean = error("本次不编辑每日目标")
            override fun clear() = Unit
        }
        compose.setContent {
            val content: @Composable () -> Unit = {
                PillboxTheme {
                    PillboxApp(
                        storage = app.storage, pillbox = pillbox, period = period, focus = focus,
                        medicationClock = clock, focusGoalStore = goals, focusTagStore = labels,
                        onCountdownStarted = { countdownStarts++ },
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
        val tab = PillboxTab.FOCUS
        compose.onNodeWithContentDescription(tab.title + "，" + tab.description).performClick()
    }

    private class MemoryTags : FocusTagStore {
        override val tags = MutableStateFlow(
            listOf(FocusTag("reading", "阅读"), FocusTag("study", "学习"), FocusTag("work", "工作")),
        )
        var failNext = false
        var createCalls = 0
        private var sequence = 0

        override suspend fun create(name: String): Boolean {
            createCalls++
            if (failNext) {
                failNext = false
                return false
            }
            sequence++
            tags.value = tags.value + FocusTag("new$sequence", name)
            return true
        }

        override suspend fun rename(id: String, name: String): Boolean {
            if (tags.value.none { it.id == id }) return false
            tags.value = tags.value.map { if (it.id == id) it.copy(name = name) else it }
            return true
        }

        override suspend fun delete(id: String): Boolean {
            if (tags.value.none { it.id == id }) return false
            tags.value = tags.value.filterNot { it.id == id }
            return true
        }
    }

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("captureTags") != "true") return
        val source = InstrumentationRegistry.getInstrumentation()
        compose.waitForIdle()
        source.waitForIdleSync()
        SystemClock.sleep(400)
        val frame = checkNotNull(source.uiAutomation.takeScreenshot())
        try {
            val dir = File(source.targetContext.filesDir, "tags-qa").apply { mkdirs() }
            File(dir, "tags-$name.png").outputStream().use {
                check(frame.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            frame.recycle()
        }
    }
}
