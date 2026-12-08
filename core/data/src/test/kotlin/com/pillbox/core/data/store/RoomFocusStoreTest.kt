package com.pillbox.core.data.store

import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.focus.FocusStatus
import com.pillbox.core.model.store.FocusSessionStore
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 快照合并与清除队列的行为。
 *
 * 不依赖 Room：用内存 [FocusSessionStore] 验证加载期写入、清除与在途写入的先后关系。
 */
class RoomFocusStoreTest {

    private val date: LocalDate = LocalDate.of(2026, 12, 7)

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
}

/** 只记录内存行的存储替身。 */
private class FakeFocusSessionStore(
    initial: List<FocusSession> = emptyList(),
    private val loadGate: CompletableDeferred<Unit>? = null,
    private val onLoadStarted: CompletableDeferred<Unit>? = null,
) : FocusSessionStore {

    val rows: MutableList<FocusSession> = initial.toMutableList()

    override suspend fun sessionsOn(date: LocalDate): List<FocusSession> =
        rows.filter { it.date == date }.sortedBy { it.startedAt }

    override suspend fun allSessions(): List<FocusSession> {
        onLoadStarted?.complete(Unit)
        loadGate?.await()
        return rows.sortedBy { it.startedAt }
    }

    override suspend fun runningSession(): FocusSession? =
        rows.filter { it.status == FocusStatus.RUNNING }.maxByOrNull { it.startedAt }

    override suspend fun upsertSession(session: FocusSession) {
        rows.removeAll { it.id == session.id }
        rows += session
    }

    override suspend fun deleteSession(id: String) {
        rows.removeAll { it.id == id }
    }
}
