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
import com.pillbox.core.model.period.CommonSymptom
import com.pillbox.core.model.period.EnergyLevel
import com.pillbox.core.model.period.MoodLevel
import com.pillbox.core.model.period.PainLevel
import com.pillbox.core.model.period.SleepLevel
import java.nio.ByteBuffer
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupCodecTest {
    private val day = LocalDate.of(2028, 2, 29)
    private val instant = Instant.parse("2028-02-28T16:30:00.123456789Z")
    private val board = BoardEntity("board", day, 28, 24, instant, day.plusDays(4))
    private val log = MedicationLogEntity("log", board.id, day, instant.plusSeconds(90_000), -480)
    private val mark = NotTakenMarkEntity(board.id, day.plusDays(4))
    private val period = BleedingPeriodEntity("open", day, null)
    private val session = FocusSessionEntity(
        "session", day, instant, 480, instant.minusSeconds(1), 1500, FocusStatus.COMPLETED, targetSeconds = 1200,
    )
    private val settings = AppSettingsEntity(
        currentBoardId = board.id, reminderEnabled = true, reminderTime = LocalTime.of(22, 5, 15, 999),
        showReminderDetails = true,
    )
    private val full = BackupSnapshot(
        boards = listOf(board), logs = listOf(log), notTaken = listOf(mark),
        periods = listOf(period, BleedingPeriodEntity("overlap", day, day.plusDays(2))),
        amounts = listOf(BleedingAmountEntity(day.minusDays(20), BleedingAmount.SPOTTING)),
        notes = listOf(PrivateNoteEntity(day, "合成样本\n换行、逗号,引号\"🌙")),
        symptoms = listOf(
            SymptomDayEntity(day, PainLevel.NONE, null, EnergyLevel.LOW, SleepLevel.NORMAL),
            SymptomDayEntity(day.plusDays(1), null, MoodLevel.CALM, null, null),
        ),
        common = listOf(CommonSymptomEntity(day, "HEADACHE"), CommonSymptomEntity(day, "NAUSEA")),
        preferences = CommonSymptom.entries.reversed().mapIndexed { i, item ->
            CommonSymptomPreferenceEntity(item.name, i, visible = false)
        },
        threshold = 5, deferrals = listOf(EndCheckDeferralEntity(period.id, day.plusDays(5))),
        sessions = listOf(session, session.copy(id = "cancel", status = FocusStatus.CANCELLED, targetSeconds = null)),
        settings = settings, cards = "FOCUS,MEDBOX",
    )

    @Test fun roundTripPreservesDatesOffsetsTimePrecisionAndIndependentRecords() {
        val bytes = BackupCodec.encode(full)
        val decoded = BackupCodec.decode(bytes)
        assertArrayEquals(bytes, BackupCodec.encode(decoded))
        assertEquals(full.boards, decoded.boards)
        assertEquals(full.logs, decoded.logs)
        assertEquals(full.notTaken, decoded.notTaken)
        assertEquals(full.periods, decoded.periods)
        assertEquals(full.amounts, decoded.amounts)
        assertEquals(full.symptoms, decoded.symptoms)
        assertEquals(full.sessions, decoded.sessions)
        assertEquals(full.cards, decoded.cards)
        assertEquals(full.notes.single().date, decoded.notes.single().date)
        assertEquals(full.notes.single().body, decoded.notes.single().body)
        assertEquals(full.common.map { it.date to it.symptom }, decoded.common.map { it.date to it.symptom })
        assertEquals(
            full.preferences.map { Triple(it.symptom, it.position, it.visible) },
            decoded.preferences.map { Triple(it.symptom, it.position, it.visible) },
        )
        assertEquals(5, decoded.threshold)
        assertEquals(period.id, decoded.deferrals.single().periodId)
        assertEquals(day.plusDays(5), decoded.deferrals.single().nextDate)
        assertEquals(settings.copy(showReminderDetails = false), decoded.settings)
        assertArrayEquals(bytes, BackupCodec.encode(full.copy(settings = decoded.settings)))
        assertEquals(BackupSnapshot().toString(), full.toString())
    }

    @Test fun v1EmptyFixtureAndExplicitHiddenCardsRemainDistinct() {
        // 独立固定样本。修改 V1 布局时即使新读写器仍能互读也会失败。
        val fixture = ByteBuffer.allocate(60).apply {
            put("PBXC".encodeToByteArray())
            putInt(1)
            repeat(9) { putInt(0) }
            putInt(8)
            putInt(0)
            putInt(0)
            putInt(0) // 四个 0 字节，分别表示无指针、提醒关闭、无时间、无卡片偏好。
        }.array()
        assertEquals(BackupSnapshot(), BackupCodec.decode(fixture))
        assertEquals(BackupSnapshot(), BackupCodec.decode(fixture.withInt(4, 2)))
        assertArrayEquals(fixture.withInt(4, 3) + ByteArray(4), BackupCodec.encode(BackupSnapshot()))
        val hidden = BackupSnapshot(cards = "", threshold = 0)
        assertEquals(hidden, BackupCodec.decode(BackupCodec.encode(hidden)))
    }

    @Test fun v1TimerReadsAsTimerWithUnchangedTimeAndTarget() {
        // 固定 V1 样本直接写出旧字段，不借用新写入器，也不插入 manual 标志。
        val fixture = ByteBuffer.allocate(121).apply {
            put("PBXC".encodeToByteArray())
            putInt(1)
            repeat(9) { putInt(0) }
            putInt(8)
            putInt(0)
            putInt(1)
            putInt(3).put("old".encodeToByteArray())
            putInt(0) // 1970-01-01
            putLong(0L).putInt(0)
            putInt(0)
            putLong(60L).putInt(0)
            putInt(60)
            putInt(9).put("COMPLETED".encodeToByteArray())
            put(1.toByte()).putInt(60)
            putInt(0)
        }.array()
        val old = FocusSessionEntity(
            "old", LocalDate.ofEpochDay(0), Instant.EPOCH, 0, Instant.ofEpochSecond(60), 60,
            FocusStatus.COMPLETED, targetSeconds = 60,
        )
        val decoded = BackupCodec.decode(fixture)
        assertEquals(listOf(old), decoded.sessions)
        assertFalse(decoded.sessions.single().manual)
        assertEquals(decoded, BackupCodec.decode(BackupCodec.encode(decoded)))
    }

    @Test fun fixedV2ManualFixtureHasNoTagOrDirectoryAndCanBeReexported() {
        val bytes = ByteBuffer.allocate(106).apply {
            put("PBXC".encodeToByteArray()).putInt(2)
            repeat(9) { putInt(0) }
            putInt(8).putInt(0).putInt(1)
            put(1.toByte())
            putInt(3).put("old".encodeToByteArray())
            putInt(0).putLong(3600).putInt(0).putInt(0)
            putInt(60).putInt(9).put("COMPLETED".encodeToByteArray())
            put(0.toByte()).putInt(0)
        }.array()
        val manual = FocusSessionEntity(
            "old", LocalDate.ofEpochDay(0), Instant.ofEpochSecond(3600), 0, null, 60,
            FocusStatus.COMPLETED, manual = true,
        )
        val restored = BackupCodec.decode(bytes)
        assertEquals(BackupSnapshot(sessions = listOf(manual)), restored)
        assertEquals(restored, BackupCodec.decode(BackupCodec.encode(restored)))
    }

    @Test fun v3RoundTripsTagsAndDropsMissingReferencesWithoutDisclosingNames() {
        val tag = FocusTagEntity("reading", "🌙".repeat(16))
        val custom = FocusTagEntity("77e79d1d-8e5a-42bd-9f88-803cf5d6b058", "合成标签")
        val timed = session.copy(tagId = tag.id)
        val manual = session.copy(id = "m", manual = true, endedAt = null, targetSeconds = null, tagId = custom.id)
        val source = BackupSnapshot(sessions = listOf(timed, manual), focusTags = listOf(tag, custom))
        val bytes = BackupCodec.encode(source)
        assertEquals(3, ByteBuffer.wrap(bytes).getInt(4))
        assertEquals(source, BackupCodec.decode(bytes))
        assertFalse(source.toString().contains(custom.name))
        assertFalse(custom.toString().contains(custom.name))
        val deleted = source.copy(focusTags = listOf(tag))
        assertEquals(listOf(timed, manual.copy(tagId = null)), BackupCodec.decode(BackupCodec.encode(deleted)).sessions)
        val invalidTags = listOf(
            listOf(tag, tag), listOf(tag, custom.copy(name = tag.name)),
            listOf(tag.copy(name = "Read"), custom.copy(name = "read")),
            listOf(tag.copy(id = "unknown")), listOf(tag.copy(name = " 无效")),
            listOf(tag.copy(name = "全部")), listOf(tag.copy(name = "无标签")),
            listOf(tag.copy(name = "换\n行")), listOf(tag.copy(name = tag.name + "a")),
        )
        for (tags in invalidTags) reject(source.copy(focusTags = tags))
        val bad = bytes.clone()
        // 标签目录最后一个名称之后仅有 4 个设置标志。控制符即使是合法 UTF-8 也应拒绝。
        bad[bad.size - 4 - custom.name.encodeToByteArray().size] = 0
        val error = invalid { BackupCodec.decode(bad) }
        assertFalse(error.message.orEmpty().contains(custom.name))
        assertNull(error.cause)
    }

    @Test fun manualRowsKeepChosenDatesAndSubmissionMetadataWithoutInventingAnEnd() {
        val manual = session.copy(
            id = "manual", date = day.minusDays(1), endedAt = null, activeSeconds = 60, targetSeconds = null, manual = true,
        )
        // 更正归属日时，提交时点保持不变。
        val edited = manual.copy(id = "moved", date = day.plusDays(2), activeSeconds = 86_400)
        val source = BackupSnapshot(sessions = listOf(manual, session, edited))
        val bytes = BackupCodec.encode(source)
        assertEquals(3, ByteBuffer.wrap(bytes).getInt(4))
        assertEquals(source, BackupCodec.decode(bytes))
        // 头部及列表长度之后的首字节是第一条专注记录的 manual 标志。
        invalid { BackupCodec.decode(bytes.clone().also { it[56] = 2 }) }
        invalid { BackupCodec.decode(bytes.withInt(4, 1)) }
        val encoded = BackupCodec.encode(BackupSnapshot(sessions = listOf(manual)))
        val activeSecondsOffset = 56 + 1 + 4 + manual.id.length + 4 + 12 + 4
        invalid { BackupCodec.decode(encoded.withInt(activeSecondsOffset, 61)) }
        for (bad in listOf(
            manual.copy(status = FocusStatus.RUNNING), manual.copy(status = FocusStatus.CANCELLED),
            manual.copy(endedAt = instant), manual.copy(targetSeconds = 60), manual.copy(paused = true),
            manual.copy(bootCount = 1), manual.copy(deadlineNanos = 1L), manual.copy(offsetMinutes = -1081),
            manual.copy(activeSeconds = 0), manual.copy(activeSeconds = 61), manual.copy(activeSeconds = 86_460),
        )) reject(BackupSnapshot(sessions = listOf(bad)))
    }

    @Test fun runningOrPausedFocusNeverTransfersAndForgedRunningStateIsRejected() {
        val running = session.copy(status = FocusStatus.RUNNING, endedAt = null, bootCount = 7, deadlineNanos = 15L)
        val paused = running.copy(id = "paused", paused = true, bootCount = null, deadlineNanos = null)
        val active = full.copy(sessions = listOf(running, paused))
        assertArrayEquals(BackupCodec.encode(full.copy(sessions = emptyList())), BackupCodec.encode(active))
        invalid { BackupCodec.validate(active) }
        val bytes = BackupCodec.encode(BackupSnapshot(sessions = listOf(session)))
        // 状态名称后有目标存在标志及秒数、无标签标志、空目录长度与四个设置标志。
        val status = bytes.size - 14 - "COMPLETED".length
        val forged = bytes.copyOfRange(0, status - 4) +
            ByteBuffer.allocate(4).putInt(7).array() + "RUNNING".encodeToByteArray() + bytes.takeLast(14).toByteArray()
        invalid { BackupCodec.decode(forged) }
        for (bad in listOf(
            session.copy(endedAt = null), session.copy(activeSeconds = -1), session.copy(targetSeconds = 0),
            session.copy(paused = true), session.copy(deadlineNanos = 1), session.copy(bootCount = 2),
            session.copy(offsetMinutes = 1081), session.copy(date = day.minusDays(1)),
        )) reject(full.copy(sessions = listOf(bad)))
    }

    @Test fun rejectsObsoleteOrUnknownVersionsTruncationTrailingBytesAndIllegalLengths() {
        val bytes = BackupCodec.encode(BackupSnapshot())
        for (length in bytes.indices) invalid { BackupCodec.decode(bytes.copyOf(length)) }
        for (version in listOf(0, -1, 4, 9)) invalid { BackupCodec.decode(bytes.withInt(4, version)) }
        invalid { BackupCodec.decode(bytes.withInt(0, 0)) }
        invalid { BackupCodec.decode(bytes + byteArrayOf(0)) }
        for (count in listOf(-1, 150_001, Int.MAX_VALUE)) invalid { BackupCodec.decode(bytes.withInt(8, count)) }
        for (i in bytes.size - 4 until bytes.size) {
            invalid { BackupCodec.decode(bytes.clone().also { it[i] = 2 }) }
        }
        val marked = BackupCodec.encode(full)
        for (length in listOf(-1, 0, 257, Int.MAX_VALUE)) invalid { BackupCodec.decode(marked.withInt(12, length)) }
        invalid { BackupCodec.decode(marked.clone().also { it[16] = 0xFF.toByte() }) }
        invalid { BackupCodec.decode(marked.withInt(16 + board.id.length, Int.MAX_VALUE)) }
        invalid { BackupCodec.decode(marked.withInt(16 + board.id.length + 20, 1_000_000_000)) }
        invalid { BackupCodec.decode(marked.copyOf(marked.size - 1)) }
    }

    @Test fun invalidEnumAndDuplicateIdsOnWireFailWithoutLeakingInput() {
        val bytes = BackupCodec.encode(BackupSnapshot(amounts = full.amounts))
        val badEnum = bytes.copyOf(bytes.size)
        "SECRET!!".encodeToByteArray().copyInto(badEnum, destinationOffset = 36)
        val error = invalid { BackupCodec.decode(badEnum) }
        assertFalse(error.message.orEmpty().contains("SECRET"))
        assertNull(error.cause)
        val repeated = BackupCodec.encode(BackupSnapshot(periods = listOf(period, period.copy(id = "else"))))
        // 四个列表长度后，首段的 4 字节长度、4 字节 id、日期和结束日空标志共 13 字节。
        "open".encodeToByteArray().copyInto(repeated, destinationOffset = 24 + 13 + 4)
        invalid { BackupCodec.decode(repeated) }
    }

    @Test fun currentBoardCutoffAndContinuityMustAgreeWithAllPlanDays() {
        val current = board.copy(lastPlannedDate = null)
        val next = current.copy(id = "next", startDate = day.plusDays(28))
        val plan = full.copy(boards = listOf(next, current))
        assertEquals(plan.boards, BackupCodec.decode(BackupCodec.encode(plan)).boards)
        reject(plan.copy(boards = listOf(current, next.copy(startDate = day.plusDays(27)))))
        reject(plan.copy(boards = listOf(current, next.copy(startDate = day.plusDays(29)))))
        reject(plan.copy(boards = listOf(board, next)))
        reject(plan.copy(notTaken = listOf(NotTakenMarkEntity(next.id, next.startDate))))
        reject(full.copy(boards = listOf(board.copy(lastPlannedDate = day.plusDays(28)))))
        reject(full.copy(boards = listOf(board.copy(pillCount = 30))))
        reject(full.copy(boards = listOf(board.copy(activeCount = -1))))
        reject(full.copy(settings = settings.copy(currentBoardId = null)))
        reject(full.copy(settings = settings.copy(currentBoardId = "missing")))
        reject(full.copy(logs = listOf(log.copy(boardId = "missing"))))
        reject(full.copy(notTaken = listOf(mark.copy(date = day.plusDays(5)))))
        reject(full.copy(logs = listOf(log.copy(date = day.minusDays(1)))))
        reject(full.copy(logs = listOf(log.copy(offsetMinutes = -1081))))
        reject(full.copy(notTaken = listOf(mark.copy(date = day))))
        reject(full.copy(logs = listOf(log, log.copy(id = "duplicateDay"))))
        reject(full.copy(logs = listOf(log, log.copy(date = day.plusDays(1)))))
    }

    @Test fun validatesEveryTableAndRejectsInconsistentPreferences() {
        for (snapshot in listOf(
            full.copy(boards = full.boards + board),
            full.copy(notTaken = full.notTaken + mark),
            full.copy(periods = full.periods + period),
            full.copy(amounts = full.amounts + full.amounts),
            full.copy(notes = full.notes + full.notes),
            full.copy(symptoms = full.symptoms + full.symptoms),
            full.copy(common = full.common + full.common),
            full.copy(preferences = full.preferences.drop(1)),
            full.copy(preferences = full.preferences.map { CommonSymptomPreferenceEntity(it.symptom, 0, true) }),
            full.copy(preferences = full.preferences.map { CommonSymptomPreferenceEntity("HEADACHE", it.position, true) }),
            full.copy(common = listOf(CommonSymptomEntity(day, "UNKNOWN"))),
            full.copy(sessions = full.sessions + session),
            full.copy(deferrals = full.deferrals + full.deferrals),
            full.copy(deferrals = listOf(EndCheckDeferralEntity("missing", day))),
            full.copy(deferrals = listOf(EndCheckDeferralEntity("overlap", day.plusDays(5)))),
            full.copy(deferrals = listOf(EndCheckDeferralEntity("open", day))),
            full.copy(threshold = 0), full.copy(threshold = 6),
            full.copy(periods = listOf(period.copy(endDate = day.minusDays(1))), deferrals = emptyList()),
            full.copy(settings = settings.copy(id = 1)), full.copy(settings = settings.copy(reminderTime = null)),
            full.copy(cards = "MEDBOX,MEDBOX"), full.copy(cards = "FOCUS,"), full.copy(cards = "OTHER"),
            full.copy(notes = listOf(PrivateNoteEntity(day, "  "))),
            full.copy(symptoms = listOf(SymptomDayEntity(day, null, null, null, null))),
        )) reject(snapshot)
    }

    @Test fun enforcesUtf8AndAggregateBoundsBeforeAllocatingOutput() {
        val oversizedBody = "中".repeat(350_000)
        reject(BackupSnapshot(notes = listOf(PrivateNoteEntity(day, oversizedBody))))
        reject(BackupSnapshot(notes = listOf(PrivateNoteEntity(day, "\uD800"))))
        reject(BackupSnapshot(periods = listOf(period.copy(id = "中".repeat(86)))))
        reject(BackupSnapshot(periods = listOf(period.copy(id = "bad\u0000id"))))
        reject(BackupSnapshot(periods = listOf(period.copy(startDate = LocalDate.MAX))))
        reject(BackupSnapshot(sessions = listOf(session.copy(endedAt = Instant.MAX))))
        invalid { BackupCodec.decode(ByteArray(BackupCodec.MAX_PLAINTEXT_BYTES + 1)) }
        val body = "a".repeat(1024 * 1024)
        val notes = List(16) { PrivateNoteEntity(day.plusDays(it.toLong()), body) }
        // V3 空结构 64 字节，每条备注另占 8 字节的日期和长度。
        val exact = notes.dropLast(1) + PrivateNoteEntity(day.plusDays(15), body.dropLast(64 + 8 * 16))
        BackupCodec.validate(BackupSnapshot(notes = exact))
        reject(BackupSnapshot(notes = notes))
    }

    private fun reject(snapshot: BackupSnapshot) {
        invalid { BackupCodec.validate(snapshot) }
        invalid { BackupCodec.encode(snapshot) }
    }

    private fun invalid(block: () -> Unit): IllegalArgumentException =
        assertThrows(IllegalArgumentException::class.java) { block() }

    private fun ByteArray.withInt(offset: Int, value: Int): ByteArray =
        clone().also { ByteBuffer.wrap(it).putInt(offset, value) }
}
