package com.pillbox.core.data.backup

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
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
import com.pillbox.core.data.db.PillboxDatabase
import com.pillbox.core.data.db.PrivateNoteEntity
import com.pillbox.core.data.db.SymptomDayEntity
import com.pillbox.core.data.store.RoomFocusSessionStore
import com.pillbox.core.model.focus.FocusStatus
import com.pillbox.core.model.period.BleedingAmount
import com.pillbox.core.model.period.CommonSymptom
import com.pillbox.core.model.period.MoodLevel
import com.pillbox.core.model.period.PainLevel
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomBackupTest {
    private lateinit var db: PillboxDatabase
    private lateinit var backup: RoomBackup
    private val day = LocalDate.of(2027, 1, 25)
    private val now = Instant.parse("2027-01-25T01:00:00.123Z")
    private val board = BoardEntity("board", day.minusDays(24), 28, 24, now.minusSeconds(2_000_000))
    private val period = BleedingPeriodEntity("period", day.minusDays(7), null)
    private val session = FocusSessionEntity(
        "focus", day, now, 480, now.plusSeconds(1500), 1500, FocusStatus.COMPLETED,
    )
    private val sample = BackupSnapshot(
        boards = listOf(board),
        logs = listOf(MedicationLogEntity("dose", board.id, day, now, 480)),
        periods = listOf(period),
        amounts = listOf(BleedingAmountEntity(day, BleedingAmount.LIGHT)),
        notes = listOf(PrivateNoteEntity(day, "合成甲")),
        symptoms = listOf(SymptomDayEntity(day, PainLevel.NONE, MoodLevel.CALM, null, null)),
        common = listOf(CommonSymptomEntity(day, "NAUSEA")),
        preferences = CommonSymptom.entries.reversed().mapIndexed { index, symptom ->
            CommonSymptomPreferenceEntity(symptom.name, index, visible = false)
        },
        threshold = 5,
        deferrals = listOf(EndCheckDeferralEntity(period.id, day.plusDays(1))),
        sessions = listOf(session),
        settings = AppSettingsEntity(
            currentBoardId = board.id, reminderEnabled = true, reminderTime = LocalTime.of(21, 15),
        ),
        cards = "FOCUS,MEDBOX",
    )
    private val edited = sample.copy(
        logs = emptyList(),
        notTaken = listOf(NotTakenMarkEntity(board.id, day)),
        periods = listOf(period.copy(startDate = day.minusDays(8))),
        amounts = listOf(BleedingAmountEntity(day, BleedingAmount.HEAVY)),
        notes = listOf(PrivateNoteEntity(day, "合成乙")),
        settings = sample.settings.copy(reminderTime = LocalTime.NOON),
        cards = "",
    )

    @Before fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PillboxDatabase::class.java).build()
        backup = RoomBackup(db)
    }

    @After fun close() = db.close()

    @Test fun restoringTagDirectoryNeverRelabelsAnOrphanAndRollsBackOnFailedSessionWrite() = runBlocking {
        db.focusSessionDao().put(session.copy(tagId = "reading"))
        val before = backup.snapshot(null)
        assertNull(before.sessions.single().tagId)
        val tag = FocusTagEntity("reading", "合成标签")
        val imported = session.copy(id = "new", tagId = tag.id)
        val file = BackupSnapshot(focusTags = listOf(tag), sessions = listOf(imported))
        val incoming = BackupCodec.decode(BackupCodec.encode(file))
        val sqlite = db.openHelper.writableDatabase
        sqlite.execSQL(
            """CREATE TRIGGER abort_import BEFORE INSERT ON focus_sessions WHEN NEW.id = 'new'
                BEGIN SELECT RAISE(ABORT, 'synthetic failure'); END""",
        )
        try {
            failure(BackupRestoreFailure.STORAGE) {
                backup.restore(before, incoming, emptySet(), null)
            }
            assertTrue(db.focusTagDao().all().isEmpty())
            assertEquals(listOf(session.copy(tagId = tag.id)), db.focusSessionDao().all())
        } finally {
            sqlite.execSQL("DROP TRIGGER abort_import")
        }
        val saved = backup.restore(before, incoming, emptySet(), null)
        assertEquals(listOf(tag), db.focusTagDao().all())
        assertEquals(setOf(session, imported), db.focusSessionDao().all().toSet())
        assertEquals(saved, RoomBackup(db).restore(saved, incoming, emptySet(), null))
        assertEquals(saved, BackupCodec.decode(BackupCodec.encode(saved)))
    }

    @Test fun directoryChangesInvalidatePreviewAndRestoredTagConflictsStaySeparate() = runBlocking {
        val local = FocusTagEntity("reading", "合成旧称")
        db.focusTagDao().replaceAll(listOf(local))
        db.focusSessionDao().put(session.copy(tagId = local.id))
        val before = backup.snapshot(null)
        val incoming = BackupSnapshot(
            focusTags = listOf(local.copy(name = "合成外部")),
            sessions = listOf(session.copy(id = "new", tagId = local.id)),
        )
        val renamed = local.copy(name = "合成本机")
        db.focusTagDao().replaceAll(listOf(renamed))
        failure(BackupRestoreFailure.LOCAL_CHANGED) {
            backup.restore(before, incoming, emptySet(), null)
        }
        val saved = backup.restore(backup.snapshot(null), incoming, emptySet(), null)
        val tags = saved.focusTags.associateBy { it.id }
        val records = saved.sessions.associateBy { it.id }
        assertEquals(2, tags.size)
        assertEquals(renamed, tags[local.id])
        assertEquals(local.id, records.getValue(session.id).tagId)
        val changed = requireNotNull(records.getValue("new").tagId)
        assertTrue(changed != local.id)
        assertEquals("合成外部", tags.getValue(changed).name)
        assertEquals(saved, backup.restore(saved, incoming, emptySet(), null))
    }

    @Test fun legacyRowsUseDefaultsAndUnsupportedPayloadVersionsDoNotChangeData() = runBlocking {
        // 旧记录没有截止日、目标时长、提示设置或今日卡片偏好。
        db.boardDao().insert(board)
        db.settingsDao().updateCurrentBoard(board.id)
        db.focusSessionDao().put(session)
        val before = backup.snapshot(null)
        assertEquals(8, before.threshold)
        assertNull(before.cards)
        assertNull(before.boards.single().lastPlannedDate)
        assertNull(before.sessions.single().targetSeconds)
        assertTrue(before.deferrals.isEmpty())
        val bytes = BackupCodec.encode(before)
        assertEquals(before, BackupCodec.decode(bytes))
        for (unsupported in listOf(0, 4)) {
            bytes[7] = unsupported.toByte()
            assertTrue(runCatching { BackupCodec.decode(bytes) }.exceptionOrNull() is IllegalArgumentException)
        }
        assertEquals(before, backup.snapshot(null))
    }

    @Test fun manualFocusRestoresChosenDateAndRoundTripsWithoutCreatingATimer() = runBlocking {
        val manual = session.copy(
            id = "manual", date = LocalDate.of(2026, 12, 31), manual = true, endedAt = null,
        )
        val source = BackupSnapshot(sessions = listOf(session, manual))
        val incoming = BackupCodec.decode(BackupCodec.encode(source))
        backup.restore(backup.snapshot(null), incoming, emptySet(), null)
        val disk = RoomFocusSessionStore(db)
        val restored = disk.sessionsOn(manual.date).single()
        assertTrue(restored.manual)
        assertEquals(now, restored.startedAt)
        assertNull(restored.displayStartedAt)
        assertNull(restored.displayEndedAt)
        assertNull(restored.endedAt)
        assertEquals(1500, restored.activeSeconds)
        assertNull(disk.runningSession())
        val exported = BackupCodec.decode(BackupCodec.encode(RoomBackup(db).snapshot(null)))
        assertEquals(source.sessions.toSet(), exported.sessions.toSet())
        val corrected = manual.copy(date = day.minusDays(1), activeSeconds = 600)
        val edited = BackupSnapshot(sessions = listOf(corrected))
        val choice = previewBackup(exported, edited).conflicts.single()
        val saved = backup.restore(exported, edited, setOf(choice.id), null)
        assertTrue(disk.sessionsOn(manual.date).isEmpty())
        assertEquals(600, disk.sessionsOn(corrected.date).single().activeSeconds)
        assertEquals(setOf(session, corrected), saved.sessions.toSet())
        assertEquals(saved, backup.restore(saved, edited, emptySet(), null))
    }

    @Test fun activeSessionsAreExcludedFromExportsAndBlockAnyRestore() = runBlocking {
        val historical = session.copy(paused = true, bootCount = 7, deadlineNanos = 123L)
        db.focusSessionDao().put(historical)
        val before = backup.snapshot(null)
        assertEquals(listOf(session), before.sessions)
        for (paused in listOf(false, true)) {
            val running = session.copy(id = "active", status = FocusStatus.RUNNING, endedAt = null, paused = paused)
            db.focusSessionDao().put(running)
            assertEquals(before, backup.snapshot(null))
            failure(BackupRestoreFailure.FOCUS_RUNNING) {
                backup.restore(before, sample, emptySet(), null)
            }
            assertEquals(setOf(historical, running), db.focusSessionDao().all().toSet())
            assertTrue(db.boardDao().all().isEmpty())
        }
    }

    @Test fun encryptedFileCanBeOpenedOnAndroidBeforeImportingAnyRows() = runBlocking {
        val secret = "试验备份-2027-01".toCharArray()
        val bytes = BackupFile.encrypt(BackupCodec.encode(sample), secret)
        val before = backup.snapshot(null)
        val failure = runCatching {
            BackupFile.decrypt(bytes.inputStream(), "wrong".toCharArray())
        }.exceptionOrNull()
        assertTrue(failure is BackupFile.Invalid)
        assertSameData(before, backup.snapshot(null))
        val incoming = BackupCodec.decode(BackupFile.decrypt(bytes.inputStream(), secret))
        val result = backup.restore(before, incoming, emptySet(), null)
        assertSameData(sample, result)
    }

    @Test fun pristineImportKeepsAllTablesAndRepeatsWithoutDuplicatingRecords() = runBlocking {
        val incoming = sample.copy(settings = sample.settings.copy(showReminderDetails = true))
        val restored = backup.restore(backup.snapshot(null), incoming, emptySet(), null)
        assertFalse(restored.settings.showReminderDetails)
        assertSameData(sample, restored)
        val fresh = RoomBackup(db).snapshot(restored.cards)
        assertSameData(sample, fresh)
        val again = backup.restore(fresh, incoming, emptySet(), fresh.cards)
        assertSameData(sample, again)
        assertEquals(0, previewBackup(again, incoming).addedCount)
        assertEquals(1, db.medicationLogDao().inRange(day, day).size)
        assertEquals(1, db.focusSessionDao().all().size)
        assertTrue(db.commonSymptomDao().preferences().none { it.visible })
    }

    @Test fun sameDayConflictsAreExplicitAndSettingChangesStayLocal() = runBlocking {
        val local = seed()
        val conflicts = previewBackup(local, edited).conflicts
        assertEquals(4, conflicts.size)
        failure(BackupRestoreFailure.INVALID_SELECTION) {
            backup.restore(local, edited, setOf("obsolete"), local.cards)
        }
        assertSameData(local, backup.restore(local, edited, emptySet(), local.cards))
        val chosen = conflicts.filter { it.field == "服药记录" || it.field == "出血区间" }.mapTo(hashSetOf()) { it.id }
        val saved = backup.restore(local, edited, chosen, local.cards)
        assertTrue(saved.logs.isEmpty())
        assertEquals(edited.notTaken, saved.notTaken)
        assertEquals(edited.periods, saved.periods)
        // Room REPLACE 区间时会级联删除延期，恢复必须在同一事务内重新插入。
        assertEquals(day.plusDays(1), saved.deferrals.single().nextDate)
        assertEquals(local.amounts, saved.amounts)
        assertEquals("合成甲", saved.notes.single().body)
        assertEquals(local.settings, saved.settings)
        assertTrue(saved.settings.showReminderDetails)
        assertEquals(local.cards, saved.cards)
        val reverse = previewBackup(saved, sample).conflicts.single { it.field == "服药记录" }
        val taken = backup.restore(saved, sample, setOf(reverse.id), saved.cards)
        assertEquals(sample.logs, taken.logs)
        assertTrue(taken.notTaken.isEmpty())
    }

    @Test fun changesToCardsPrivacyOrSameDateNoteInvalidateThePreview() = runBlocking {
        val local = seed()
        failure(BackupRestoreFailure.LOCAL_CHANGED) {
            backup.restore(local, edited, emptySet(), "MEDBOX")
        }
        db.settingsDao().updateShowReminderDetails(false)
        failure(BackupRestoreFailure.LOCAL_CHANGED) {
            backup.restore(local, edited, emptySet(), local.cards)
        }
        db.settingsDao().updateShowReminderDetails(true)
        db.privateNoteDao().put(PrivateNoteEntity(day, "合成丙"))
        failure(BackupRestoreFailure.LOCAL_CHANGED) {
            backup.restore(local, edited, emptySet(), local.cards)
        }
        val after = backup.snapshot(local.cards)
        assertEquals("合成丙", after.notes.single().body)
        assertEquals(local.logs, after.logs)
        assertEquals(local.settings, after.settings)
    }

    @Test fun invalidIncomingReferencesAreRejectedBeforeAnyWrites() = runBlocking {
        val local = seed()
        val invalid = edited.copy(notTaken = listOf(NotTakenMarkEntity("missing", day)))
        failure(BackupRestoreFailure.INVALID_CONTENT) {
            backup.restore(local, invalid, emptySet(), local.cards)
        }
        assertSameData(local, backup.snapshot(local.cards))
    }

    @Test fun abortDuringNoteWriteRollsBackEarlierMedicationPeriodAndAmountChangesThenRetries() = runBlocking {
        val local = seed()
        val choices = previewBackup(local, edited).conflicts.mapTo(hashSetOf()) { it.id }
        // 只作用于本测试的内存库。此时同一事务已更改服药状态、区间、延期和量值。
        val sqlite = db.openHelper.writableDatabase
        sqlite.execSQL(
            """CREATE TRIGGER interrupt_restore BEFORE INSERT ON private_notes
                BEGIN SELECT RAISE(ABORT, 'synthetic failure'); END""",
        )
        try {
            failure(BackupRestoreFailure.STORAGE) {
                backup.restore(local, edited, choices, local.cards)
            }
            assertSameData(local, backup.snapshot(local.cards))
        } finally {
            sqlite.execSQL("DROP TRIGGER interrupt_restore")
        }
        val retried = backup.restore(local, edited, choices, local.cards)
        assertSameData(edited.copy(cards = local.cards, settings = local.settings), retried)
        assertSameData(retried, backup.snapshot(retried.cards))
    }

    @Test fun silentlyIgnoredWriteAlsoAbortsTheWholeRestore() = runBlocking {
        val local = seed()
        val choices = previewBackup(local, edited).conflicts.mapTo(hashSetOf()) { it.id }
        db.openHelper.writableDatabase.execSQL(
            """CREATE TRIGGER ignore_note BEFORE INSERT ON private_notes
                BEGIN SELECT RAISE(IGNORE); END""",
        )
        failure(BackupRestoreFailure.STORAGE) {
            backup.restore(local, edited, choices, local.cards)
        }
        assertSameData(local, backup.snapshot(local.cards))
    }

    private suspend fun seed(): BackupSnapshot {
        backup.restore(backup.snapshot(null), sample, emptySet(), null)
        db.settingsDao().updateShowReminderDetails(true)
        return backup.snapshot(sample.cards)
    }

    private suspend fun failure(reason: BackupRestoreFailure, block: suspend () -> Unit) {
        try {
            block()
            throw AssertionError("Expected restore rejection")
        } catch (e: BackupRestoreException) {
            assertEquals(reason, e.reason)
            assertNull(e.cause)
        }
    }

    private fun assertSameData(expected: BackupSnapshot, actual: BackupSnapshot) {
        assertEquals(expected.settings, actual.settings)
        assertArrayEquals(BackupCodec.encode(expected), BackupCodec.encode(actual))
    }
}
