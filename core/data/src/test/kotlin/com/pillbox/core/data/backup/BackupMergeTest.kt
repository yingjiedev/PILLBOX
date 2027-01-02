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
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupMergeTest {
    private val date = LocalDate.of(2028, 2, 29)
    private val next = date.plusDays(1)
    private val start = Instant.parse("2028-02-29T15:58:00Z")
    private val board = BoardEntity("a", date.minusDays(5), 28, 24, start.minusSeconds(500_000))
    private val successor = board.copy(id = "b", startDate = board.startDate.plusDays(28))
    private val active = AppSettingsEntity(currentBoardId = board.id)
    private val log = MedicationLogEntity("dose", board.id, date, start.plusSeconds(180), 480)
    private val mark = NotTakenMarkEntity(board.id, date)
    private val period = BleedingPeriodEntity("interval", date.minusDays(9), null)
    private val session = FocusSessionEntity(
        "timer", date, start, 480, start.plusSeconds(300), 280, FocusStatus.COMPLETED, targetSeconds = 1500,
    )

    @Test
    fun directoryCollisionsKeepLocalHistoryAndRemapOnlyIncomingSessionsOnce() {
        val reading = FocusTagEntity("reading", "Read")
        val work = FocusTagEntity("work", "本机工作")
        val other = FocusTagEntity("study", "READ")
        val conflicting = FocusTagEntity("work", "备份练习")
        val local = BackupSnapshot(
            focusTags = listOf(reading, work),
            sessions = listOf(session.copy(tagId = work.id)),
        )
        val backup = BackupSnapshot(
            focusTags = listOf(conflicting, other),
            sessions = listOf(session.copy(id = "a", tagId = other.id), session.copy(id = "b", tagId = conflicting.id)),
        )
        val preview = previewBackup(local, backup)
        assertTrue(preview.conflicts.isEmpty())
        assertEquals(2, preview.addedCount)
        assertEquals(1, preview.addedFocusTags)
        val saved = mergeBackup(local, backup)
        val assigned = saved.focusTags.single { it.name == conflicting.name }.id
        assertNotEquals(work.id, assigned)
        assertEquals(listOf(reading, work), saved.focusTags.take(2))
        assertEquals(listOf(work.id, reading.id, assigned), saved.sessions.map { it.tagId })
        assertEquals(saved, mergeBackup(local, backup.copy(focusTags = backup.focusTags.reversed())))
        assertEquals(saved, mergeBackup(saved, backup))
        assertEquals(0, previewBackup(saved, backup).addedFocusTags)
    }

    @Test
    fun manualTagConflictIsPrivateAndOldBackupsPreserveExistingClassification() {
        val localTag = FocusTagEntity("reading", "本机自定义")
        val remoteTag = FocusTagEntity("study", "备份自定义")
        val manual = session.copy(manual = true, activeSeconds = 600, targetSeconds = null, endedAt = null)
        val local = BackupSnapshot(focusTags = listOf(localTag), sessions = listOf(manual.copy(tagId = localTag.id)))
        val backup = BackupSnapshot(focusTags = listOf(remoteTag), sessions = listOf(manual.copy(tagId = remoteTag.id)))
        val conflict = previewBackup(local, backup).conflicts.single()
        assertTrue(conflict.field.contains("标签不同"))
        val shown = conflict.field + conflict.localValue + conflict.backupValue
        assertFalse(shown.contains(localTag.name))
        assertFalse(shown.contains(remoteTag.name))
        assertEquals(local.sessions, mergeBackup(local, backup).sessions)
        val selected = mergeBackup(local, backup, setOf(conflict.id))
        assertEquals(backup.sessions, selected.sessions)
        assertEquals(listOf(localTag, remoteTag), selected.focusTags)
        assertTrue(previewBackup(selected, backup).conflicts.isEmpty())
        val old = BackupSnapshot(sessions = listOf(manual.copy(activeSeconds = 900)))
        val accepted = mergeBackup(local, old, setOf(previewBackup(local, old).conflicts.single().id))
        assertEquals(local.focusTags, accepted.focusTags)
        assertEquals(listOf(manual.copy(activeSeconds = 900, tagId = localTag.id)), accepted.sessions)
    }

    @Test
    fun preinstalledTagsDoNotBlockFirstRestoreOrReattachMissingSourceIds() {
        val preset = FocusTagEntity("reading", "阅读")
        val local = BackupSnapshot(focusTags = listOf(preset))
        val backup = BackupSnapshot(
            cards = "FOCUS", threshold = 5,
            sessions = listOf(session.copy(tagId = "reading")),
        )
        val saved = mergeBackup(local, backup)
        assertEquals(local.focusTags, saved.focusTags)
        assertEquals(listOf(session), saved.sessions)
        assertEquals(backup.cards, saved.cards)
        assertEquals(5, saved.threshold)
        assertEquals(saved, mergeBackup(saved, backup))
    }

    @Test
    fun pristineImportKeepsScheduleButNeverEnablesLockScreenDetails() {
        val preferences = CommonSymptom.entries.reversed().mapIndexed { index, item ->
            CommonSymptomPreferenceEntity(item.name, index, index == 0)
        }
        val backup = BackupSnapshot(
            boards = listOf(board, successor), logs = listOf(log),
            periods = listOf(period), deferrals = listOf(EndCheckDeferralEntity(period.id, next)),
            threshold = 10, preferences = preferences, sessions = listOf(session),
            cards = "FOCUS,PERIOD",
            settings = active.copy(reminderEnabled = true, reminderTime = LocalTime.NOON, showReminderDetails = true),
        )
        val preview = previewBackup(BackupSnapshot(), backup)
        assertEquals(BackupRange(3, board.startDate, successor.startDate.plusDays(27)), preview.medication)
        assertEquals(BackupRange(1, period.startDate, period.startDate), preview.period)
        // 整段计时归属开始日，结束时已跨午夜。
        assertEquals(BackupRange(1, date, date), preview.focus)
        assertEquals(5, preview.addedCount)
        assertEquals(0, preview.skippedCount)
        assertTrue(preview.conflicts.isEmpty())
        val merged = mergeBackup(BackupSnapshot(), backup)
        assertEquals(backup.copy(settings = backup.settings.copy(showReminderDetails = false)), merged)
        assertEquals(0, previewBackup(merged, backup).addedCount)
        assertEquals(merged, mergeBackup(merged, backup))
    }

    @Test
    fun importingFirstBoardIntoCustomizedDeviceOnlyAdoptsItsPointer() {
        val local = BackupSnapshot(
            cards = "", threshold = 0, settings = AppSettingsEntity(showReminderDetails = true),
        )
        val backup = BackupSnapshot(
            boards = listOf(board), periods = listOf(period),
            settings = active.copy(reminderEnabled = true, reminderTime = LocalTime.NOON),
            deferrals = listOf(EndCheckDeferralEntity(period.id, next)), cards = "MEDBOX",
        )
        val result = mergeBackup(local, backup)
        assertEquals(local.settings.copy(currentBoardId = board.id), result.settings)
        assertEquals("", result.cards)
        assertEquals(0, result.threshold)
        assertTrue(result.deferrals.isEmpty())
    }

    @Test
    fun takenAndNotTakenAreOneConflictPerPlannedDayAndKeepOriginalOffset() {
        val local = BackupSnapshot(
            boards = listOf(board, successor), settings = active, logs = listOf(log),
            notTaken = listOf(mark.copy(date = next)),
        )
        val moved = log.copy(id = "other", date = next)
        val backup = BackupSnapshot(boards = listOf(board), settings = active, logs = listOf(moved), notTaken = listOf(mark))
        val preview = previewBackup(local, backup)
        assertNull(preview.medicationWarning)
        assertEquals(0, preview.addedCount)
        assertEquals(3, preview.skippedCount)
        assertEquals(listOf(date, next), preview.conflicts.map { it.date })
        assertTrue(preview.conflicts.first().localValue.contains("2028-03-01 00:01:00+08:00"))
        assertEquals("未服用", preview.conflicts.first().backupValue)
        assertEquals(local, mergeBackup(local, backup))

        val firstOnly = mergeBackup(local, backup, setOf(preview.conflicts.first().id))
        assertTrue(firstOnly.logs.isEmpty())
        assertEquals(setOf(date, next), firstOnly.notTaken.map { it.date }.toSet())
        assertEquals(1, previewBackup(firstOnly, backup).conflicts.size)
        val bothIds = preview.conflicts.mapTo(mutableSetOf()) { it.id }
        val both = mergeBackup(local, backup, bothIds)
        assertEquals(listOf(mark), both.notTaken)
        assertEquals(listOf(moved), both.logs)
        assertEquals(active, both.settings)
        assertEquals(listOf(board, successor), both.boards)
        assertEquals(both, mergeBackup(both, backup, bothIds))
    }

    @Test
    fun identicalTakenTimeUsesNaturalDayKeyAndChangedOffsetIsReviewable() {
        val local = BackupSnapshot(boards = listOf(board), settings = active, logs = listOf(log))
        val equivalent = local.copy(logs = listOf(log.copy(id = "same-day")))
        assertTrue(previewBackup(local, equivalent).conflicts.isEmpty())
        assertEquals(local, mergeBackup(local, equivalent))
        val changed = local.copy(logs = listOf(log.copy(offsetMinutes = -300)))
        val conflict = previewBackup(local, changed).conflicts.single()
        assertNotEquals(conflict.localValue, conflict.backupValue)
        assertEquals(changed, mergeBackup(local, changed, setOf(conflict.id)))
    }

    @Test
    fun incompatiblePlanOrReusedDoseIdSkipsWholeMedicationGroupOnly() {
        val local = BackupSnapshot(boards = listOf(board, successor), settings = active, logs = listOf(log))
        val different = board.copy(id = "other", startDate = board.startDate.minusDays(10))
        val cases = listOf(
            BackupSnapshot(boards = listOf(different), settings = active.copy(currentBoardId = different.id)),
            BackupSnapshot(boards = listOf(board.copy(lastPlannedDate = date)), settings = active),
            BackupSnapshot(boards = listOf(board), settings = active, logs = listOf(log.copy(date = next))),
            BackupSnapshot(
                boards = listOf(successor), settings = active.copy(currentBoardId = successor.id),
                notTaken = listOf(NotTakenMarkEntity(successor.id, successor.startDate)),
            ),
            BackupSnapshot(
                boards = listOf(successor.copy(id = "foreign")), settings = active.copy(currentBoardId = "foreign"),
            ),
        )
        for (case in cases) {
            val backup = case.copy(sessions = listOf(session))
            val preview = previewBackup(local, backup)
            assertFalse(preview.medicationWarning.isNullOrBlank())
            assertTrue(preview.conflicts.isEmpty())
            assertEquals(1, preview.addedCount)
            assertEquals(preview.medication.count, preview.skippedCount)
            assertEquals(local.copy(sessions = backup.sessions), mergeBackup(local, backup))
        }
    }

    @Test
    fun shortenedHistoricalBoardCanFillGapWithoutChangingPointerOrStartingContinuity() {
        val local = BackupSnapshot(boards = listOf(board), settings = active)
        val older = board.copy(
            id = "history", startDate = board.startDate.minusDays(8), lastPlannedDate = board.startDate.minusDays(1),
        )
        val backup = BackupSnapshot(
            boards = listOf(older), settings = active.copy(currentBoardId = older.id),
            notTaken = listOf(NotTakenMarkEntity(older.id, older.startDate)),
        )
        assertNull(previewBackup(local, backup).medicationWarning)
        val merged = mergeBackup(local, backup)
        assertEquals(setOf(board, older), merged.boards.toSet())
        assertEquals(active, merged.settings)
        assertEquals(merged, mergeBackup(merged, backup))
        val withFuture = local.copy(boards = listOf(board, successor))
        assertTrue(previewBackup(local, withFuture).medicationWarning != null)
        assertEquals(local, mergeBackup(local, withFuture))
    }

    @Test
    fun dailyFieldsMergeSeparatelyAndNeverExposeEitherNoteBody() {
        val old = SymptomDayEntity(date, PainLevel.NONE, MoodLevel.CALM, EnergyLevel.HIGH, null)
        val updated = SymptomDayEntity(date, PainLevel.SEVERE, MoodLevel.IRRITABLE, null, SleepLevel.GOOD)
        val local = BackupSnapshot(
            notes = listOf(PrivateNoteEntity(date, "合成私密正文甲")),
            common = listOf(CommonSymptomEntity(date, "NAUSEA")),
            symptoms = listOf(old), amounts = listOf(BleedingAmountEntity(date, BleedingAmount.LIGHT)),
        )
        val backup = BackupSnapshot(
            notes = listOf(PrivateNoteEntity(date, "合成私密正文乙")),
            common = listOf(CommonSymptomEntity(date, "HEADACHE"), CommonSymptomEntity(date, "NAUSEA")),
            symptoms = listOf(updated), amounts = listOf(BleedingAmountEntity(date, BleedingAmount.HEAVY)),
        )
        val plan = previewBackup(local, backup)
        assertEquals(BackupRange(7, date, date), plan.period)
        assertEquals(BackupRange(0, null, null), plan.medication)
        assertEquals(2, plan.addedCount)
        assertEquals(5, plan.skippedCount)
        assertEquals(setOf("私密备注", "出血量", "痛经", "情绪"), plan.conflicts.map { it.field }.toSet())
        assertEquals(4, plan.conflicts.map { it.id }.toSet().size)
        val note = plan.conflicts.single { it.field == "私密备注" }
        assertEquals("内容已隐藏", note.localValue)
        assertEquals("内容已隐藏", note.backupValue)
        assertFalse("$plan $note ${plan.conflicts}".contains("私密正文"))
        assertFalse("$plan $note ${plan.conflicts}".contains(date.toString()))
        val selection = plan.conflicts.filter { it.field == "痛经" || it.field == "私密备注" }.map { it.id }.toSet()
        val merged = mergeBackup(local, backup, selection)
        assertEquals(old.copy(pain = updated.pain, sleep = updated.sleep), merged.symptoms.single())
        assertEquals(local.amounts, merged.amounts)
        assertEquals("合成私密正文乙", merged.notes.single().body)
        assertEquals("合成私密正文甲", local.notes.single().body)
        assertEquals(setOf("NAUSEA", "HEADACHE"), merged.common.map { it.symptom }.toSet())
        val reloaded = backup.copy(notes = listOf(PrivateNoteEntity(date, "合成私密正文乙")))
        val repeated = previewBackup(merged, reloaded)
        assertEquals(0, repeated.addedCount)
        assertEquals(2, repeated.conflicts.size)
        assertEquals(merged, mergeBackup(merged, reloaded, selection))
    }

    @Test
    fun periodChangeDropsStaleDeferralButKeepsIndependentRecordsAndOtherIntervals() {
        val local = BackupSnapshot(
            periods = listOf(period), deferrals = listOf(EndCheckDeferralEntity(period.id, next)),
            amounts = listOf(BleedingAmountEntity(date, BleedingAmount.MODERATE)),
            notes = listOf(PrivateNoteEntity(date, "合成样本")),
        )
        val closed = period.copy(endDate = date.minusDays(1))
        val other = period.copy(id = "other", startDate = period.startDate.plusDays(1), endDate = date.minusDays(2))
        val backup = BackupSnapshot(periods = listOf(other, closed))
        val preview = previewBackup(local, backup)
        assertEquals(1, preview.addedCount)
        assertEquals(1, preview.skippedCount)
        assertEquals(local.deferrals, mergeBackup(local, backup).deferrals)
        val result = mergeBackup(local, backup, setOf(preview.conflicts.single().id))
        assertTrue(result.deferrals.isEmpty())
        assertEquals(listOf(closed, other), result.periods)
        assertEquals(local.amounts, result.amounts)
        assertEquals(local.notes, result.notes)
    }

    @Test
    fun focusEditFollowsIdAndReplacesTheWholeSessionOnlyOnce() {
        val local = BackupSnapshot(sessions = listOf(session))
        val edited = session.copy(
            date = next, startedAt = start.plusSeconds(86_400), endedAt = start.plusSeconds(86_460),
            activeSeconds = 60, status = FocusStatus.CANCELLED,
        )
        val other = session.copy(id = "another", startedAt = start.minusSeconds(1000), endedAt = start.minusSeconds(600))
        val backup = BackupSnapshot(sessions = listOf(other, edited))
        val preview = previewBackup(local, backup)
        assertEquals(BackupRange(2, date, next), preview.focus)
        val conflict = preview.conflicts.single()
        assertTrue(conflict.localValue.contains("已完成"))
        assertTrue(conflict.backupValue.contains("已取消"))
        assertEquals(next, conflict.date)
        assertEquals(conflict.id, previewBackup(local, backup.copy(sessions = backup.sessions.reversed())).conflicts.single().id)
        assertEquals(listOf(session, other), mergeBackup(local, backup).sessions)
        val result = mergeBackup(local, backup, setOf(conflict.id))
        assertEquals(listOf(edited, other), result.sessions)
        assertEquals(result, mergeBackup(result, backup, setOf(conflict.id)))
    }

    @Test
    fun manualConflictsShowOnlyChosenDateAndMinutesAndKeepTheOriginalByDefault() {
        val manual = session.copy(
            manual = true, date = date.minusDays(5), activeSeconds = 1500, targetSeconds = null, endedAt = null,
        )
        val local = BackupSnapshot(sessions = listOf(manual))
        val incoming = BackupSnapshot(sessions = listOf(manual.copy(date = date, activeSeconds = 1800)))
        val preview = previewBackup(local, incoming)
        assertEquals(BackupRange(1, date, date), preview.focus)
        val conflict = preview.conflicts.single()
        assertEquals("手动补记 · 2028-02-24 · 25 分钟", conflict.localValue)
        assertEquals("手动补记 · 2028-02-29 · 30 分钟", conflict.backupValue)
        assertEquals(local, mergeBackup(local, incoming))
        val chosen = mergeBackup(local, incoming, setOf(conflict.id))
        assertEquals(incoming, chosen)
        assertTrue(previewBackup(chosen, incoming).conflicts.isEmpty())
        val equivalent = local.copy(sessions = listOf(manual.copy(startedAt = start.plusSeconds(10), offsetMinutes = 0)))
        assertTrue(previewBackup(local, equivalent).conflicts.isEmpty())
        assertEquals(local, mergeBackup(local, equivalent))
        val timer = BackupSnapshot(sessions = listOf(session))
        val mixed = previewBackup(timer, local).conflicts.single()
        assertTrue(mixed.localValue.contains("已完成"))
        assertEquals(conflict.localValue, mixed.backupValue)
        assertEquals(local, mergeBackup(timer, local, setOf(mixed.id)))
    }

    @Test
    fun malformedSnapshotIsRejectedBeforeAnyChangesAreOffered() {
        val running = session.copy(endedAt = null, status = FocusStatus.RUNNING)
        val local = BackupSnapshot(boards = listOf(board), settings = active, logs = listOf(log))
        for (invalid in listOf(
            BackupSnapshot(sessions = listOf(running)),
            local.copy(notTaken = listOf(mark)),
            local.copy(settings = active.copy(currentBoardId = "missing")),
            local.copy(logs = listOf(log.copy(date = board.startDate.minusDays(1)))),
        )) {
            assertTrue(runCatching { previewBackup(local, invalid) }.isFailure)
            assertTrue(runCatching { mergeBackup(local, invalid) }.isFailure)
        }
        assertEquals(listOf(log), local.logs)
    }
}
