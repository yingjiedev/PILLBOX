package com.pillbox.core.data.store

import com.pillbox.core.model.clock.FakeMonotonicTimer
import com.pillbox.core.model.clock.MutableClock
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.focus.FocusDeadline
import com.pillbox.core.model.focus.FocusReminder
import com.pillbox.core.model.focus.FocusService
import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.focus.FocusSessionEdit
import com.pillbox.core.model.focus.FocusStatus
import com.pillbox.core.model.focus.FocusStorageState
import com.pillbox.core.model.store.FocusSessionStore
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 快照合并与清除队列的行为。
 *
 * 不依赖 Room：用内存 [FocusSessionStore] 验证加载期写入、清除与在途写入的先后关系。
 */
class RoomFocusStoreTest {

    private val date: LocalDate = LocalDate.of(2026, 12, 7)
    private val original = session("f_old", Instant.parse("2026-12-07T01:00:00Z"))
    private var uncaught = 0
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Unconfined + CoroutineExceptionHandler { _, _ -> uncaught++ },
    )

    @After
    fun checkWorker() {
        scope.cancel()
        assertEquals(0, uncaught)
    }

    @Test
    fun `读取失败不能标为已加载或覆盖历史`() = runBlocking {
        val db = FakeFocusSessionStore(listOf(original), failOnce = Failure.READ)
        val store = RoomFocusStore(db, scope)
        val service = FocusService(MutableClock(original.startedAt, ZoneOffset.UTC), store)
        service.awaitLoaded()
        assertFalse(store.isLoaded)
        assertEquals(FocusStorageState.LOAD_FAILED, store.storageState.value)
        assertEquals(WriteResult.Error(WriteResult.Reason.WRITE_FAILED), service.start(300))
        store.save(original.copy(activeSeconds = 20))
        store.delete(original.id)
        store.awaitPendingWrites()
        assertTrue(db.rows.single() == original)

        store.retry()
        service.awaitLoaded()
        assertTrue(store.isLoaded)
        assertEquals(FocusStorageState.SAVED, store.storageState.value)
        assertTrue(service.sessionsOn(date).single() == original)
    }

    @Test
    fun `保存失败不会抛出未捕获异常`() = runBlocking {
        val db = FakeFocusSessionStore(failOnce = Failure.SAVE)
        val store = RoomFocusStore(db, scope)
        store.awaitLoaded()
        store.save(original)
        store.awaitPendingWrites()
        assertTrue(db.rows.isEmpty())
        assertEquals(1, store.sessions.value.size)
        assertEquals(FocusStorageState.SAVE_FAILED, store.storageState.value)
        // 另一条写入成功不能冲掉失败提示。
        store.save(original.copy(id = "f_other"))
        store.awaitPendingWrites()
        assertEquals(FocusStorageState.SAVE_FAILED, store.storageState.value)
        assertEquals(1, db.rows.size)

        store.retry()
        store.retry()
        store.awaitPendingWrites()
        assertEquals(FocusStorageState.SAVED, store.storageState.value)
        assertEquals(1, db.rows.count { it == original })
        assertEquals(2, db.rows.size)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `自动结算写入失败后重试保存同一会话`() = runTest {
        val db = FakeFocusSessionStore()
        val store = RoomFocusStore(db, scope)
        val clock = MutableClock(original.startedAt, ZoneOffset.UTC)
        val timer = FakeMonotonicTimer()
        val reminder = RecordingReminder()
        val service = FocusService(clock, store, timer, reminder)
        val started = (service.start(60) as WriteResult.Ok).value
        store.awaitPendingWrites()
        backgroundScope.launch { service.runForegroundTimer() }
        runCurrent()

        db.failOnce = Failure.SAVE
        timer.advanceSeconds(75)
        clock.advanceSeconds(75)
        advanceTimeBy(1_000)
        runCurrent()
        store.awaitPendingWrites()
        assertEquals(FocusStorageState.SAVE_FAILED, service.storageState.value)
        assertEquals(started, db.rows.single())
        assertEquals(0, reminder.posts)
        val completed = service.sessionsOn(started.date).single()
        assertEquals(60, completed.activeSeconds)
        assertEquals(WriteResult.Ok(completed), service.finish(started.id))
        assertEquals(1, service.todaySummary().sessionCount)

        service.retryStorage()
        service.retryStorage()
        store.awaitPendingWrites()
        assertEquals(FocusStorageState.SAVED, service.storageState.value)
        assertEquals(completed, db.rows.single())

        assertEquals(1, reminder.posts)
        val reopened = FocusService(clock, RoomFocusStore(db, scope), FakeMonotonicTimer(), reminder)
        reopened.awaitLoaded()
        reopened.reconcile(FocusDeadline(started.id, 60_000_000_000L))
        assertEquals(1, reminder.posts)
        assertEquals(60, reopened.todaySummary().totalSeconds)
        assertEquals(1, reopened.todaySummary().sessionCount)
    }

    @Test
    fun `新计时开始后补存旧结算不再通知也不撤销新闹钟`() = runBlocking {
        val db = FakeFocusSessionStore()
        val store = RoomFocusStore(db, scope)
        val timer = FakeMonotonicTimer()
        val reminder = RecordingReminder()
        val service = FocusService(MutableClock(original.startedAt, ZoneOffset.UTC), store, timer, reminder)
        service.start(30)
        val first = requireNotNull(reminder.deadline)
        timer.advanceSeconds(30)
        db.failOnce = Failure.SAVE
        service.flush()
        assertEquals(FocusStorageState.SAVE_FAILED, service.storageState.value)

        service.start(60)
        val second = requireNotNull(reminder.deadline)
        assertTrue(service.reconcile(first))
        assertEquals(FocusStatus.COMPLETED, db.rows.single { it.id == first.sessionId }.status)
        assertEquals(0, reminder.posts)
        assertEquals(second, reminder.deadline)
        assertEquals(second.sessionId, service.todaySummary().running?.id)

        timer.advanceSeconds(60)
        repeat(2) { assertTrue(service.reconcile(second)) }
        assertEquals(1, reminder.posts)
        assertEquals(90, service.todaySummary().totalSeconds)
    }

    @Test
    fun `更早的删除失败不阻断到点保存重试且保留删除提示`() = runBlocking {
        val db = FakeFocusSessionStore(listOf(original), failOnce = Failure.DELETE)
        val store = RoomFocusStore(db, scope)
        val timer = FakeMonotonicTimer()
        val reminder = RecordingReminder()
        val service = FocusService(MutableClock(original.startedAt, ZoneOffset.UTC), store, timer, reminder)
        service.deleteSession(original.id)
        service.start(60)
        val deadline = requireNotNull(reminder.deadline)
        timer.advanceSeconds(60)
        db.failOnce = Failure.SAVE
        service.flush()
        assertEquals(FocusStorageState.DELETE_FAILED, service.storageState.value)
        assertEquals(0, reminder.posts)

        db.failOnce = Failure.SAVE
        assertFalse(service.reconcile(deadline))
        assertEquals(0, reminder.posts)
        repeat(2) { assertTrue(service.reconcile(deadline)) }
        assertEquals(1, reminder.posts)
        assertEquals(FocusStatus.COMPLETED, db.rows.single { it.id == deadline.sessionId }.status)
        assertEquals(FocusStorageState.DELETE_FAILED, service.storageState.value)
        assertTrue(original in db.rows)

        service.retryStorage()
        store.awaitPendingWrites()
        assertEquals(deadline.sessionId, db.rows.single().id)
        assertEquals(FocusStorageState.SAVED, service.storageState.value)
        assertEquals(1, reminder.posts)
    }

    @Test
    fun `旧闹钟不会重试另一会话的结算而系统重排可以补存`() = runBlocking {
        val db = FakeFocusSessionStore()
        val store = RoomFocusStore(db, scope)
        val timer = FakeMonotonicTimer()
        val reminder = RecordingReminder()
        val service = FocusService(MutableClock(original.startedAt, ZoneOffset.UTC), store, timer, reminder)
        service.start(30)
        val first = requireNotNull(reminder.deadline)
        timer.advanceSeconds(30)
        db.failOnce = Failure.SAVE
        service.flush()
        service.start(60)
        val second = requireNotNull(reminder.deadline)
        timer.advanceSeconds(60)
        db.failOnce = Failure.SAVE
        service.flush()

        assertTrue(service.reconcile(first))
        assertEquals(FocusStatus.RUNNING, db.rows.single { it.id == second.sessionId }.status)
        assertEquals(FocusStorageState.SAVE_FAILED, service.storageState.value)
        assertEquals(0, reminder.posts)
        assertTrue(service.reconcile())
        assertEquals(2, db.rows.count { it.status == FocusStatus.COMPLETED })
        assertEquals(1, reminder.posts)
    }

    private class RecordingReminder : FocusReminder {
        var deadline: FocusDeadline? = null
        var posts = 0
        override fun replace(deadline: FocusDeadline?) { this.deadline = deadline }
        override fun post() { posts++ }
        override fun clear() { deadline = null }
    }

    @Test
    fun `清除使在途结算回调失效`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val db = FakeFocusSessionStore().apply { saveGate = gate }
        val store = RoomFocusStore(db, scope)
        var posts = 0
        store.saveCompletion(original) { posts++ }
        store.clear()
        gate.complete(Unit)
        store.awaitPendingWrites()
        assertEquals(0, posts)
        assertTrue(db.rows.isEmpty())
    }

    @Test
    fun `删除失败不会抛出未捕获异常`() = runBlocking {
        val db = FakeFocusSessionStore(listOf(original), failOnce = Failure.DELETE)
        val store = RoomFocusStore(db, scope)
        store.awaitLoaded()
        store.delete(original.id)
        store.awaitPendingWrites()
        assertEquals(1, db.rows.size)
        assertTrue(store.sessions.value.isEmpty())
        assertEquals(FocusStorageState.DELETE_FAILED, store.storageState.value)
        store.retry()
        store.awaitPendingWrites()
        assertTrue(db.rows.isEmpty())
        assertEquals(FocusStorageState.SAVED, store.storageState.value)
    }

    @Test
    fun `暂停重试在途时跨日结束与更正只保留最新结算`() = runBlocking {
        val clock = MutableClock(Instant.parse("2026-12-07T23:59:00Z"), ZoneOffset.UTC)
        val timer = FakeMonotonicTimer()
        val db = FakeFocusSessionStore()
        val store = RoomFocusStore(db, scope)
        val service = FocusService(clock, store, timer)
        service.awaitLoaded()
        val started = (service.start(300) as WriteResult.Ok).value
        timer.advanceSeconds(40)
        clock.advanceSeconds(40)
        db.failOnce = Failure.SAVE
        service.pause()
        store.awaitPendingWrites()
        assertEquals(FocusStorageState.SAVE_FAILED, store.storageState.value)
        assertTrue(store.sessions.value.single().paused)

        val gate = CompletableDeferred<Unit>()
        db.saveGate = gate
        store.retry()
        assertEquals(FocusStorageState.PENDING, store.storageState.value)
        clock.advanceSeconds(30)
        timer.advanceSeconds(30)
        val ended = (service.finish() as WriteResult.Ok).value
        assertEquals(40, ended.activeSeconds)
        assertTrue(ended == (service.finish() as WriteResult.Ok).value)
        val edited = (service.updateSession(FocusSessionEdit(started.id, date, 35)) as WriteResult.Ok).value
        gate.complete(Unit)
        store.awaitPendingWrites()
        store.retry()
        store.awaitPendingWrites()
        assertTrue(db.rows.single() == edited)
        assertEquals(35, db.rows.single().activeSeconds)
        assertEquals(date, db.rows.single().date)
        assertEquals(FocusStorageState.SAVED, store.storageState.value)
    }

    @Test
    fun `在途保存晚到的失败不会覆盖删除结果`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val db = FakeFocusSessionStore(listOf(original), failOnce = Failure.SAVE)
        db.saveGate = gate
        val store = RoomFocusStore(db, scope)
        store.save(original.copy(activeSeconds = 30))
        store.delete(original.id)
        gate.complete(Unit)
        store.awaitPendingWrites()
        assertEquals(FocusStorageState.SAVED, store.storageState.value)
        store.retry()
        store.awaitPendingWrites()
        assertTrue(db.rows.isEmpty())
    }

    @Test
    fun `删除替换失败写入而后续保存替换失败删除`() = runBlocking {
        val db = FakeFocusSessionStore(listOf(original), failOnce = Failure.SAVE)
        val store = RoomFocusStore(db, scope)
        store.save(original.copy(activeSeconds = 20))
        store.delete(original.id)
        store.retry()
        store.awaitPendingWrites()
        assertTrue(db.rows.isEmpty())

        store.save(original)
        db.failOnce = Failure.DELETE
        store.delete(original.id)
        assertEquals(FocusStorageState.DELETE_FAILED, store.storageState.value)
        store.save(original.copy(activeSeconds = 30))
        store.retry()
        store.awaitPendingWrites()
        assertEquals(30, db.rows.single().activeSeconds)
    }

    @Test
    fun `清除中断旧重试与排队操作且清除重试保留同标识新记录`() = runBlocking {
        val db = FakeFocusSessionStore(listOf(original), failOnce = Failure.SAVE)
        val store = RoomFocusStore(db, scope)
        store.save(original.copy(id = "f_retry"))
        val gate = CompletableDeferred<Unit>()
        db.saveGate = gate
        store.retry()
        store.save(original.copy(id = "f_queued"))
        store.delete(original.id)
        store.clear()
        val after = original.copy(activeSeconds = 45)
        store.save(after)
        db.failOnce = Failure.DELETE
        gate.complete(Unit)
        store.awaitPendingWrites()
        assertEquals(FocusStorageState.CLEAR_FAILED, store.storageState.value)
        assertTrue(store.sessions.value.single() == after)
        assertFalse(db.rows.contains(after))
        store.retry()
        store.awaitPendingWrites()
        assertTrue(db.rows.single() == after)
        assertEquals(FocusStorageState.SAVED, store.storageState.value)
    }

    @Test
    fun `加载失败后重读保留加载期的删除与新建`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val db = FakeFocusSessionStore(listOf(original), loadGate = gate, failOnce = Failure.READ)
        val store = RoomFocusStore(db, scope)
        val new = original.copy(id = "f_new")
        store.delete(original.id)
        store.save(new)
        gate.complete(Unit)
        store.awaitLoaded()
        assertFalse(store.isLoaded)
        assertTrue(db.rows.single() == original)
        store.retry()
        store.awaitPendingWrites()
        assertTrue(store.sessions.value.single() == new)
        assertTrue(db.rows.single() == new)
    }

    private fun session(
        id: String,
        startedAt: Instant,
        status: FocusStatus = FocusStatus.COMPLETED,
    ) = FocusSession(
        id = id,
        date = date,
        startedAt = startedAt,
        offsetMinutes = 480,
        endedAt = if (status == FocusStatus.COMPLETED) startedAt.plusSeconds(600) else null,
        activeSeconds = if (status == FocusStatus.COMPLETED) 600 else 0,
        status = status,
    )

    @Test
    fun `加载完成前的写入不会丢掉历史会话`() = runBlocking {
        // 卡住首次加载，模拟冷启动时数据库尚未读完就发生写入。
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val store = FakeFocusSessionStore(
            initial = listOf(session("f_old", Instant.parse("2026-12-07T01:00:00Z"))),
            loadGate = gate,
            onLoadStarted = started,
        )
        val focusStore = RoomFocusStore(store)

        started.await()
        focusStore.save(
            session("f_new", Instant.parse("2026-12-07T02:00:00Z"), FocusStatus.RUNNING),
        )
        gate.complete(Unit)
        focusStore.awaitLoaded()
        focusStore.awaitPendingWrites()

        assertEquals(
            setOf("f_old", "f_new"),
            focusStore.sessions.value.map { it.id }.toSet(),
        )
        assertEquals(2, store.rows.size)
    }

    @Test
    fun `清除会删除已存在的会话并丢弃排队中的旧写入`() = runBlocking {
        val store = FakeFocusSessionStore(
            initial = listOf(session("f_old", Instant.parse("2026-12-07T01:00:00Z"))),
        )
        val focusStore = RoomFocusStore(store)
        focusStore.awaitLoaded()

        focusStore.save(
            session("f_new", Instant.parse("2026-12-07T02:00:00Z"), FocusStatus.RUNNING),
        )
        focusStore.clear()
        focusStore.awaitPendingWrites()

        assertTrue(focusStore.sessions.value.isEmpty())
        assertTrue(store.rows.isEmpty())
    }

    @Test
    fun `加载完成前清除不会把已删会话带回内存`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val store = FakeFocusSessionStore(
            initial = listOf(session("f_old", Instant.parse("2026-12-07T01:00:00Z"))),
            loadGate = gate,
            onLoadStarted = started,
        )
        val focusStore = RoomFocusStore(store)

        // 加载已读到数据但还没发布时发生清除：旧代次结果不能覆盖空快照。
        started.await()
        focusStore.clear()
        gate.complete(Unit)
        focusStore.awaitLoaded()
        focusStore.awaitPendingWrites()

        assertTrue(focusStore.sessions.value.isEmpty())
        assertTrue(store.rows.isEmpty())
    }

    @Test
    fun `清除后新建的会话仍会落库`() = runBlocking {
        val store = FakeFocusSessionStore(
            initial = listOf(session("f_old", Instant.parse("2026-12-07T01:00:00Z"))),
        )
        val focusStore = RoomFocusStore(store)
        focusStore.awaitLoaded()

        focusStore.clear()
        focusStore.save(
            session("f_after", Instant.parse("2026-12-07T03:00:00Z"), FocusStatus.RUNNING),
        )
        focusStore.awaitPendingWrites()

        assertEquals(listOf("f_after"), store.rows.map { it.id })
    }

    @Test
    fun `删除会话同时清掉内存快照与库内行`() = runBlocking {
        val store = FakeFocusSessionStore(
            initial = listOf(
                session("f_1", Instant.parse("2026-12-07T01:00:00Z")),
                session("f_2", Instant.parse("2026-12-07T02:00:00Z")),
            ),
        )
        val focusStore = RoomFocusStore(store)
        focusStore.awaitLoaded()

        focusStore.delete("f_1")
        focusStore.awaitPendingWrites()

        assertEquals(listOf("f_2"), focusStore.sessions.value.map { it.id })
        assertEquals(listOf("f_2"), store.rows.map { it.id })
    }

    @Test
    fun `删除不存在的会话不报错也不影响其他行`() = runBlocking {
        val store = FakeFocusSessionStore(
            initial = listOf(session("f_1", Instant.parse("2026-12-07T01:00:00Z"))),
        )
        val focusStore = RoomFocusStore(store)
        focusStore.awaitLoaded()

        focusStore.delete("f_none")
        focusStore.awaitPendingWrites()

        assertEquals(listOf("f_1"), focusStore.sessions.value.map { it.id })
        assertEquals(listOf("f_1"), store.rows.map { it.id })
    }

    @Test
    fun `删除排在写入之后不会删掉刚写回的行`() = runBlocking {
        val store = FakeFocusSessionStore(
            initial = listOf(session("f_1", Instant.parse("2026-12-07T01:00:00Z"))),
        )
        val focusStore = RoomFocusStore(store)
        focusStore.awaitLoaded()

        // 先删再写同一 id：写队列按提交顺序执行，最后这一行应当保留。
        focusStore.delete("f_1")
        focusStore.save(session("f_1", Instant.parse("2026-12-07T04:00:00Z")))
        focusStore.awaitPendingWrites()

        assertEquals(listOf("f_1"), store.rows.map { it.id })
        assertEquals(listOf("f_1"), focusStore.sessions.value.map { it.id })
    }

    @Test
    fun `清除后排队中的删除不会把已删会话写回`() = runBlocking {
        val store = FakeFocusSessionStore(
            initial = listOf(session("f_1", Instant.parse("2026-12-07T01:00:00Z"))),
        )
        val focusStore = RoomFocusStore(store)
        focusStore.awaitLoaded()

        focusStore.delete("f_1")
        focusStore.clear()
        focusStore.awaitPendingWrites()

        assertTrue(focusStore.sessions.value.isEmpty())
        assertTrue(store.rows.isEmpty())
    }
}

private enum class Failure { READ, SAVE, DELETE }

private class FakeFocusSessionStore(
    initial: List<FocusSession> = emptyList(),
    private val loadGate: CompletableDeferred<Unit>? = null,
    private val onLoadStarted: CompletableDeferred<Unit>? = null,
    var failOnce: Failure? = null,
) : FocusSessionStore {

    private fun failIfRequested(operation: Failure) {
        if (failOnce != operation) return
        failOnce = null
        error("模拟存储失败")
    }

    val rows: MutableList<FocusSession> = initial.toMutableList()
    var saveGate: CompletableDeferred<Unit>? = null

    override suspend fun sessionsOn(date: LocalDate): List<FocusSession> =
        rows.filter { it.date == date }.sortedBy { it.startedAt }

    override suspend fun allSessions(): List<FocusSession> {
        onLoadStarted?.complete(Unit)
        loadGate?.await()
        failIfRequested(Failure.READ)
        return rows.sortedBy { it.startedAt }
    }

    override suspend fun runningSession(): FocusSession? =
        rows.filter { it.status == FocusStatus.RUNNING }.maxByOrNull { it.startedAt }

    override suspend fun upsertSession(session: FocusSession) {
        saveGate?.await()
        failIfRequested(Failure.SAVE)
        rows.removeAll { it.id == session.id }
        rows += session
    }

    override suspend fun deleteSession(id: String) {
        failIfRequested(Failure.DELETE)
        rows.removeAll { it.id == id }
    }
}
