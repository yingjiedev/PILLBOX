package com.pillbox.app

import com.pillbox.core.data.db.FocusTagDao
import com.pillbox.core.data.db.FocusTagEntity
import com.pillbox.core.model.focus.FocusTag
import com.pillbox.core.model.focus.FocusTagStore
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 保存目录，历史记录只引用稳定 id。改名或删除无需批量重写已完成和运行中的会话。 */
internal class RoomFocusTags(private val dao: FocusTagDao) : FocusTagStore {
    private val writes = Mutex()
    private val current = MutableStateFlow<List<FocusTag>>(emptyList())
    override val tags = current.asStateFlow()
    @Volatile private var generation = 0L

    private suspend fun read() = dao.all().map { FocusTag(it.id, it.name) }

    suspend fun reload(): Boolean = writes.withLock {
        recover {
            current.value = read()
            true
        }
    }

    /** 清除、恢复期间隔离旧页面的写入。提交后重新读取目录，不复用清除前的快照。 */
    suspend fun <T> duringReplacement(change: suspend () -> T): T = writes.withLock {
        try {
            change()
        } finally {
            generation++
            withContext(NonCancellable) {
                if (!recover { current.value = read(); true }) current.value = emptyList()
            }
        }
    }

    override suspend fun create(name: String) = edit { before ->
        if (FocusTag.validationError(name, before) != null) null
        else before + FocusTag(UUID.randomUUID().toString(), name.trim())
    }

    override suspend fun rename(id: String, name: String) = edit { before ->
        if (before.none { it.id == id } || FocusTag.validationError(name, before, id) != null) null
        else before.map { if (it.id == id) it.copy(name = name.trim()) else it }
    }

    override suspend fun delete(id: String) = edit { before -> before.filterNot { it.id == id } }

    private suspend fun edit(update: (List<FocusTag>) -> List<FocusTag>?): Boolean {
        val expected = generation
        return writes.withLock {
            if (expected != generation) return@withLock false
            recover {
                val before = read()
                val next = update(before) ?: return@recover false
                withContext(NonCancellable) {
                    if (next != before) dao.replaceAll(next.map { FocusTagEntity(it.id, it.name) })
                    current.value = next
                }
                true
            }
        }
    }

    private suspend inline fun recover(block: () -> Boolean): Boolean = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }
}
