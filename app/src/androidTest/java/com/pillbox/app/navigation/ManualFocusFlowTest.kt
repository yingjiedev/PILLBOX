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
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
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
import com.pillbox.app.PillboxApp
import com.pillbox.app.PillboxApplication
import com.pillbox.core.data.store.RoomFocusStore
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.clock.FakeMonotonicTimer
import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.focus.FocusStatus
import com.pillbox.core.model.focus.FocusStorageState
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.period.InMemoryPeriodStore
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.model.store.FocusSessionStore
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** #113 从底部导航进入专注页。保留实际写入队列，所有记录和故障均在用例内合成。 */
@RunWith(AndroidJUnit4::class)
class ManualFocusFlowTest {
    @get:Rule val compose = createComposeRule()

    private val day = LocalDate.of(2027, 1, 25)
    private val zone = ZoneId.of("Asia/Shanghai")
    private val clock = FixedClock(day.atTime(11, 37).atZone(zone).toInstant(), zone)
    private val timer = FakeMonotonicTimer()
    private val disk = MemoryDisk()
    private val store = RoomFocusStore(disk)
    private val focus = FocusService(clock, store, timer)
    private var countdownStarts = 0

    @Test
    fun todayRejectsInvalidMinutesThenSavesOneManualEntryWithoutClockTimes() {
        launch()
        show("今天还没有专注记录")
        control("open-today")
        capture("empty")
        control("open-today").performClick()
        control("date").assert(hasText("计入 2027年1月25日 · 周一"))
        control("preset-25").assertIsSelected()
        tag("minutes").assert(hasText("25"))
        control("save")
        capture("today")
        for (invalid in listOf("", "0", "1441", "2.5")) {
            tag("minutes").performScrollTo().performTextReplacement(invalid)
            tag("error").assertExists()
            tag("save").assertIsNotEnabled()
        }
        tag("minutes").performImeAction()
        tag("error").performScrollTo().assertIsDisplayed()
        capture("invalid")
        control("cancel").performClick()
        tag("form").assertDoesNotExist()
        assertTrue(store.sessions.value.isEmpty())

        control("open-today").performClick()
        control("preset-25").assertIsSelected()
        val save = control("save")
        val repeatClick = checkNotNull(save.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        save.performClick()
        // 重放同一条点击回调，验证一次编辑只生成一个请求标识。
        compose.runOnIdle { repeatClick() }
        awaitWrites()
        tag("form").assertDoesNotExist()
        assertEquals(1, disk.writes)
        val entry = disk.rows.single()
        assertTrue(entry.manual)
        assertEquals(day, entry.date)
        assertEquals(1500, entry.activeSeconds)
        assertEquals(FocusStatus.COMPLETED, entry.status)
        assertNull(entry.displayStartedAt)
        assertNull(entry.displayEndedAt)
        assertNull(focus.todaySummary().running)
        assertEquals(0, countdownStarts)
        tag("today-record").performScrollTo().assertIsDisplayed()
            .assert(hasText("手动补记")).assert(hasText("25 分钟"))
        compose.onNodeWithText("11:37", substring = true).assertDoesNotExist()
        capture("saved")
        compose.assertWeekTotal("25 分钟", 1, 1)
        assertManualReview("25 分钟")
        compose.selectReviewTab("月")
        compose.assertMonthTotal("25 分钟", 1, 1)
        assertManualReview("25 分钟")
    }

    @Test
    fun emptyWeekDayCanBeFilledThenCorrectedAndDeletedFromMonthReview() {
        launch()
        compose.reviewControl("2027年1月26日").assertIsNotEnabled()
        compose.reviewControl("上一周").performClick()
        compose.reviewControl("2027年1月22日").performClick()
        show("这一天没有专注记录")
        control("open-week").performClick()
        control("date").assert(hasText("计入 2027年1月22日 · 周五"))
        control("preset-45").performClick().assertIsSelected()
        tag("minutes").assert(hasText("45"))
        control("save")
        capture("week")
        save()
        compose.assertWeekTotal("45 分钟", 1, 1)
        assertManualReview("45 分钟")
        assertEquals(day.minusDays(3), disk.rows.single().date)
        assertEquals(0, focus.todaySummary().sessionCount)
        compose.selectReviewTab("月")
        compose.assertMonthTotal("45 分钟", 1, 1)
        compose.reviewControl("2027年1月22日").assertIsSelected()
        control("menu").assert(hasContentDescription("更多操作，手动补记，45 分钟")).performClick()
        compose.onNodeWithText("更正手动补记").performClick()
        compose.onNodeWithText("更正手动补记").assertIsDisplayed()
        compose.onNode(hasSetTextAction() and hasText("45")).performTextReplacement("37")
        compose.onNodeWithText("保存").performClick()
        awaitWrites()
        compose.assertMonthTotal("37 分钟", 1, 1)
        assertManualReview("37 分钟")
        assertTrue(disk.rows.single().manual)
        assertNull(disk.rows.single().endedAt)
        capture("month-saved")
        control("menu").performClick()
        compose.onNodeWithText("删除手动补记").performClick()
        compose.onNodeWithText("删除这条手动补记").assertIsDisplayed()
        compose.onNodeWithText("确认删除").performClick()
        awaitWrites()
        assertTrue(disk.rows.isEmpty())
        tag("review-record").assertDoesNotExist()
        show("这个月还没有完成的专注记录。")
        compose.selectReviewTab("周")
        show("这一周还没有完成的专注记录。")
    }

    @Test
    fun monthFormPrefillsSelectedDayAndPickerCanMoveTheEntryToAnotherPastDate() {
        launch()
        compose.selectReviewTab("月")
        compose.reviewControl("2027年1月26日").assertIsNotEnabled()
        compose.reviewControl("2027年1月23日").performClick()
        control("open-month").performClick()
        control("date").assert(hasText("计入 2027年1月23日 · 周六"))
        control("save")
        capture("month")
        control("date").performClick()
        compose.onNodeWithContentDescription("2027年1月26日，星期二").assertDoesNotExist()
        compose.onNodeWithContentDescription("2027年1月24日，星期日").performClick()
        tag("date-confirm").assertIsDisplayed().assertIsEnabled().performClick()
        control("date").assert(hasText("计入 2027年1月24日 · 周日"))
        tag("minutes").performScrollTo().performTextReplacement("32")
        tag("minutes").performImeAction()
        save()
        compose.reviewControl("2027年1月24日").assertIsSelected()
        assertManualReview("32 分钟")
        compose.assertMonthTotal("32 分钟", 1, 1)
        assertTrue(focus.sessionsOn(day.minusDays(2)).isEmpty())
        assertEquals(day.minusDays(1), disk.rows.single().date)
        assertNull(focus.todaySummary().carryOver)
        assertEquals(0, focus.todaySummary().totalSeconds)
    }

    @Test
    fun failedPersistenceRetriesAcceptedRequestAndReopensOnce() {
        launch()
        disk.failWrite = true
        control("open-today").performClick()
        control("preset-15").performClick()
        save()
        compose.onNodeWithText("专注变更尚未保存，退出后可能丢失。").assertIsDisplayed()
        assertTrue(disk.rows.isEmpty())
        val accepted = store.sessions.value.single()
        tag("today-record").performScrollTo().assertIsDisplayed()
        capture("failure")
        disk.failWrite = false
        compose.onNodeWithText("重试").performClick()
        awaitWrites()
        compose.onNodeWithText("重试").assertDoesNotExist()
        assertEquals(FocusStorageState.SAVED, focus.storageState.value)
        assertEquals(listOf(accepted), disk.rows)
        assertEquals(1, disk.writes)
        val reopened = FocusService(clock, RoomFocusStore(disk), timer)
        runBlocking { withTimeout(5000) { reopened.awaitLoaded() } }
        assertEquals(listOf(accepted), reopened.sessionsOn(day))
        assertEquals(900, reopened.todaySummary().totalSeconds)
        assertEquals(1, reopened.todaySummary().sessionCount)
    }

    @Test
    fun addingDuringCountdownPreservesTimerAndDoesNotRequestAnotherAlert() {
        launch()
        show("开始专注").performClick()
        awaitWrites()
        val before = disk.rows.single()
        assertEquals(FocusStatus.RUNNING, before.status)
        assertEquals(1, countdownStarts)
        control("open-today").performClick()
        control("preset-60").performClick()
        save()
        assertEquals(1, countdownStarts)
        assertEquals(before, disk.rows.single { !it.manual })
        assertEquals(before.id, focus.todaySummary().running?.id)
        assertEquals(3600, focus.todaySummary().totalSeconds)
        assertEquals(1, focus.todaySummary().sessionCount)
        show("暂停").performClick()
        awaitWrites()
        assertTrue(disk.rows.single { !it.manual }.paused)
    }

    @Test
    fun narrowDoubleFontKeepsPresetsInputCancelAndSaveReachable() {
        launch(narrow = true)
        control("open-today").performClick()
        control("cancel")
        control("date")
        control("preset-15")
        control("preset-25").assertIsSelected()
        capture("narrow")
        control("preset-45")
        control("preset-60").performClick().assertIsSelected()
        tag("minutes").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            .performTextReplacement("18")
        tag("minutes").performImeAction()
        control("save")
        capture("narrow-save")
        save()
        tag("today-record").performScrollTo().assertIsDisplayed().assert(hasText("18 分钟"))
        assertManualReview("18 分钟")
        control("menu")
        assertEquals(1080, disk.rows.single().activeSeconds)
    }

    private fun assertManualReview(duration: String) {
        tag("review-record").performScrollTo().assertIsDisplayed()
            .assert(hasContentDescription("手动补记，$duration，已完成"))
        compose.onNodeWithContentDescription("11:37", substring = true).assertDoesNotExist()
    }

    private fun tag(part: String) = compose.onNodeWithTag("manual-$part")

    private fun control(part: String): SemanticsNodeInteraction =
        tag(part).performScrollTo().assertIsDisplayed().assertIsEnabled().assertHasClickAction()
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)

    private fun show(text: String) = compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()

    private fun save() {
        control("save").performClick()
        awaitWrites()
        tag("form").assertDoesNotExist()
    }

    private fun awaitWrites() = runBlocking { withTimeout(5000) { store.awaitPendingWrites() } }

    private fun launch(narrow: Boolean = false) {
        awaitWrites()
        val app = ApplicationProvider.getApplicationContext<PillboxApplication>()
        val pillbox = PillboxService(clock, InMemoryPillboxStore())
        val period = PeriodService(clock, InMemoryPeriodStore())
        compose.setContent {
            val content: @Composable () -> Unit = {
                PillboxTheme {
                    PillboxApp(
                        storage = app.storage, pillbox = pillbox, period = period, focus = focus,
                        medicationClock = clock, onCountdownStarted = { countdownStarts++ },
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

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("captureManual") != "true") return
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        compose.waitForIdle()
        instrumentation.waitForIdleSync()
        SystemClock.sleep(500)
        val frame = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        try {
            val dir = File(instrumentation.targetContext.filesDir, "manual-qa").apply { mkdirs() }
            File(dir, "manual-$name.png").outputStream().use {
                check(frame.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            frame.recycle()
        }
    }

    private class MemoryDisk : FocusSessionStore {
        val rows = mutableListOf<FocusSession>()
        @Volatile var failWrite = false
        var writes = 0

        override suspend fun allSessions() = rows.toList()
        override suspend fun sessionsOn(date: LocalDate) = rows.filter { it.date == date }
        override suspend fun runningSession() = rows.find { it.status == FocusStatus.RUNNING }

        override suspend fun upsertSession(session: FocusSession) {
            check(!failWrite)
            writes++
            rows.removeAll { it.id == session.id }
            rows.add(session)
        }

        override suspend fun deleteSession(id: String) {
            rows.removeAll { it.id == id }
        }

        override suspend fun clearSessions() = rows.clear()
    }
}
