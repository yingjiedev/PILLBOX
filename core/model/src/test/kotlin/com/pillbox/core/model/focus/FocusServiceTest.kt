package com.pillbox.core.model.focus

import com.pillbox.core.model.clock.FakeMonotonicTimer
import com.pillbox.core.model.clock.MutableClock
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.contract.WriteResult.Reason
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * 专注模块的计时、暂停与结算规则。
 *
 * 覆盖 Issue #8 验收条件：预设/自定义时长、暂停不计入、只结算一次、
 * 取消不计入、跨午夜归属与系统时间回拨。
 */
class FocusServiceTest {

    private val baseDate: LocalDate = LocalDate.of(2026, 12, 7)
    private val zone: ZoneOffset = ZoneOffset.ofHours(8)
    private val startInstant: Instant = at(2026, 12, 7, 9, 30)

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Instant =
        LocalDateTime.of(year, month, day, hour, minute).toInstant(zone)

    private fun clock(at: Instant = startInstant) = MutableClock(at, zone)

    @Test
    fun `预设时长开始后运行态带目标与累计`() {
        val store = FakeFocusStore()
        val service = FocusService(clock(), store, FakeMonotonicTimer())

        val started = (service.start(25 * 60) as WriteResult.Ok).value

        assertEquals(25 * 60, started.targetSeconds)
        assertEquals(FocusStatus.RUNNING, started.status)
        val running = service.todaySummary().running
        assertEquals(25 * 60, running?.targetSeconds)
        assertEquals(0, running?.elapsedSeconds)
        assertEquals(1, store.sessions.value.size)
    }

    @Test
    fun `暂停时间不计入累计且恢复后继续累加`() {
        val timer = FakeMonotonicTimer()
        val clock = clock()
        val store = FakeFocusStore()
        val service = FocusService(clock, store, timer)

        service.start(25 * 60)
        timer.advanceSeconds(600)
        clock.advanceSeconds(600)
        service.pause()

        val paused = store.sessions.value.single()
        assertTrue(paused.paused)
        assertEquals(600, paused.activeSeconds)

        // 暂停期间时钟与单调计时都前进，但不进入累计。
        timer.advanceSeconds(300)
        clock.advanceSeconds(300)
        assertEquals(600, service.todaySummary().running?.elapsedSeconds)

        service.resume()
        timer.advanceSeconds(120)
        clock.advanceSeconds(120)
        val finished = (service.finish() as WriteResult.Ok).value

        assertEquals(720, finished.activeSeconds)
        assertEquals(720, service.todaySummary().totalSeconds)
    }

    @Test
    fun `重复结束只结算一次`() {
        val timer = FakeMonotonicTimer()
        val store = FakeFocusStore()
        val service = FocusService(clock(), store, timer)

        service.start(25 * 60)
        timer.advanceSeconds(600)
        val first = (service.finish() as WriteResult.Ok).value
        val second = (service.finish() as WriteResult.Ok).value

        assertEquals(first.id, second.id)
        assertEquals(600, second.activeSeconds)
        assertEquals(1, store.sessions.value.size)
        assertEquals(600, service.todaySummary().totalSeconds)
    }

    @Test
    fun `取消的会话不计入今日合计`() {
        val timer = FakeMonotonicTimer()
        val service = FocusService(clock(), FakeFocusStore(), timer)

        service.start(25 * 60)
        timer.advanceSeconds(600)
        service.cancel()

        val summary = service.todaySummary()
        assertEquals(0, summary.totalSeconds)
        assertEquals(0, summary.sessionCount)
        assertNull(summary.running)
        assertEquals(FocusStatus.CANCELLED, service.sessionsOn(baseDate).single().status)
    }

    @Test
    fun `跨午夜会话整体归属开始日并作为次日 carryOver 展示`() = runBlocking {
        val timer = FakeMonotonicTimer()
        val clock = clock(at(2026, 12, 7, 23, 50))
        val store = FakeFocusStore()
        val first = FocusService(clock, store, timer)

        first.start(30 * 60)
        timer.advanceSeconds(1800)
        clock.advanceSeconds(1800)
        first.finish()

        val nextDay = clock(clock.now())
        val service = FocusService(nextDay, store, FakeMonotonicTimer())
        service.awaitLoaded()

        val summary = service.todaySummary()
        assertEquals(0, summary.totalSeconds)
        assertEquals(0, summary.sessionCount)
        assertNull(summary.running)
        assertEquals(baseDate, summary.carryOver?.date)
        assertTrue(service.sessionsOn(baseDate.plusDays(1)).isEmpty())
    }

    @Test
    fun `系统时间回拨时按活跃秒数结算并用开始点兜底展示`() {
        val timer = FakeMonotonicTimer()
        val clock = clock(at(2026, 12, 7, 16, 0))
        val service = FocusService(clock, FakeFocusStore(), timer)

        service.start(40 * 60)
        timer.advanceSeconds(2400)
        clock.advanceSeconds(-1800)
        val finished = (service.finish() as WriteResult.Ok).value

        assertEquals(2400, finished.activeSeconds)
        assertEquals(finished.startedAt.plusSeconds(2400), finished.displayEndedAt)
    }

    @Test
    fun `进程重启后恢复暂停态并从落盘秒数继续`() = runBlocking {
        val timer = FakeMonotonicTimer()
        val clock = clock()
        val store = FakeFocusStore()
        val first = FocusService(clock, store, timer)

        first.start(25 * 60)
        timer.advanceSeconds(300)
        first.pause()

        // 新实例等价于进程重开：单调计时归零，只能依赖落盘状态。
        val second = FocusService(clock, store, FakeMonotonicTimer())
        second.awaitLoaded()

        val restored = second.todaySummary().running
        assertEquals(RunningState.PAUSED, restored?.state)
        assertEquals(300, restored?.elapsedSeconds)
        assertEquals(25 * 60, restored?.targetSeconds)

        second.resume()
        second.finish()
        assertEquals(300, second.todaySummary().totalSeconds)
    }

    @Test
    fun `自定义时长接受任意正数并拒绝非正数`() {
        val store = FakeFocusStore()
        val service = FocusService(clock(), store, FakeMonotonicTimer())

        val invalid = service.start(0)
        assertTrue(invalid is WriteResult.Error)
        assertEquals(Reason.INVALID_DURATION, (invalid as WriteResult.Error).reason)

        val started = (service.start(90 * 60) as WriteResult.Ok).value
        assertEquals(90 * 60, started.targetSeconds)
    }

    @Test
    fun `清除数据后回到无会话状态`() {
        val timer = FakeMonotonicTimer()
        val store = FakeFocusStore()
        val service = FocusService(clock(), store, timer)

        service.start(25 * 60)
        timer.advanceSeconds(120)
        service.onDataCleared()

        assertTrue(store.sessions.value.isEmpty())
        assertNull(service.todaySummary().running)
        assertEquals(0, service.todaySummary().totalSeconds)
    }
}

/** 内存态专注存储，模拟真实实现的快照语义。 */
private class FakeFocusStore(
    initial: List<FocusSession> = emptyList(),
    override var isLoaded: Boolean = true,
) : FocusStore {

    private val state = MutableStateFlow(initial)

    override val sessions: StateFlow<List<FocusSession>> = state.asStateFlow()

    override suspend fun awaitLoaded() = Unit

    override fun save(session: FocusSession) {
        state.update { all ->
            (all.filterNot { it.id == session.id } + session).sortedBy { it.startedAt }
        }
    }

    override fun clear() {
        state.value = emptyList()
    }
}
