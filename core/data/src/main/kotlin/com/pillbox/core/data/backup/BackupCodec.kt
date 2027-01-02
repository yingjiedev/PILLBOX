package com.pillbox.core.data.backup

import com.pillbox.core.data.db.AppSettingsEntity
import com.pillbox.core.data.db.BleedingAmountEntity
import com.pillbox.core.data.db.BleedingPeriodEntity
import com.pillbox.core.data.db.BoardEntity
import com.pillbox.core.data.db.CommonSymptomEntity
import com.pillbox.core.data.db.CommonSymptomPreferenceEntity
import com.pillbox.core.data.db.EndCheckDeferralEntity
import com.pillbox.core.data.db.FocusSessionEntity
import com.pillbox.core.data.db.FocusTagEntity
import com.pillbox.core.data.db.MedicationLogEntity
import com.pillbox.core.data.db.NotTakenMarkEntity
import com.pillbox.core.data.db.PrivateNoteEntity
import com.pillbox.core.data.db.SymptomDayEntity
import com.pillbox.core.model.focus.FocusStatus
import com.pillbox.core.model.period.BleedingAmount
import com.pillbox.core.model.period.EnergyLevel
import com.pillbox.core.model.period.MoodLevel
import com.pillbox.core.model.period.PainLevel
import com.pillbox.core.model.period.SleepLevel
import java.nio.ByteBuffer
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/**
 * 只处理内存明文。调用方负责加密和完整性验证，验证通过后才能解码。
 *
 * PBXC 内容版本独立于 Room 与外层文件版本。字段按 writeSnapshot 固定顺序写入，大端整数。
 * 数组及 UTF-8 文本以有符号 int 标注元素数及字节数，枚举按名称保存。布尔和可空标志
 * 仅接受单字节 0/1。日期用 epoch day，时点用 UTC 秒与纳秒，提醒时间用日内纳秒。
 * 第 3 版在每条专注记录末追加可空标签标识，随后是标签目录，再写设置。
 * 第 2 版在每条专注记录前增加 manual 标志。手动补记存提交时点，不写结束时点。
 * 第 1 版全为计时会话，没有标志字节，起止时点均必填。
 */
object BackupCodec {
    const val MAX_PLAINTEXT_BYTES = 16 * 1024 * 1024

    fun encode(snapshot: BackupSnapshot): ByteArray = checked {
        require(snapshot.sessions.size <= MAX_ROWS && snapshot.focusTags.size <= MAX_ROWS)
        val portable = snapshot.copy(sessions = snapshot.sessions.filterNot {
            it.status == FocusStatus.RUNNING && !it.manual
        }).withoutMissingTags()
        val size = checkedSize(portable)
        val output = ByteBuffer.allocate(size)
        Writer(output).writeSnapshot(portable)
        require(!output.hasRemaining())
        output.array()
    }

    fun decode(bytes: ByteArray): BackupSnapshot = checked {
        require(bytes.size <= MAX_PLAINTEXT_BYTES)
        val input = ByteBuffer.wrap(bytes)
        val snapshot = Reader(input).readSnapshot()
        require(!input.hasRemaining())
        snapshot.validateRelations()
        snapshot.withoutMissingTags()
    }

    /** 合并前后均可调用。运行中的本机会话须由调用方留在当前设备，不参与合并。 */
    fun validate(snapshot: BackupSnapshot) {
        checked { checkedSize(snapshot) }
    }

    private fun checkedSize(snapshot: BackupSnapshot): Int {
        val measure = Writer(null)
        measure.writeSnapshot(snapshot)
        snapshot.validateRelations()
        return measure.size
    }

    // 枚举、日期等底层异常可能携带原始输入，不能把异常链带入诊断或提示。
    private inline fun <T> checked(block: () -> T): T = try {
        block()
    } catch (_: Exception) {
        throw IllegalArgumentException("备份内容无效或版本不受支持")
    }
}

private const val MAGIC = 0x50425843 // PBXC
private const val VERSION = 3
private const val MAX_ROWS = 150_000
private const val MAX_ID_BYTES = 256
private const val MAX_NAME_BYTES = 32
private const val MAX_TAG_BYTES = 16 * 4 // 16 个 Unicode 码点的 UTF-8 上限
private const val MAX_NOTE_BYTES = 1024 * 1024

/** 第一遍只计数，检查上限后一次分配准确大小，避免扩容及额外的整份明文拷贝。 */
private class Writer(private val output: ByteBuffer?) {
    var size = 0
        private set
    private var remainingRows = MAX_ROWS

    fun writeSnapshot(s: BackupSnapshot) {
        int(MAGIC)
        int(VERSION)
        rows(s.boards) {
            id(it.id)
            date(it.startDate)
            int(it.pillCount)
            int(it.activeCount)
            instant(it.createdAt)
            optional(it.lastPlannedDate, ::date)
        }
        rows(s.logs) {
            id(it.id)
            id(it.boardId)
            date(it.date)
            instant(it.takenAt)
            int(it.offsetMinutes)
        }
        rows(s.notTaken) {
            id(it.boardId)
            date(it.date)
        }
        rows(s.periods) {
            id(it.id)
            date(it.startDate)
            optional(it.endDate, ::date)
        }
        rows(s.amounts) {
            date(it.date)
            name(it.amount.name)
        }
        rows(s.notes) {
            date(it.date)
            text(it.body, MAX_NOTE_BYTES)
        }
        rows(s.symptoms) {
            date(it.date)
            optional(it.pain?.name, ::name)
            optional(it.mood?.name, ::name)
            optional(it.energy?.name, ::name)
            optional(it.sleep?.name, ::name)
        }
        rows(s.common) {
            date(it.date)
            name(it.symptom)
        }
        rows(s.preferences) {
            name(it.symptom)
            int(it.position)
            flag(it.visible)
        }
        int(s.threshold)
        rows(s.deferrals) {
            id(it.periodId)
            date(it.nextDate)
        }
        rows(s.sessions) {
            flag(it.manual)
            id(it.id)
            date(it.date)
            instant(it.startedAt)
            int(it.offsetMinutes)
            if (!it.manual) instant(requireNotNull(it.endedAt))
            int(it.activeSeconds)
            name(it.status.name)
            optional(it.targetSeconds, ::int)
            optional(it.tagId, ::id)
        }
        rows(s.focusTags) {
            id(it.id)
            text(it.name, MAX_TAG_BYTES)
        }
        // 单例主键、设备计时字段和通知详情开关不属于可跨设备迁移的内容。
        optional(s.settings.currentBoardId, ::id)
        flag(s.settings.reminderEnabled)
        optional(s.settings.reminderTime) { long(it.toNanoOfDay()) }
        optional(s.cards, ::name)
    }

    private fun add(length: Int) {
        require(length in 0..(BackupCodec.MAX_PLAINTEXT_BYTES - size))
        size += length
    }

    private fun int(value: Int) {
        add(4)
        output?.putInt(value)
    }

    private fun long(value: Long) {
        add(8)
        output?.putLong(value)
    }

    private fun flag(value: Boolean) {
        add(1)
        output?.put(if (value) 1.toByte() else 0.toByte())
    }

    private fun date(value: LocalDate) {
        require(value.year in 1..9999)
        int(value.toEpochDay().toInt())
    }

    private fun instant(value: Instant) {
        value.toEpochMilli() // Room 存储必须可表示。
        long(value.epochSecond)
        int(value.nano)
    }

    private fun name(value: String) = text(value, MAX_NAME_BYTES)

    private fun id(value: String) {
        require(value.isNotBlank() && value.none { it.isISOControl() })
        text(value, MAX_ID_BYTES)
    }

    private fun text(value: String, limit: Int) {
        require(value.length <= limit)
        val bytes = value.encodeToByteArray(throwOnInvalidSequence = true)
        require(bytes.size <= limit)
        int(bytes.size)
        add(bytes.size)
        output?.put(bytes)
    }

    private inline fun <T : Any> optional(value: T?, write: (T) -> Unit) {
        flag(value != null)
        if (value != null) write(value)
    }

    private inline fun <T> rows(values: List<T>, write: (T) -> Unit) {
        require(values.size in 0..remainingRows)
        remainingRows -= values.size
        int(values.size)
        values.forEach(write)
    }
}

private class Reader(private val input: ByteBuffer) {
    private var remainingRows = MAX_ROWS

    fun readSnapshot(): BackupSnapshot {
        require(int() == MAGIC)
        val version = int()
        require(version in 1..VERSION)
        return BackupSnapshot(
            boards = rows { BoardEntity(id(), date(), int(), int(), instant(), optional(::date)) },
            logs = rows { MedicationLogEntity(id(), id(), date(), instant(), int()) },
            notTaken = rows { NotTakenMarkEntity(id(), date()) },
            periods = rows { BleedingPeriodEntity(id(), date(), optional(::date)) },
            amounts = rows { BleedingAmountEntity(date(), BleedingAmount.valueOf(name())) },
            notes = rows { PrivateNoteEntity(date(), text(MAX_NOTE_BYTES)) },
            symptoms = rows {
                SymptomDayEntity(
                    date(), optional { PainLevel.valueOf(name()) }, optional { MoodLevel.valueOf(name()) },
                    optional { EnergyLevel.valueOf(name()) }, optional { SleepLevel.valueOf(name()) },
                )
            },
            common = rows { CommonSymptomEntity(date(), name()) },
            preferences = rows { CommonSymptomPreferenceEntity(name(), int(), flag()) },
            threshold = int(),
            deferrals = rows { EndCheckDeferralEntity(id(), date()) },
            sessions = rows {
                val manual = version >= 2 && flag()
                FocusSessionEntity(
                    id = id(), date = date(), startedAt = instant(), offsetMinutes = int(),
                    endedAt = if (manual) null else instant(), activeSeconds = int(),
                    status = FocusStatus.valueOf(name()), targetSeconds = optional(::int), manual = manual,
                    tagId = if (version >= 3) optional(::id) else null,
                )
            },
            focusTags = if (version >= 3) rows { FocusTagEntity(id(), text(MAX_TAG_BYTES)) } else emptyList(),
            settings = AppSettingsEntity(
                currentBoardId = optional(::id),
                reminderEnabled = flag(),
                reminderTime = optional { LocalTime.ofNanoOfDay(input.long) },
                showReminderDetails = false,
            ),
            cards = optional(::name),
        )
    }

    private fun int(): Int = input.int

    private fun flag(): Boolean = when (input.get().toInt()) {
        0 -> false
        1 -> true
        else -> throw IllegalArgumentException()
    }

    private fun date(): LocalDate = LocalDate.ofEpochDay(int().toLong()).also { require(it.year in 1..9999) }

    private fun instant(): Instant {
        val seconds = input.long
        val nanos = int()
        require(nanos in 0..999_999_999)
        return Instant.ofEpochSecond(seconds, nanos.toLong()).also { it.toEpochMilli() }
    }

    private fun name(): String = text(MAX_NAME_BYTES)

    private fun id(): String = text(MAX_ID_BYTES).also { value ->
        require(value.isNotBlank() && value.none { it.isISOControl() })
    }

    private fun text(limit: Int): String {
        val count = int()
        require(count in 0..limit && count <= input.remaining())
        val start = input.position()
        input.position(start + count)
        return input.array().decodeToString(start, start + count, throwOnInvalidSequence = true)
    }

    private inline fun <T> optional(read: () -> T): T? = if (flag()) read() else null

    private inline fun <T> rows(read: () -> T): List<T> {
        val count = int()
        require(count in 0..remainingRows && count <= input.remaining())
        remainingRows -= count
        return buildList {
            repeat(count) { add(read()) }
        }
    }
}
