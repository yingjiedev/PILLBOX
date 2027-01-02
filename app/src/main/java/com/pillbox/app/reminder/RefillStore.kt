package com.pillbox.app.reminder

import com.pillbox.core.model.reminder.RefillDecision
import com.pillbox.core.model.reminder.RefillSchedule
import com.pillbox.core.model.reminder.RefillSettings
import com.pillbox.core.model.reminder.RefillState
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** null 表示从未设置，首次安装与旧版升级均不开启提醒。 */
internal data class RefillSnapshot(
    val settings: RefillSettings? = null,
    val state: RefillState = RefillState(),
    val posted: RefillSchedule? = null,
)

/** 仅保存独立开关、本板处理结果和排期。由调度器在后台串行访问，不读写每日提醒文件。 */
internal class RefillStore(noBackupDir: File) {
    private val file = File(noBackupDir, "pillbox_refill")
    private val temp = File(noBackupDir, "pillbox_refill.tmp")

    fun read(): RefillSnapshot {
        if (!file.exists()) return RefillSnapshot()
        return DataInputStream(file.inputStream().buffered()).use { input ->
            check(input.readInt() == VERSION)
            val settings = RefillSettings(input.readBoolean(), input.readInt(), LocalTime.ofNanoOfDay(input.readLong()))
            val state = RefillState(
                boardId = input.readUTF().ifEmpty { null },
                revision = input.readLong(),
                decision = input.readUTF().takeIf { it.isNotEmpty() }?.let(RefillDecision::valueOf),
                delivered = input.readBoolean(),
                scheduled = input.readSchedule(),
            )
            val posted = input.readSchedule()
            check(input.read() == -1 && state.revision >= 0)
            check(state.scheduled == null || (settings.enabled && !state.delivered && state.decision == null))
            check(posted == null || state.delivered)
            RefillSnapshot(settings, state, posted)
        }
    }

    fun write(snapshot: RefillSnapshot) {
        val settings = requireNotNull(snapshot.settings)
        val state = snapshot.state
        try {
            temp.outputStream().use { stream ->
                val out = DataOutputStream(stream.buffered())
                out.writeInt(VERSION)
                out.writeBoolean(settings.enabled)
                out.writeInt(settings.daysBefore)
                out.writeLong(settings.time.toNanoOfDay())
                out.writeUTF(state.boardId.orEmpty())
                out.writeLong(state.revision)
                out.writeUTF(state.decision?.name.orEmpty())
                out.writeBoolean(state.delivered)
                out.writeSchedule(state.scheduled)
                out.writeSchedule(snapshot.posted)
                out.flush()
                stream.fd.sync()
            }
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(temp.toPath())
        }
    }

    fun clear() {
        Files.deleteIfExists(file.toPath())
        Files.deleteIfExists(temp.toPath())
    }

    private fun DataInputStream.readSchedule(): RefillSchedule? {
        if (!readBoolean()) return null
        return RefillSchedule(
            startDate = LocalDate.ofEpochDay(readLong()),
            endDate = LocalDate.ofEpochDay(readLong()),
            date = LocalDate.ofEpochDay(readLong()),
            time = LocalTime.ofNanoOfDay(readLong()),
            triggerAt = Instant.parse(readUTF()),
        )
    }

    private fun DataOutputStream.writeSchedule(value: RefillSchedule?) {
        writeBoolean(value != null)
        if (value == null) return
        writeLong(value.startDate.toEpochDay())
        writeLong(value.endDate.toEpochDay())
        writeLong(value.date.toEpochDay())
        writeLong(value.time.toNanoOfDay())
        writeUTF(value.triggerAt.toString())
    }

    private companion object {
        const val VERSION = 1
    }
}
