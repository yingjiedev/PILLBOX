package com.pillbox.core.model.focus

import com.pillbox.core.model.clock.FakeMonotonicTimer
import com.pillbox.core.model.clock.MutableClock
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.contract.WriteResult.Reason
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneOffset
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FocusCountdownTest {

    private val clock = MutableClock(Instant.parse("2027-01-31T23:59:30Z"), ZoneOffset.UTC)
    private val timer = FakeMonotonicTimer()
    private val store = FakeFocusStore()
    private val focus = FocusService(clock, store, timer)

    @Test
    fun `前台检查迟到也只结算目标秒数并按开始日统计`() = runTest {
        val started = (focus.start(60) as WriteResult.Ok).value
        backgroundScope.launch { focus.runForegroundTimer() }
        runCurrent()

        advanceClocks(20)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(20, focus.todaySummary().running?.elapsedSeconds)
        advanceClocks(55)
        advanceTimeBy(1_000)
        runCurrent()

        val completed = store.sessions.value.single()
        assertEquals(FocusStatus.COMPLETED, completed.status)
        assertEquals(60, completed.activeSeconds)
        assertEquals(started.startedAt.plusSeconds(60), completed.endedAt)
        assertEquals(started.date, completed.date)
        assertEquals(WriteResult.Ok(completed), focus.finish(started.id))
        assertEquals(0, focus.todaySummary().sessionCount)
        assertEquals(completed, focus.todaySummary().carryOver)
        val week = focus.weekSummary(started.date)
        val month = focus.monthSummary(YearMonth.from(started.date))
        assertEquals(60, week.totalSeconds)
        assertEquals(1, week.sessionCount)
        assertEquals(60, month.totalSeconds)
        assertEquals(1, month.sessionCount)
        assertEquals(0, focus.weekSummary(clock.today()).totalSeconds)
        assertEquals(0, focus.monthSummary(YearMonth.from(clock.today())).totalSeconds)
    }

    @Test
    fun `午夜后唤醒不把午夜前到点的会话显示为跨日`() = runTest {
        val started = (focus.start(20) as WriteResult.Ok).value
        advanceClocks(7)
        focus.flush()
        advanceClocks(120)

        backgroundScope.launch { focus.runForegroundTimer() }
        runCurrent()
        focus.flush()

        val completed = store.sessions.value.single()
        assertEquals(started.startedAt.plusSeconds(20), completed.endedAt)
        assertEquals(20, completed.activeSeconds)
        assertEquals(1, focus.weekSummary(started.date).sessionCount)
        assertNull(focus.todaySummary().carryOver)
        assertNull(focus.todaySummary().running)
    }

    @Test
    fun `恢复时先收到过期取消仍按暂停后的截止时点完成且只结算一次`() {
        val started = (focus.start(20) as WriteResult.Ok).value
        advanceClocks(7)
        focus.pause(started.id)
        advanceClocks(60)
        focus.resume(started.id)
        advanceClocks(30)

        repeat(2) { focus.cancel(started.id) }
        focus.flush()
        val completed = store.sessions.value.single()
        assertEquals(FocusStatus.COMPLETED, completed.status)
        assertEquals(started.startedAt.plusSeconds(80), completed.endedAt)
        assertEquals(20, completed.activeSeconds)
        assertEquals(completed, focus.todaySummary().carryOver)
        assertEquals(WriteResult.Ok(completed), focus.finish(started.id))
    }

    @Test
    fun `同次开机重开时已到点则按原截止时间结算`() {
        val started = (focus.start(60) as WriteResult.Ok).value
        advanceClocks(20)
        focus.flush()
        advanceClocks(3_600)

        val reopened = FocusService(clock, FakeFocusStore(store.sessions.value), timer)
        assertNull(reopened.todaySummary().running)
        advanceClocks(90)
        val completed = (reopened.finish(started.id) as WriteResult.Ok).value
        assertEquals(started.startedAt.plusSeconds(60), completed.endedAt)
        assertEquals(60, completed.activeSeconds)
    }

    @Test
    fun `锁屏挂起后恢复检查使用同一进程的单调时钟`() = runTest {
        val foreground = backgroundScope.launch { focus.runForegroundTimer() }
        focus.start(60)
        runCurrent()
        advanceClocks(20)

        focus.flush()
        foreground.cancelAndJoin()
        timer.advanceSeconds(55)
        clock.advanceSeconds(-3_600)
        assertEquals(FocusStatus.RUNNING, store.sessions.value.single().status)
        assertEquals(20, store.sessions.value.single().activeSeconds)

        backgroundScope.launch { focus.runForegroundTimer() }
        runCurrent()
        val summary = focus.todaySummary()
        assertNull(summary.running)
        assertEquals(60, summary.totalSeconds)
        assertEquals(1, summary.sessionCount)
    }

    @Test
    fun `设备重启保留进度并暂停直到用户继续`() = runTest {
        focus.start(60)
        advanceClocks(20)
        focus.flush()
        advanceClocks(3_600)

        val reopenedTimer = FakeMonotonicTimer(boot = 2)
        val reopened = FocusService(clock, FakeFocusStore(store.sessions.value), reopenedTimer)
        backgroundScope.launch { reopened.runForegroundTimer() }
        runCurrent()
        assertEquals(20, reopened.todaySummary().running?.elapsedSeconds)

        assertEquals(RunningState.PAUSED, reopened.todaySummary().running?.state)
        reopened.resume()
        runCurrent()
        reopenedTimer.advanceSeconds(39)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(59, reopened.todaySummary().running?.elapsedSeconds)

        reopenedTimer.advanceSeconds(1)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(60, reopened.todaySummary().carryOver?.activeSeconds)
        assertNull(reopened.todaySummary().running)
    }

    @Test
    fun `暂停跨过原倒计时截止时点后继续计时`() = runTest {
        val started = (focus.start(60) as WriteResult.Ok).value
        backgroundScope.launch { focus.runForegroundTimer() }
        runCurrent()
        advanceClocks(20)
        focus.pause(started.id)
        advanceClocks(55)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(RunningState.PAUSED, focus.todaySummary().running?.state)
        assertEquals(20, focus.todaySummary().running?.elapsedSeconds)

        focus.resume(started.id)
        runCurrent()
        advanceClocks(40)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(60, focus.todaySummary().carryOver?.activeSeconds)
    }

    @Test
    fun `手动结束和旧会话操作不会重复结算或改变新会话`() = runTest {
        val first = (focus.start(60) as WriteResult.Ok).value
        backgroundScope.launch { focus.runForegroundTimer() }
        runCurrent()
        advanceClocks(75)
        assertEquals(60, (focus.finish(first.id) as WriteResult.Ok).value.activeSeconds)
        val second = (focus.start(60) as WriteResult.Ok).value

        assertEquals(WriteResult.Error(Reason.NO_RUNNING_SESSION), focus.finish(first.id))
        assertEquals(WriteResult.Error(Reason.NO_RUNNING_SESSION), focus.pause(first.id))
        focus.cancel(first.id)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(second.id, focus.todaySummary().running?.id)

        focus.onDataCleared()
        val third = (focus.start(60) as WriteResult.Ok).value
        assertEquals(WriteResult.Error(Reason.NO_RUNNING_SESSION), focus.finish(second.id))
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(third, store.sessions.value.single())
    }

    @Test
    fun `自由计时超过预设时长仍运行并可手动结束`() = runTest {
        val started = (focus.startFree() as WriteResult.Ok).value
        backgroundScope.launch { focus.runForegroundTimer() }
        runCurrent()
        advanceClocks(7_200)
        advanceTimeBy(1_000)
        runCurrent()

        assertNull(started.targetSeconds)
        assertEquals(started.id, focus.todaySummary().running?.id)
        assertEquals(7_200, (focus.finish(started.id) as WriteResult.Ok).value.activeSeconds)
    }

    private fun advanceClocks(seconds: Long) {
        clock.advanceSeconds(seconds)
        timer.advanceSeconds(seconds)
    }
}
