package com.pillbox.core.data.backup

import androidx.room.withTransaction
import com.pillbox.core.data.db.AppSettingsEntity
import com.pillbox.core.data.db.CommonSymptomEntity
import com.pillbox.core.data.db.CommonSymptomPreferenceEntity
import com.pillbox.core.data.db.EndCheckDeferralEntity
import com.pillbox.core.data.db.EndCheckSettingsEntity
import com.pillbox.core.data.db.PillboxDatabase
import com.pillbox.core.data.db.PrivateNoteEntity
import com.pillbox.core.model.focus.FocusStatus
import java.time.LocalDate
import kotlin.coroutines.cancellation.CancellationException

enum class BackupRestoreFailure {
    FOCUS_RUNNING, LOCAL_CHANGED, INVALID_SELECTION, INVALID_CONTENT, STORAGE,
}

/** 不保留可能带有备注、标识符或 SQL 参数的底层异常。 */
class BackupRestoreException(val reason: BackupRestoreFailure) : IllegalStateException(reason.name)

/**
 * 调用方在锁住各模块的写队列并排空旧写入后再恢复。卡片偏好在数据库之外，
 * 传入最新值用于复核，成功返回后由调用方应用结果中的 cards。
 */
class RoomBackup(private val db: PillboxDatabase) {
    suspend fun snapshot(cards: String?): BackupSnapshot = guarded {
        db.withTransaction {
            read(cards, restoring = false).also(BackupCodec::validate)
        }
    }

    suspend fun restore(
        expected: BackupSnapshot,
        incoming: BackupSnapshot,
        useBackup: Set<String>,
        currentCards: String?,
    ): BackupSnapshot = guarded {
        val selections = useBackup.toSet()
        db.withTransaction {
            val local = read(currentCards, restoring = true)
            if (!local.sameContents(expected)) fail(BackupRestoreFailure.LOCAL_CHANGED)
            val (preview, merged) = planBackup(local, incoming, selections)
            val choices = preview.conflicts.mapTo(hashSetOf()) { it.id }
            if (!choices.containsAll(selections)) fail(BackupRestoreFailure.INVALID_SELECTION)
            if (merged.settings.showReminderDetails != local.settings.showReminderDetails) {
                fail(BackupRestoreFailure.INVALID_CONTENT)
            }
            if (local.sameContents(merged)) return@withTransaction local
            applyChanges(local, merged)
            // 检查唯一索引冲突、外键级联、忽略写入和时点精度损失。异常必须在事务内抛出。
            val saved = read(merged.cards, restoring = true)
            if (!saved.sameContents(merged)) fail(BackupRestoreFailure.STORAGE)
            saved
        }
    }

    private suspend fun read(cards: String?, restoring: Boolean): BackupSnapshot {
        val sessions = db.focusSessionDao().all().mapNotNull { row ->
            if (row.status == FocusStatus.RUNNING) {
                if (restoring) fail(BackupRestoreFailure.FOCUS_RUNNING)
                null
            } else {
                // 历史行可能仍有旧版写入的设备计时信息，不能带到另一台设备。
                row.copy(paused = false, bootCount = null, deadlineNanos = null)
            }
        }
        val first = LocalDate.of(1, 1, 1)
        val last = LocalDate.of(9999, 12, 31)
        return BackupSnapshot(
            boards = db.boardDao().all(),
            logs = db.medicationLogDao().inRange(first, last),
            notTaken = db.medicationLogDao().allNotTaken(),
            periods = db.bleedingPeriodDao().overlapping(first, last).sortedBy { it.id },
            amounts = db.bleedingAmountDao().inRange(first, last),
            notes = db.privateNoteDao().inRange(first, last),
            symptoms = db.symptomDayDao().inRange(first, last),
            common = db.commonSymptomDao().all(),
            preferences = db.commonSymptomDao().preferences(),
            threshold = db.endCheckDao().threshold() ?: 8,
            deferrals = db.endCheckDao().deferrals().sortedBy { it.periodId },
            sessions = sessions.sortedBy { it.id },
            focusTags = db.focusTagDao().all(),
            settings = db.settingsDao().current() ?: AppSettingsEntity(),
            cards = cards,
        ).withoutMissingTags()
    }

    /** 只写差异。绝不清库重建，未纳入本次导入的历史行原样保留。 */
    private suspend fun applyChanges(old: BackupSnapshot, target: BackupSnapshot) {
        val existingBoards = old.boards.mapTo(hashSetOf()) { it.id }
        for (row in target.boards) if (row.id !in existingBoards) db.boardDao().insert(row)
        val logs = db.medicationLogDao()
        val oldLogs = old.logs.associateBy { it.date }
        val oldMarks = old.notTaken.toHashSet()
        for (row in target.logs) {
            if (oldLogs[row.date] == row) continue
            logs.deleteNotTaken(row.boardId, row.date)
            logs.put(row)
        }
        for (row in target.notTaken) if (row !in oldMarks) logs.putNotTaken(row)

        val oldPeriods = old.periods.associateBy { it.id }
        val changed = hashSetOf<String>()
        for (row in target.periods) {
            if (oldPeriods[row.id] == row) continue
            db.bleedingPeriodDao().put(row)
            changed += row.id
        }
        val endChecks = db.endCheckDao()
        if (target.threshold != old.threshold) endChecks.putSettings(EndCheckSettingsEntity(0, target.threshold))
        val deferrals = old.deferrals.associate { it.periodId to it.nextDate }
        val retained = target.deferrals.mapTo(hashSetOf()) { it.periodId }
        for (id in deferrals.keys) if (id !in retained) endChecks.deleteDeferral(id)
        for (row in target.deferrals) {
            // 区间的 REPLACE 会触发 ON DELETE CASCADE，即使延期值未变也要恢复。
            if (row.periodId in changed || row.nextDate != deferrals[row.periodId]) endChecks.putDeferral(row)
        }
        val amounts = old.amounts.toHashSet()
        for (row in target.amounts) if (row !in amounts) db.bleedingAmountDao().put(row)
        val notes = old.notes.associate { it.date to it.body }
        for (row in target.notes) if (notes[row.date] != row.body) db.privateNoteDao().put(row)
        val symptoms = old.symptoms.toHashSet()
        for (row in target.symptoms) if (row !in symptoms) db.symptomDayDao().put(row)
        val common = old.common.mapTo(hashSetOf()) { it.date to it.symptom }
        val added = target.common.filter { (it.date to it.symptom) !in common }
        if (added.isNotEmpty()) db.commonSymptomDao().insertDay(added)
        if (old.preferences.isEmpty() && target.preferences.isNotEmpty()) {
            db.commonSymptomDao().putPreferences(target.preferences)
        }
        if (old.focusTags != target.focusTags) {
            // 先解除仅在磁盘上残留的失效引用，以免新导入的目录项把旧的无标签会话重新归类。
            val added = target.focusTags.mapTo(hashSetOf()) { it.id }
            old.focusTags.forEach { added.remove(it.id) }
            for (row in db.focusSessionDao().all()) {
                if (row.tagId != null && row.tagId in added) db.focusSessionDao().put(row.copy(tagId = null))
            }
            db.focusTagDao().replaceAll(target.focusTags)
        }
        val sessions = old.sessions.toHashSet()
        for (row in target.sessions) if (row !in sessions) db.focusSessionDao().put(row)
        if (target.settings != old.settings) db.settingsDao().put(target.settings)
    }

    private fun fail(reason: BackupRestoreFailure): Nothing = throw BackupRestoreException(reason)

    private suspend fun <T> guarded(block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: BackupRestoreException) {
        throw e
    } catch (_: IllegalArgumentException) {
        fail(BackupRestoreFailure.INVALID_CONTENT)
    } catch (_: Exception) {
        fail(BackupRestoreFailure.STORAGE)
    }
}

/** Room 部分实体未定义值相等，且同日起始的区间不保证返回顺序。按业务键比对完整内容。 */
private fun BackupSnapshot.sameContents(other: BackupSnapshot): Boolean =
    settings == other.settings && threshold == other.threshold && cards == other.cards &&
        boards.sameRows(other.boards) { it.id } &&
        logs.sameRows(other.logs) { it.id } &&
        notTaken.sameRows(other.notTaken) { it.date } &&
        periods.sameRows(other.periods) { it.id } &&
        amounts.sameRows(other.amounts) { it.date } &&
        symptoms.sameRows(other.symptoms) { it.date } &&
        sessions.sameRows(other.sessions) { it.id } &&
        focusTags.sameRows(other.focusTags) { it.id } &&
        notes.sameRows(other.notes, ::sameNote) { it.date } &&
        common.sameRows(other.common, ::sameSymptom) { it.date to it.symptom } &&
        preferences.sameRows(other.preferences, ::samePreference) { it.symptom } &&
        deferrals.sameRows(other.deferrals, ::sameDeferral) { it.periodId }

private fun sameNote(a: PrivateNoteEntity, b: PrivateNoteEntity) = a.date == b.date && a.body == b.body
private fun sameSymptom(a: CommonSymptomEntity, b: CommonSymptomEntity) = a.date == b.date && a.symptom == b.symptom
private fun samePreference(a: CommonSymptomPreferenceEntity, b: CommonSymptomPreferenceEntity) =
    a.symptom == b.symptom && a.position == b.position && a.visible == b.visible
private fun sameDeferral(a: EndCheckDeferralEntity, b: EndCheckDeferralEntity) =
    a.periodId == b.periodId && a.nextDate == b.nextDate

private inline fun <T : Any, K> List<T>.sameRows(
    other: List<T>,
    same: (T, T) -> Boolean = { a, b -> a == b },
    key: (T) -> K,
): Boolean {
    if (size != other.size) return false
    val remaining = associateByTo(hashMapOf(), key)
    for (row in other) if (!same(remaining.remove(key(row)) ?: return false, row)) return false
    return remaining.isEmpty()
}
