package com.pillbox.app

import com.pillbox.core.data.db.FocusTagDao
import com.pillbox.core.data.db.FocusTagEntity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomFocusTagsTest {
    private val dao = object : FocusTagDao() {
        var rows = emptyList<FocusTagEntity>()
        var unavailable = false
        override suspend fun all() = rows
        override suspend fun deleteAll() { rows = emptyList() }
        override suspend fun insertAll(tags: List<FocusTagEntity>) { rows = tags }
        override suspend fun replaceAll(tags: List<FocusTagEntity>) {
            check(!unavailable)
            super.replaceAll(tags)
        }
    }
    private val directory = RoomFocusTags(dao)

    @Test
    fun failedRenameKeepsSelectionAndRetryPreservesIdentity() = runBlocking {
        assertTrue(directory.create("  Reading  "))
        assertFalse(directory.create("reading"))
        assertFalse(directory.create("无标签"))
        assertFalse(directory.create("全部"))
        assertFalse(directory.create("a\nb"))
        val old = directory.tags.value.single()
        assertEquals("Reading", old.name)
        dao.unavailable = true
        assertFalse(directory.rename(old.id, "阅读"))
        assertEquals(old, directory.tags.value.single())
        dao.unavailable = false
        assertTrue(directory.rename(old.id, "阅读"))
        assertEquals(old.copy(name = "阅读"), directory.tags.value.single())
        assertTrue(directory.delete(old.id))
        assertTrue(directory.delete(old.id))
        assertTrue(directory.create("阅读"))
        assertFalse(directory.tags.value.single().id == old.id)
    }

    @Test
    fun restoreRefreshesOpenDirectoryAndRejectsOldQueuedActions() = runBlocking {
        assertTrue(directory.create("写作"))
        val ready = CompletableDeferred<Unit>()
        val restore = async(start = CoroutineStart.UNDISPATCHED) {
            directory.duringReplacement {
                ready.await()
                dao.rows = listOf(FocusTagEntity("reading", "阅读"))
            }
        }
        val stale = async(start = CoroutineStart.UNDISPATCHED) { directory.create("过期操作") }
        ready.complete(Unit)
        restore.await()
        assertFalse(stale.await())
        assertEquals("阅读", directory.tags.value.single().name)
        assertTrue(directory.create("工作"))
        assertTrue(directory.reload())
        assertEquals(listOf("阅读", "工作"), directory.tags.value.map { it.name })
    }
}
