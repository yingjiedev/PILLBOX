package com.pillbox.app.reminder

import android.content.Context
import com.pillbox.core.model.reminder.ReminderNotification
import com.pillbox.core.model.reminder.SnoozeRules
import com.pillbox.core.model.reminder.SnoozeState
import com.pillbox.core.model.reminder.SnoozeStatus
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.UTFDataFormatException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/**
 * 与每日闹钟分开存储。一个计划日一份状态，按原日期寻址，不按延后后的日期寻址。
 * 仅在后台线程调用。应用内的接收器和重排任务共用进程锁，写盘失败交给调用方重试。
 */
internal class SnoozeStore(noBackupDir: File, private val rules: SnoozeRules) {
    constructor(context: Context, rules: SnoozeRules) : this(context.noBackupFilesDir, rules)

    private val directory = File(noBackupDir, "pillbox_snoozes")

    /** 仅为正式通知登记按钮。重复登记不能把已经受理的闹钟退回到可点击状态。 */
    fun offer(state: SnoozeState, canNotify: Boolean): Boolean = synchronized(lock) {
        if (state.notification.boardId.isBlank() || rules.status(state, canNotify) != SnoozeStatus.AVAILABLE) {
            return false
        }
        val existing = read(state.notification.localDate)
        if (existing?.token == state.token) return existing == state
        if (existing?.triggerAt != null && rules.status(existing, canNotify) != SnoozeStatus.CANCEL) return false
        write(state)
        true
    }

    fun available(date: LocalDate, token: String, canNotify: Boolean): Boolean = synchronized(lock) {
        val state = read(date) ?: return false
        state.token == token && rules.status(state, canNotify) == SnoozeStatus.AVAILABLE
    }

    /** 先持久化再排期。进程中断时可恢复；系统明确拒绝排期时恢复原按钮供重试。 */
    fun request(
        date: LocalDate,
        token: String,
        minutes: Int,
        canNotify: Boolean,
        schedule: (SnoozeState) -> Unit = {},
    ): SnoozeState? = synchronized(lock) {
        val original = read(date) ?: return null
        val pending = rules.request(original, token, minutes, canNotify) ?: return null
        write(pending)
        try {
            schedule(pending)
        } catch (failure: Exception) {
            write(original)
            throw failure
        }
        pending
    }

    /**
     * 重启、时区、权限或药盒数据变化时重新核对。失效项先取消再删除，取消失败可重试。
     * 仅返回需要安排或立即投递的项。未加载完成的药盒保留原状态等待恢复。
     */
    fun reconcile(
        canNotify: Boolean,
        cancelAlarm: (LocalDate) -> Unit,
    ): Map<SnoozeState, SnoozeStatus> = synchronized(lock) {
        buildMap {
            for (date in dates()) {
                val state = read(date)
                val status = state?.let { rules.status(it, canNotify) }
                when (status) {
                    null, SnoozeStatus.CANCEL -> {
                        cancelAlarm(date)
                        deleteEntry(date)
                    }
                    SnoozeStatus.PENDING, SnoozeStatus.DUE -> put(checkNotNull(state), status)
                    SnoozeStatus.AVAILABLE, SnoozeStatus.RETRY -> Unit
                }
            }
        }
    }

    /** 旧广播、重复投递或提前唤醒均不消费。通知使用原计划日的稳定 ID，投递失败保留重试。 */
    fun deliver(
        date: LocalDate,
        token: String,
        canNotify: Boolean,
        nextToken: String? = null,
        post: (ReminderNotification) -> Boolean,
    ): Boolean = synchronized(lock) {
        val state = read(date) ?: return false
        if (state.token != token || rules.status(state, canNotify) != SnoozeStatus.DUE) return false
        require(nextToken == null || (nextToken.isNotBlank() && nextToken != token))
        if (!post(state.notification)) return false
        if (nextToken == null) deleteEntry(date) else write(state.copy(token = nextToken, triggerAt = null))
        true
    }

    /** 关闭全部提醒或清除数据时调用。 */
    fun clear(cancelAlarm: (LocalDate) -> Unit) = synchronized(lock) {
        for (date in dates()) {
            cancelAlarm(date)
            deleteEntry(date)
        }
        Files.deleteIfExists(temp.toPath())
        Unit
    }

    private fun file(date: LocalDate) = File(directory, date.toString())
    private val temp get() = File(directory, "pending.tmp")

    private fun dates(): List<LocalDate> {
        if (!directory.exists()) return emptyList()
        return checkNotNull(directory.list()).mapNotNull {
            try {
                LocalDate.parse(it).takeIf { date -> date.toString() == it }
            } catch (_: DateTimeException) {
                null
            }
        }
    }

    private fun deleteEntry(date: LocalDate) = Files.deleteIfExists(file(date).toPath())

    private fun write(state: SnoozeState) {
        Files.createDirectories(directory.toPath())
        val date = state.notification.localDate
        try {
            temp.outputStream().use { stream ->
                val out = DataOutputStream(stream)
                out.writeInt(VERSION)
                out.writeLong(date.toEpochDay())
                out.writeUTF(state.notification.boardId)
                out.writeUTF(state.token)
                out.writeLong(state.dailyTime.toNanoOfDay())
                out.writeUTF(state.expiresAt.toString())
                out.writeUTF(state.triggerAt?.toString().orEmpty())
                stream.fd.sync()
            }
            Files.move(temp.toPath(), file(date).toPath(), StandardCopyOption.ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(temp.toPath())
        }
    }

    /** 截断、串日、格式未知的内容不可用于发通知。普通 I/O 失败继续抛出，不能当成无数据。 */
    private fun read(date: LocalDate): SnoozeState? {
        val source = file(date)
        if (!source.exists()) return null
        return try {
            DataInputStream(source.inputStream()).use { input ->
                if (input.readInt() != VERSION || input.readLong() != date.toEpochDay()) return null
                val board = input.readUTF()
                val token = input.readUTF()
                val time = LocalTime.ofNanoOfDay(input.readLong())
                val expiresAt = Instant.parse(input.readUTF())
                val trigger = input.readUTF().takeIf { it.isNotEmpty() }?.let(Instant::parse)
                if (board.isBlank() || token.isBlank() || input.read() != -1) return null
                if (trigger != null && trigger >= expiresAt) return null
                SnoozeState(ReminderNotification(date, board), time, token, expiresAt, trigger)
            }
        } catch (_: EOFException) {
            null
        } catch (_: UTFDataFormatException) {
            null
        } catch (_: DateTimeException) {
            null
        }
    }

    private companion object {
        const val VERSION = 1
        val lock = Any()
    }
}
