package com.pillbox.core.data.store

import androidx.room.withTransaction
import com.pillbox.core.data.db.BleedingAmountEntity
import com.pillbox.core.data.db.CommonSymptomEntity
import com.pillbox.core.data.db.CommonSymptomPreferenceEntity
import com.pillbox.core.data.db.NotTakenMarkEntity
import com.pillbox.core.data.db.PillboxDatabase
import com.pillbox.core.data.db.PrivateNoteEntity
import com.pillbox.core.data.db.toDomain
import com.pillbox.core.data.db.toEntity
import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.focus.FocusStatus
import com.pillbox.core.model.medbox.MedicationLog
import com.pillbox.core.model.medbox.NotTakenMark
import com.pillbox.core.model.medbox.PillBoard
import com.pillbox.core.model.period.BleedingAmount
import com.pillbox.core.model.period.BleedingPeriod
import com.pillbox.core.model.period.CommonSymptom
import com.pillbox.core.model.period.CommonSymptomPreferences
import com.pillbox.core.model.period.PrivateNote
import com.pillbox.core.model.period.SymptomDay
import com.pillbox.core.model.privacy.PrivacySettings
import com.pillbox.core.model.reminder.ReminderSettings
import com.pillbox.core.model.store.BleedingAmountStore
import com.pillbox.core.model.store.BleedingPeriodStore
import com.pillbox.core.model.store.CommonSymptomStore
import com.pillbox.core.model.store.FocusSessionStore
import com.pillbox.core.model.store.MedicationLogStore
import com.pillbox.core.model.store.PillBoardStore
import com.pillbox.core.model.store.PrivacySettingsStore
import com.pillbox.core.model.store.PrivateNoteStore
import com.pillbox.core.model.store.ReminderSettingsStore
import com.pillbox.core.model.store.SymptomDayStore
import java.time.LocalDate

/**
 * Room 实现的 Store。
 *
 * 均为阻塞读写的 `suspend` 接口；Room 在自身 IO 线程执行，
 * 调用方不需要也不应该再包一层主线程阻塞。
 */
class RoomPillBoardStore(private val db: PillboxDatabase) : PillBoardStore {

    override suspend fun currentBoard(): PillBoard? = db.boardDao().current()?.toDomain()

    override suspend fun boards(): List<PillBoard> = db.boardDao().all().map { it.toDomain() }

    override suspend fun upsertBoard(board: PillBoard) {
        db.boardDao().put(board.toEntity())
    }

    override suspend fun setCurrentBoard(boardId: String) {
        db.withTransaction {
            requireNotNull(db.boardDao().byId(boardId)) { "未知药板：$boardId" }
            db.settingsDao().updateCurrentBoard(boardId)
        }
    }

    override suspend fun deletePlannedBoard(currentBoardId: String, boardId: String): Boolean = db.withTransaction {
        val current = currentBoard() ?: return@withTransaction false
        current.id == currentBoardId && db.boardDao().deletePlannedBoard(currentBoardId, current.endDate, boardId) == 1
    }
}

class RoomMedicationLogStore(private val db: PillboxDatabase) : MedicationLogStore {

    override suspend fun logOn(boardId: String, date: LocalDate): MedicationLog? =
        db.medicationLogDao().onDate(boardId, date)?.toDomain()

    override suspend fun logsIn(from: LocalDate, to: LocalDate): List<MedicationLog> =
        db.medicationLogDao().inRange(from, to).map { it.toDomain() }

    override suspend fun upsertLog(log: MedicationLog): MedicationLog =
        db.medicationLogDao().putKeepingId(log.toEntity()).toDomain()

    override suspend fun deleteLog(id: String) {
        db.medicationLogDao().delete(id)
    }

    override suspend fun notTakenMarks(): Set<NotTakenMark> =
        db.medicationLogDao().allNotTaken().mapTo(mutableSetOf()) { NotTakenMark(it.boardId, it.date) }

    override suspend fun upsertNotTaken(mark: NotTakenMark) {
        db.medicationLogDao().putNotTaken(NotTakenMarkEntity(mark.boardId, mark.date))
    }

    override suspend fun deleteNotTaken(mark: NotTakenMark) {
        db.medicationLogDao().deleteNotTaken(mark.boardId, mark.date)
    }
}

class RoomBleedingPeriodStore(private val db: PillboxDatabase) : BleedingPeriodStore {

    override suspend fun periodsOverlapping(from: LocalDate, to: LocalDate): List<BleedingPeriod> =
        db.bleedingPeriodDao().overlapping(from, to).map { it.toDomain() }

    override suspend fun upsertPeriod(period: BleedingPeriod) {
        db.bleedingPeriodDao().put(period.toEntity())
    }

    override suspend fun deletePeriod(id: String) {
        db.bleedingPeriodDao().delete(id)
    }
}

class RoomBleedingAmountStore(private val db: PillboxDatabase) : BleedingAmountStore {

    override suspend fun amountsIn(from: LocalDate, to: LocalDate): Map<LocalDate, BleedingAmount> =
        db.bleedingAmountDao().inRange(from, to).associate { it.date to it.amount }

    override suspend fun upsertAmount(date: LocalDate, amount: BleedingAmount) {
        db.bleedingAmountDao().put(BleedingAmountEntity(date, amount))
    }

    override suspend fun deleteAmount(date: LocalDate) {
        db.bleedingAmountDao().delete(date)
    }
}

class RoomPrivateNoteStore(private val db: PillboxDatabase) : PrivateNoteStore {

    override suspend fun notesIn(from: LocalDate, to: LocalDate): Map<LocalDate, PrivateNote> =
        db.privateNoteDao().inRange(from, to).associate { it.date to PrivateNote(it.body) }

    override suspend fun upsertNote(date: LocalDate, note: PrivateNote) {
        db.privateNoteDao().put(PrivateNoteEntity(date, note.text))
    }

    override suspend fun deleteNote(date: LocalDate) {
        db.privateNoteDao().delete(date)
    }
}

class RoomCommonSymptomStore(private val db: PillboxDatabase) : CommonSymptomStore {

    override suspend fun commonSymptoms(): Map<LocalDate, Set<CommonSymptom>> =
        db.commonSymptomDao().all()
            .groupBy({ it.date }, { CommonSymptom.valueOf(it.symptom) })
            .mapValues { it.value.toSet() }

    override suspend fun setCommonSymptoms(date: LocalDate, symptoms: Set<CommonSymptom>) {
        val dao = db.commonSymptomDao()
        db.withTransaction {
            dao.deleteDay(date)
            if (symptoms.isNotEmpty()) {
                dao.insertDay(symptoms.map { CommonSymptomEntity(date, it.name) })
            }
        }
    }

    override suspend fun commonPreferences(): CommonSymptomPreferences {
        val rows = db.commonSymptomDao().preferences()
        if (rows.isEmpty()) return CommonSymptomPreferences()
        // 避免把损坏或不完整的偏好当作首次启动，再用默认值覆盖。
        check(rows.size == CommonSymptom.entries.size && rows.indices.all { rows[it].position == it })
        val order = rows.map { CommonSymptom.valueOf(it.symptom) }
        val visible = order.filterIndexed { index, _ -> rows[index].visible }.toSet()
        return CommonSymptomPreferences(order = order, visible = visible)
    }

    override suspend fun setCommonPreferences(preferences: CommonSymptomPreferences) {
        val order = preferences.order
        require(order.size == CommonSymptom.entries.size && order.containsAll(CommonSymptom.entries))
        // 一次批量写入完整顺序。即使全部隐藏也保留每一行，不改动任何记录日。
        db.commonSymptomDao().putPreferences(order.mapIndexed { index, symptom ->
            CommonSymptomPreferenceEntity(symptom.name, index, symptom in preferences.visible)
        })
    }
}

class RoomSymptomDayStore(private val db: PillboxDatabase) : SymptomDayStore {

    override suspend fun symptomOn(date: LocalDate): SymptomDay? =
        db.symptomDayDao().onDate(date)?.toDomain()

    override suspend fun symptomsIn(from: LocalDate, to: LocalDate): List<SymptomDay> =
        db.symptomDayDao().inRange(from, to).map { it.toDomain() }

    override suspend fun upsertSymptom(day: SymptomDay) {
        db.symptomDayDao().put(day.toEntity())
    }

    override suspend fun deleteSymptom(date: LocalDate) {
        db.symptomDayDao().delete(date)
    }
}

class RoomFocusSessionStore(private val db: PillboxDatabase) : FocusSessionStore {

    override suspend fun sessionsOn(date: LocalDate): List<FocusSession> =
        db.focusSessionDao().onDate(date).map { it.toDomain() }

    override suspend fun allSessions(): List<FocusSession> =
        db.focusSessionDao().all().map { it.toDomain() }

    override suspend fun runningSession(): FocusSession? =
        db.focusSessionDao().latestWithStatus(FocusStatus.RUNNING.name)?.toDomain()

    override suspend fun upsertSession(session: FocusSession) {
        db.focusSessionDao().put(session.toEntity())
    }

    override suspend fun deleteSession(id: String) {
        db.focusSessionDao().delete(id)
    }

    override suspend fun clearSessions() {
        db.maintenanceDao().deleteFocusSessions()
    }
}

class RoomReminderSettingsStore(private val db: PillboxDatabase) : ReminderSettingsStore {

    override suspend fun settings(): ReminderSettings {
        val row = db.settingsDao().current()
        return ReminderSettings(
            enabled = row?.reminderEnabled ?: false,
            time = row?.reminderTime,
        )
    }

    override suspend fun upsertSettings(settings: ReminderSettings) {
        db.settingsDao().updateReminder(settings.enabled, settings.time)
    }
}

class RoomPrivacySettingsStore(private val db: PillboxDatabase) : PrivacySettingsStore {

    override suspend fun settings(): PrivacySettings = PrivacySettings(
        showReminderDetailsOnLockScreen = db.settingsDao().current()?.showReminderDetails ?: false,
    )

    override suspend fun upsertSettings(settings: PrivacySettings) {
        db.settingsDao().updateShowReminderDetails(settings.showReminderDetailsOnLockScreen)
    }
}
