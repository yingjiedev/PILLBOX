package com.pillbox.app.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pillbox.app.FocusAlertSettings
import com.pillbox.app.PillboxApp
import com.pillbox.app.PillboxApplication
import com.pillbox.core.data.store.RoomFocusStore
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.clock.FakeMonotonicTimer
import com.pillbox.core.model.clock.MutableClock
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.focus.FocusStatus
import com.pillbox.core.model.focus.FocusStorageState
import com.pillbox.core.model.focus.RunningState
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.period.InMemoryPeriodStore
import com.pillbox.core.model.period.PeriodService
import com.pillbox.core.model.store.FocusSessionStore
import com.pillbox.core.testing.SampleData
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 只替换最底层读写，保留应用导航、业务服务和实际的串行重试队列。 */
@RunWith(AndroidJUnit4::class)
class FocusStorageFlowTest {
    @get:Rule val compose = createComposeRule()
    private val clock = MutableClock(SampleData.at(2026, 12, 7, 12, 0), ZoneId.of("Asia/Shanghai"))
    private val timer = FakeMonotonicTimer()
    private val disk = FaultDisk()
    private lateinit var store: RoomFocusStore
    private lateinit var focus: FocusService
    private lateinit var inputMode: InputModeManager

    @Test
    fun failedLoadHidesEmptyHistoryAndQuickStartUntilRetryRestoresIt() {
        disk.rows += SampleData.baseFocusSession()
        disk.fail = true
        launch()
        notice("无法读取专注记录，请重试后再开始。")
        absent("本次 25 分钟")
        absent("开始专注")
        absent("本周还没有完成的专注记录")
        openFocus()
        absent("还没有历史记录")
        absent("专注回顾")
        absent("这个月还没有完成的专注记录。")
        absent("开始专注")
        val load = CompletableDeferred<Unit>()
        disk.blockRead = load
        try {
            disk.fail = false
            compose.onNodeWithText("重试").performClick()
            notice("正在读取专注记录…")
            absent("专注回顾")
            absent("这个月还没有完成的专注记录。")
        } finally {
            load.complete(Unit)
        }
        awaitWrites()
        compose.assertWeekTotal("25 分钟", 1, 1)
        compose.selectReviewTab("月")
        compose.assertMonthTotal("25 分钟", 1, 1)
        compose.assertReviewSession("09:30 – 09:55", "25 分钟")
        openToday()
        show("本周累计 25 分钟 · 1 段")
        show("本次 25 分钟")
        show("开始专注")
    }

    @Test
    fun alertActionStaysAccessibleAcrossStartPauseAndReviewAtLargeFont() {
        val alerts = ApplicationProvider.getApplicationContext<PillboxApplication>().focusNotifications
        val enabled = alerts.status.value.enabled
        try {
            alerts.setEnabled(true)
            launch(narrow = true)
            openFocus()
            val bell = compose.onNodeWithContentDescription("结束提醒")
            bell.assertIsDisplayed().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
            if (alerts.status.value.allowed) {
                show("铃声与振动").assertHeightIsAtLeast(48.dp)
                show("试发提醒").assertHeightIsAtLeast(48.dp).performClick()
                compose.onNodeWithText("试发提醒").assertIsNotEnabled()
                show("已试发，请查收")
                assertEquals(null, focus.todaySummary().running)
            } else {
                show("开启通知").assertHeightIsAtLeast(48.dp)
                absent("试发提醒")
            }
            show("倒计时结束提醒").assertHeightIsAtLeast(48.dp).performClick()
            absent("试发提醒")
            compose.onNodeWithText("完成").performClick()
            bell.assert(hasStateDescription("已关闭"))

            show("开始专注").performClick()
            bell.assertIsDisplayed().performClick()
            show("倒计时结束提醒").performClick()
            compose.onNodeWithText("完成").performClick()
            show("暂停").performClick()
            bell.performScrollTo().assertIsDisplayed()
            show("专注回顾")
            show("继续").performClick()
            assertEquals(RunningState.RUNNING, focus.todaySummary().running?.state)
        } finally {
            alerts.setEnabled(enabled)
        }
    }

    @Test
    fun startingFromScrolledHistoryRevealsTimerAndPauseWithoutPullingBackLater() {
        launch()
        openFocus()
        show("专注回顾")
        show("开始专注").performClick()
        // 不调用 show，直接验证启动后的视口。
        compose.onNodeWithText("25:00").assertIsDisplayed()
        compose.onNodeWithText("暂停").assertIsDisplayed()

        show("专注回顾")
        compose.runOnIdle {
            timer.advanceSeconds(1)
            clock.advanceSeconds(1)
            focus.pause(checkNotNull(focus.todaySummary().running).id)
        }
        compose.onNodeWithText("专注回顾").assertIsDisplayed()
        show("继续")
    }

    @Test
    fun dialAndSessionRowsPauseAndResumeTogether() {
        launch()
        openFocus()
        show("开始专注").performClick()
        compose.runOnIdle {
            timer.advanceSeconds(660)
            clock.advanceSeconds(660)
        }
        show("暂停").performClick()
        awaitWrites()
        // 表盘、今日时段、历史明细共同展示暂停状态。
        compose.onAllNodes(hasText("已暂停")).assertCountEquals(3)
        absent("进行中")
        compose.runOnIdle {
            timer.advanceSeconds(120)
            clock.advanceSeconds(120)
        }
        show("14:00")
        show("继续").performClick()
        awaitWrites()
        absent("已暂停")
        compose.onAllNodes(hasText("进行中")).assertCountEquals(2)
        show("14:00")
    }

    @Test
    fun quickStartFinishEditAndDeleteRetryTheSameSessionAcrossTabs() {
        launch()
        disk.fail = true
        show("开始专注").performClick()
        awaitWrites()
        notice(SAVE_ERROR)
        openFocus()
        notice(SAVE_ERROR)
        timer.advanceSeconds(300)
        clock.advanceSeconds(300)
        show("结束并计入").performClick()
        awaitWrites()
        openToday()
        notice(SAVE_ERROR)
        retry()
        show("本周累计 5 分钟 · 1 段")
        assertEquals(300, disk.rows.single().activeSeconds)
        val id = disk.rows.single().id

        openFocus()
        disk.fail = true
        compose.openSessionMenu("12:00 – 12:05")
        compose.onNodeWithText("更正").performClick()
        compose.onNode(hasSetTextAction() and hasText("5")).performTextReplacement("8")
        compose.onNodeWithText("保存").performClick()
        awaitWrites()
        notice(SAVE_ERROR)
        compose.selectReviewTab("月")
        compose.assertMonthTotal("8 分钟", 1, 1)
        retry()
        assertEquals(id, disk.rows.single().id)
        assertEquals(480, disk.rows.single().activeSeconds)
        compose.selectReviewTab("周")
        compose.assertWeekTotal("8 分钟", 1, 1)
        compose.selectReviewTab("月")
        compose.assertMonthTotal("8 分钟", 1, 1)
        assertReopenedTotals(480, 1)

        disk.fail = true
        compose.openSessionMenu("12:00 – 12:08")
        compose.onNodeWithText("删除").performClick()
        compose.onNodeWithText("确认删除").performClick()
        awaitWrites()
        notice("专注记录删除失败，重开后可能再次出现。")
        show("这个月还没有完成的专注记录。")
        openToday()
        retry()
        assertTrue(disk.rows.isEmpty())
        show("本周还没有完成的专注记录")
        assertReopenedTotals(0, 0)
    }

    @Test
    fun countdownSettlesOnTodayAndRetriesTheSameRecord() {
        launch()
        openFocus()
        show("自由计时").performClick()
        val minutes = compose.onNode(hasSetTextAction())
        minutes.performTextReplacement("1")
        minutes.performImeAction()
        show("开始专注").performClick()
        awaitWrites()
        val started = disk.rows.single()
        assertEquals(60, started.targetSeconds)
        assertEquals(FocusStatus.RUNNING, started.status)

        compose.runOnIdle {
            timer.advanceSeconds(20)
            clock.advanceSeconds(20)
        }
        openToday()
        show("进行中")
        show("已完成 0 段会话")

        disk.fail = true
        compose.runOnIdle {
            timer.advanceSeconds(55)
            clock.advanceSeconds(55)
        }
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("已完成 1 段会话")).fetchSemanticsNodes().isNotEmpty()
        }
        awaitWrites()
        absent("进行中")
        show("本周累计 1 分钟 · 1 段")
        notice(SAVE_ERROR)
        assertEquals(started, disk.rows.single())

        retry()
        val completed = disk.rows.single()
        assertEquals(started.id, completed.id)
        assertEquals(FocusStatus.COMPLETED, completed.status)
        assertEquals(60, completed.activeSeconds)
        openFocus()
        compose.onNodeWithContentDescription("已完成 1 段，共 1 分钟").performScrollTo().assertIsDisplayed()
        compose.selectReviewTab("月")
        compose.assertMonthTotal("1 分钟", 1, 1)
        assertReopenedTotals(60, 1)
    }

    @Test
    fun shortSessionShowsSecondsAndOpensTodaysHistory() {
        launch()
        openFocus()
        show("开始专注").assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle {
            timer.advanceSeconds(7)
            clock.advanceSeconds(7)
        }
        show("结束并计入").performClick()
        awaitWrites()
        show("今日已专注 7 秒")
        compose.onNodeWithContentDescription("已完成 1 段，共 7 秒").performScrollTo().assertIsDisplayed()
        show("查看记录").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        compose.reviewSession("12:00 – 12:00", "7 秒").assertIsDisplayed().assert(hasText("提前结束"))
        compose.assertReviewSession("12:00 – 12:00", "7 秒", "25 分钟")
        compose.assertWeekTotal("7 秒", 1, 1)
        compose.selectReviewTab("月")
        compose.assertMonthTotal("7 秒", 1, 1)
        assertReopenedTotals(7, 1)
    }

    @Test
    fun invalidDurationDisablesStartAndSteppingUpdatesTheCountdown() {
        launch()
        openFocus()
        show("自由计时").performClick()
        val input = compose.onNode(hasSetTextAction())
        input.performScrollTo().performTextReplacement("181")
        show("请输入 1–180 分钟")
        show("开始专注").assertIsNotEnabled()
        input.performTextReplacement("14")
        input.performImeAction()
        compose.onNodeWithContentDescription("增加一分钟").performScrollTo().performClick()
        show("15:00")
        show("开始专注").performClick()
        awaitWrites()
        assertEquals(900, disk.rows.single().targetSeconds)
    }

    @Test
    fun draggingTheFlowerAdjustsTheSameMinutesAsTheAccessibleDial() {
        launch()
        openFocus()
        show("自由计时").performClick()
        val input = compose.onNode(hasSetTextAction())
        input.performScrollTo().performTextReplacement("15")
        input.performImeAction()
        show("15:00").performTouchInput {
            swipe(Offset(width * .5f, width * .08f), Offset(width * .60f, width * .09f))
        }
        show("18:00").performSemanticsAction(SemanticsActions.SetProgress) { it(25f) }
        show("25:00")
        input.assert(hasText("25"))
    }

    @Test
    fun emptyCustomDurationStartsFreeCounting() {
        launch()
        openFocus()
        show("自由计时").performClick()
        show("00:00")
        show("开始专注").performClick()
        awaitWrites()
        show("结束并计入")
        assertNull(disk.rows.single().targetSeconds)
    }

    @Test
    fun largeTextKeepsClockAndMinuteUnitReadableOnNarrowScreens() {
        launch(narrow = true)
        openFocus()
        show("自由计时").performClick()
        val input = compose.onNode(hasSetTextAction())
        input.performScrollTo().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
            .performTextReplacement("180")
        input.performImeAction()
        input.assert(hasText("180"))
        for (label in listOf("分钟", "倒计时", "3:00:00")) {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(label, useUnmergedTree = true)
                .performScrollTo().assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertTrue(
                "$label 不应被裁切，容器 ${layout.size}，排版宽高 ${layout.multiParagraph.width} × ${layout.multiParagraph.height}",
                !layout.hasVisualOverflow && layout.lineCount == 1 && layout.getLineEnd(0) == label.length,
            )
        }
        compose.onAllNodes(hasText("今日已专注", substring = true)).assertCountEquals(0)
        show("今日专注")
        compose.onNodeWithContentDescription("减少一分钟").performScrollTo()
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        show("开始专注").performClick()
        // 目标也显示在回顾行，先核对表盘下方独立的目标提示。
        compose.onNode(hasText("目标 3 小时") and !hasContentDescription("目标 3 小时", substring = true))
            .performScrollTo().assertIsDisplayed()
        show("结束并计入").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
    }

    @Test
    fun discardingRequiresConfirmationAndGoingBackPreservesPausedTime() {
        launch()
        openFocus()
        show("开始专注").performClick()
        compose.runOnIdle {
            timer.advanceSeconds(37)
            clock.advanceSeconds(37)
        }
        show("暂停").performClick()
        awaitWrites()
        val id = disk.rows.single().id
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        show("放弃本次").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("已专注 37 秒。", substring = true).assertIsDisplayed()
        compose.onNodeWithText("返回计时").assertHeightIsAtLeast(48.dp)
            .assertIsFocused().performClick()
        show("继续")
        assertEquals(RunningState.PAUSED, focus.todaySummary().running?.state)
        assertEquals(id, focus.todaySummary().running?.id)
        show("放弃本次").performClick()
        compose.onNodeWithText("确认放弃").assertHeightIsAtLeast(48.dp).performClick()
        awaitWrites()
        assertEquals(FocusStatus.CANCELLED, disk.rows.single().status)
        assertEquals(37, disk.rows.single().activeSeconds)
        // 今日专注与历史明细使用同一个实际时长。
        show("取消前 37 秒")
        compose.reviewSession("12:00 – 12:00", "37 秒")
            .performScrollTo().assertIsDisplayed().assert(hasText("已取消"))
        assertReopenedTotals(0, 0)
    }

    @Test
    fun pendingDiscardCannotCancelANewerSession() {
        launch()
        openFocus()
        show("开始专注").performClick()
        show("放弃本次").performClick()
        val oldConfirm = checkNotNull(
            compose.onNodeWithText("确认放弃").fetchSemanticsNode().config[SemanticsActions.OnClick].action,
        )
        val newId = compose.runOnIdle {
            timer.advanceSeconds(1500)
            clock.advanceSeconds(1500)
            check(focus.finish() is WriteResult.Ok)
            check(focus.startFree() is WriteResult.Ok)
            checkNotNull(focus.todaySummary().running).id
        }
        absent("确认放弃")
        // 重放旧弹窗的点击事件，模拟结算与点击几乎同时发生。
        compose.runOnIdle { oldConfirm() }
        awaitWrites()
        assertEquals(newId, focus.todaySummary().running?.id)
        assertEquals(1500, focus.todaySummary().totalSeconds)
        assertEquals(1, focus.todaySummary().sessionCount)
    }

    @Test
    fun clearInvalidatesTheInFlightRetryAndItsMessage() {
        disk.rows += SampleData.baseFocusSession()
        launch()
        disk.fail = true
        show("开始专注").performClick()
        awaitWrites()
        notice(SAVE_ERROR)
        disk.fail = false
        val gate = CompletableDeferred<Unit>()
        disk.blockWrite = gate
        try {
            compose.onNodeWithText("重试").performClick()
            runBlocking { withTimeout(5000) { disk.entered.await() } }
            notice("正在保存专注变更…")
            absent("重试")
            compose.runOnIdle {
                focus.retryStorage()
                focus.onDataCleared()
            }
        } finally {
            gate.complete(Unit)
        }
        awaitWrites()
        assertEquals(1, disk.writes)
        assertTrue(disk.rows.isEmpty())
        absent(SAVE_ERROR)
        absent("重试")
        show("开始专注")
        openFocus()
        show("还没有历史记录")
        compose.selectReviewTab("月")
        show("这个月还没有完成的专注记录。")
        assertReopenedTotals(0, 0)
    }

    @Test
    fun failedClearHasItsOwnRetryAndNeverReplaysTheFailedSave() {
        launch()
        disk.fail = true
        show("开始专注").performClick()
        awaitWrites()
        compose.runOnIdle { focus.onDataCleared() }
        awaitWrites()
        absent(SAVE_ERROR)
        notice("专注记录未能完全清除，请重试。")
        retry()
        assertEquals(0, disk.writes)
        show("开始专注")
    }

    private fun assertReopenedTotals(seconds: Int, count: Int) {
        // 重建队列和业务服务，只从已写入的合成记录恢复。
        val reopened = FocusService(clock, RoomFocusStore(disk), timer)
        runBlocking { withTimeout(5000) { reopened.awaitLoaded() } }
        assertEquals(FocusStorageState.SAVED, reopened.storageState.value)
        val day = reopened.todaySummary()
        val week = reopened.weekSummary(clock.today())
        val month = reopened.monthSummary(YearMonth.from(clock.today()))
        assertEquals(seconds, day.totalSeconds)
        assertEquals(seconds, week.totalSeconds)
        assertEquals(seconds, month.totalSeconds)
        assertEquals(count, day.sessionCount)
        assertEquals(count, week.sessionCount)
        assertEquals(count, month.sessionCount)
        assertEquals(count, month.activeDayCount)
    }

    private fun launch(narrow: Boolean = false) {
        store = RoomFocusStore(disk)
        focus = FocusService(clock, store, timer)
        awaitWrites()
        val app = ApplicationProvider.getApplicationContext<PillboxApplication>()
        val pillbox = PillboxService(clock, InMemoryPillboxStore())
        val period = PeriodService(clock, InMemoryPeriodStore())
        compose.setContent {
            inputMode = LocalInputModeManager.current
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides if (narrow) Density(density.density, 2f) else density) {
                Box(if (narrow) Modifier.sizeIn(maxWidth = 320.dp, maxHeight = 693.dp) else Modifier) {
                    PillboxTheme {
                        PillboxApp(
                            app.storage, pillbox, period, focus, clock,
                            alertSettings = {
                                FocusAlertSettings(app.focusNotifications, focus::refreshAlert, {}, {})
                            },
                        )
                    }
                }
            }
        }
    }

    private fun retry() {
        disk.fail = false
        compose.onNodeWithText("重试").performClick()
        awaitWrites()
        assertEquals(FocusStorageState.SAVED, focus.storageState.value)
        absent("重试")
    }

    private fun awaitWrites() = runBlocking { withTimeout(5000) { store.awaitPendingWrites() } }
    private fun show(text: String) = compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()
    private fun notice(text: String) = compose.onNodeWithText(text).assertIsDisplayed()
    private fun absent(text: String) = compose.onNodeWithText(text).assertDoesNotExist()
    private fun openFocus() = compose.onNodeWithContentDescription("专注，专注页，查看计时与今日累计").performClick()
    private fun openToday() = compose.onNodeWithContentDescription("今日，今日页，查看当天服药、经期和专注摘要").performClick()

    private class FaultDisk : FocusSessionStore {
        val rows = mutableListOf<FocusSession>()
        @Volatile var fail = false
        var writes = 0
        val entered = CompletableDeferred<Unit>()
        @Volatile var blockRead: CompletableDeferred<Unit>? = null
        @Volatile var blockWrite: CompletableDeferred<Unit>? = null

        override suspend fun allSessions(): List<FocusSession> {
            check(!fail)
            blockRead?.await()
            return rows.toList()
        }

        override suspend fun sessionsOn(date: LocalDate) = rows.filter { it.date == date }
        override suspend fun runningSession() = rows.find { it.status == FocusStatus.RUNNING }

        override suspend fun upsertSession(session: FocusSession) {
            check(!fail)
            entered.complete(Unit)
            blockWrite?.await()
            writes++
            rows.removeAll { it.id == session.id }
            rows.add(session)
        }

        override suspend fun deleteSession(id: String) {
            check(!fail)
            rows.removeAll { it.id == id }
        }

        override suspend fun clearSessions() {
            check(!fail)
            rows.clear()
        }
    }

    private companion object {
        const val SAVE_ERROR = "专注变更尚未保存，退出后可能丢失。"
    }
}
