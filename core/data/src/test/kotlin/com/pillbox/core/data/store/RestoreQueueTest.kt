package com.pillbox.core.data.store

import com.pillbox.core.model.store.StorageState
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class RestoreQueueTest {
    @Test
    fun reloadsAfterCommitAndRetainsSnapshotAfterRollback() = runTest {
        var disk = "old"
        val queue = SnapshotQueue("", this, { disk }, { disk = it }, { disk = "" }, {})
        queue.awaitLoaded()
        assertEquals("old", queue.records.value)
        val failed = runCatching {
            queue.duringRestore {
                assertFalse(queue.save("stale"))
                assertEquals(StorageState.LOADING, queue.storageState.value)
                error("rollback")
            }
        }
        assertTrue(failed.isFailure)
        assertEquals(StorageState.SAVED, queue.storageState.value)
        assertEquals("old", queue.records.value)
        queue.duringRestore { disk = "new" }
        assertEquals("new", queue.records.value)
        assertEquals(StorageState.SAVED, queue.storageState.value)
        assertTrue(queue.save("updated"))
        assertTrue(runCatching { queue.duringRestore { disk = "lost" } }.isFailure)
        queue.awaitPendingWrites()
        assertEquals("updated", disk)
    }
}
