package com.pillbox.core.data.backup

import com.pillbox.core.data.db.BleedingPeriodEntity
import com.pillbox.core.data.db.BoardEntity
import com.pillbox.core.data.db.FocusSessionEntity
import com.pillbox.core.data.db.FocusTagEntity
import com.pillbox.core.data.db.MedicationLogEntity
import com.pillbox.core.data.db.NotTakenMarkEntity
import com.pillbox.core.data.db.SymptomDayEntity
import com.pillbox.core.model.focus.FocusStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.TreeMap
import java.util.UUID

/** 备份中可逐条处理的记录数与归属日范围。无记录时首尾日期均为空。 */
data class BackupRange(val count: Int, val first: LocalDate?, val last: LocalDate?)

data class BackupConflict(
    val id: String,
    val date: LocalDate,
    val field: String,
    val localValue: String,
    val backupValue: String,
) {
    override fun toString(): String = "BackupConflict(…)"
}

/** 默认保留本机。选用备份的冲突计为替换，同时从 skippedCount 扣除。 */
data class BackupPreview(
    val medication: BackupRange,
    val period: BackupRange,
    val focus: BackupRange,
    val conflicts: List<BackupConflict>,
    val medicationWarning: String?,
    val addedCount: Int,
    val skippedCount: Int,
    /** 目录项不属于按日期统计的专注记录。 */
    val addedFocusTags: Int = 0,
) {
    override fun toString(): String = "BackupPreview(…)"
}

internal fun planBackup(local: BackupSnapshot, backup: BackupSnapshot, useBackup: Set<String>) =
    BackupMerge(local.withoutMissingTags(), backup.withoutMissingTags(), useBackup).plan()

fun previewBackup(local: BackupSnapshot, backup: BackupSnapshot): BackupPreview =
    planBackup(local, backup, emptySet()).first

/**
 * 对同一对快照重放预览规则。只处理当前仍存在且被明确选中的冲突，重复导入不增加记录。
 * 调用方须在写入事务内复核本机快照与预览一致，运行中的专注由计时模块单独持有。
 */
fun mergeBackup(
    local: BackupSnapshot,
    backup: BackupSnapshot,
    useBackup: Set<String> = emptySet(),
): BackupSnapshot = planBackup(local, backup, useBackup).second

private class BackupMerge(
    private val local: BackupSnapshot,
    private val backup: BackupSnapshot,
    private val useBackup: Set<String>,
) {
    private var added = 0
    private val conflicts = mutableListOf<BackupConflict>()

    fun plan(): Pair<BackupPreview, BackupSnapshot> {
        BackupCodec.validate(local)
        BackupCodec.validate(backup)
        val medication = RangeCounter().apply {
            backup.boards.forEach { add(it.startDate, it.effectiveEnd()) }
            backup.logs.forEach { add(it.date) }
            backup.notTaken.forEach { add(it.date) }
        }.range()
        val period = RangeCounter().apply {
            backup.periods.forEach { add(it.startDate, it.endDate ?: it.startDate) }
            backup.amounts.forEach { add(it.date) }
            backup.notes.forEach { add(it.date) }
            backup.common.forEach { add(it.date) }
            for (day in backup.symptoms) {
                if (day.pain != null) add(day.date)
                if (day.mood != null) add(day.date)
                if (day.energy != null) add(day.date)
                if (day.sleep != null) add(day.date)
            }
        }.range()
        val focus = RangeCounter().apply { backup.sessions.forEach { add(it.date) } }.range()

        val warning = medicationWarning()
        val result = combine(if (warning == null) mergeMedication() else local)
        // 两份有效备份叠加后仍可能超过容量。任何校验失败都不能提交部分结果。
        BackupCodec.validate(result)
        return BackupPreview(
            medication = medication,
            period = period,
            focus = focus,
            conflicts = conflicts.sortedWith(compareBy({ it.date }, { it.id })),
            medicationWarning = warning,
            addedCount = added,
            skippedCount = medication.count + period.count + focus.count - added,
            addedFocusTags = result.focusTags.size - local.focusTags.size,
        ) to result
    }

    private fun combine(medication: BackupSnapshot): BackupSnapshot {
        // 即使尚未记录，用户主动设置过的提醒、显示顺序和提示偏好也优先保留。
        // 新库已有默认标签，仍应允许首次迁移提醒和卡片设置。
        val pristine = local.copy(focusTags = emptyList()) == BackupSnapshot()
        val tags = mergeFocusTags(local.focusTags, backup.focusTags)
        val periods = mergeRows(
            local.periods, backup.periods, { it.id }, { it.startDate }, "period", "出血区间",
        ) { it.description() }
        val threshold = if (pristine) backup.threshold else local.threshold
        val originals = local.periods.associateBy { it.id }
        val existing = local.deferrals.associateBy { it.periodId }
        val incoming = backup.deferrals.associateBy { it.periodId }
        val deferrals = periods.mapNotNull { row ->
            // 关闭、改期或删除区间不能留下指向旧区间的延期。沿用本机偏好时不套用另一阈值的延期。
            when {
                row.endDate != null || threshold == 0 -> null
                originals[row.id] == row -> existing[row.id]
                threshold == backup.threshold -> incoming[row.id]
                else -> null
            }
        }

        val common = local.common.associateByTo(linkedMapOf()) { it.date to it.symptom }
        for (entry in backup.common) {
            if (common.putIfAbsent(entry.date to entry.symptom, entry) == null) added++
        }
        return medication.copy(
            periods = periods,
            amounts = mergeRows(
                local.amounts, backup.amounts, { it.date }, { it.date }, "amount", "出血量",
            ) { it.amount.label },
            notes = mergeRows(
                local.notes, backup.notes, { it.date }, { it.date }, "note", "私密备注",
                same = { a, b -> a.body == b.body },
            ) { "内容已隐藏" },
            symptoms = mergeSymptoms(),
            common = common.values.toList(),
            preferences = if (pristine) backup.preferences else local.preferences,
            threshold = threshold,
            deferrals = deferrals,
            sessions = mergeSessions(tags.incomingIds),
            focusTags = tags.directory,
            settings = (if (pristine) backup.settings else local.settings).copy(
                // 药板指针随药盒内容迁移。锁屏详情始终遵从本机选择。
                currentBoardId = medication.settings.currentBoardId,
                showReminderDetails = local.settings.showReminderDetails,
            ),
            cards = if (pristine) backup.cards else local.cards,
        )
    }

    private fun mergeSessions(incomingIds: Map<String, String>): List<FocusSessionEntity> {
        val result = local.sessions.associateByTo(linkedMapOf()) { it.id }
        for (row in backup.sessions) {
            val old = result[row.id]
            // V1/V2 没有标签信息。仅恢复日期或时长也不能抹掉本机已设置的标签。
            val tag = if (backup.focusTags.isEmpty()) old?.tagId else row.tagId?.let { incomingIds.getValue(it) }
            val incoming = row.copy(tagId = tag)
            val field = if (old != null && old.tagId != tag) "专注记录（标签不同）" else "专注记录"
            result[row.id] = pick("focus:${row.id}", row.date, field, old, incoming, same = { a, b ->
                // 同一补记仅提交时点或设备偏移不同，保留本机元数据。
                if (a.manual && b.manual) {
                    a.date == b.date && a.activeSeconds == b.activeSeconds && a.tagId == b.tagId
                } else a == b
            }) { it.description() }
        }
        return result.values.toList()
    }

    private fun <T : Any, K> mergeRows(
        localRows: List<T>,
        backupRows: List<T>,
        key: (T) -> K,
        date: (T) -> LocalDate,
        group: String,
        field: String,
        same: (T, T) -> Boolean = { a, b -> a == b },
        describe: (T) -> String,
    ): List<T> {
        val result = localRows.associateByTo(linkedMapOf(), key)
        for (row in backupRows) {
            val id = key(row)
            val old = result[id]
            result[id] = pick("$group:$id", date(row), field, old, row, same, describe)
        }
        return result.values.toList()
    }

    private fun <T : Any> pick(
        id: String,
        date: LocalDate,
        field: String,
        old: T?,
        incoming: T,
        same: (T, T) -> Boolean = { a, b -> a == b },
        describe: (T) -> String,
    ): T {
        if (old == null) {
            added++
            return incoming
        }
        if (same(old, incoming)) return old
        conflicts += BackupConflict(id, date, field, describe(old), describe(incoming))
        return if (id in useBackup) incoming else old
    }

    private fun mergeSymptoms(): List<SymptomDayEntity> {
        val days = local.symptoms.associateByTo(linkedMapOf()) { it.date }
        for (day in backup.symptoms) {
            val date = day.date
            val old = days[date]
            // 未填写不代表删除。同一日的四项可分别选择，不互相覆盖。
            days[date] = SymptomDayEntity(
                date,
                day.pain?.let { pick("pain:$date", date, "痛经", old?.pain, it) { v -> v.label } } ?: old?.pain,
                day.mood?.let { pick("mood:$date", date, "情绪", old?.mood, it) { v -> v.label } } ?: old?.mood,
                day.energy?.let { pick("energy:$date", date, "精力", old?.energy, it) { v -> v.label } } ?: old?.energy,
                day.sleep?.let { pick("sleep:$date", date, "睡眠", old?.sleep, it) { v -> v.label } } ?: old?.sleep,
            )
        }
        return days.values.toList()
    }

    /** 只补历史和同一计划日的记录，不用导入动作开启接续、改板或推进当前板。 */
    private fun medicationWarning(): String? {
        if (local.boards.isEmpty() || backup.boards.isEmpty()) return null
        val boards = local.boards.associateBy { it.id }
        val current = boards.getValue(requireNotNull(local.settings.currentBoardId))
        val future = local.boards.singleOrNull { it.startDate > current.startDate }
        val history = mutableListOf<BoardEntity>()
        for (row in backup.boards) {
            val old = boards[row.id]
            if (old != null) {
                if (old != row.copy(createdAt = old.createdAt)) {
                    return "同一药板的计划日期或规格不同。本次保留本机药盒，跳过备份中的全部药板和服药记录。"
                }
            } else {
                if (row.startDate > current.startDate) {
                    return "备份含本机当前板之后的新药板。为保留当前排期，本次跳过备份中的全部药盒数据。"
                }
                history += row
            }
        }
        val combined = (local.boards + history).sortedBy { it.startDate }
        for (i in 1 until combined.size) {
            if (combined[i].startDate <= combined[i - 1].effectiveEnd()) {
                return "药板计划日期重叠。本次保留本机药盒，跳过备份中的全部药板和服药记录。"
            }
        }
        if (future != null && (backup.logs.any { it.boardId == future.id } || backup.notTaken.any { it.boardId == future.id })) {
            return "备份中的记录属于本机尚未启用的药板。为保留当前排期，本次跳过备份中的全部药盒数据。"
        }
        val logs = local.logs.associateBy { it.id }
        for (row in backup.logs) {
            val old = logs[row.id] ?: continue
            if (old.date != row.date || old.boardId != row.boardId) {
                return "同一服药记录的归属不同。本次保留本机药盒，跳过备份中的全部药板和服药记录。"
            }
        }
        return null
    }

    private fun mergeMedication(): BackupSnapshot {
        val boards = local.boards.associateByTo(linkedMapOf()) { it.id }
        for (board in backup.boards) if (boards.putIfAbsent(board.id, board) == null) added++
        // 前置校验保证每日只属于一个药板。同日两种状态互斥，不能分别导入两张表。
        val records = local.medicationDays()
        for ((date, day) in backup.medicationDays()) {
            records[date] = pick("pill:$date", date, "服药记录", records[date], day,
                same = { a, b -> a.taken?.takenAt == b.taken?.takenAt && a.taken?.offsetMinutes == b.taken?.offsetMinutes },
            ) { it.description() }
        }
        return local.copy(
            boards = boards.values.toList(),
            logs = records.values.mapNotNull { it.taken },
            notTaken = records.values.mapNotNull { it.mark },
            settings = local.settings.copy(currentBoardId = local.settings.currentBoardId ?: backup.settings.currentBoardId),
        )
    }
}

private class MergedTags(val directory: List<FocusTagEntity>, val incomingIds: Map<String, String>)

/** 名称为用户可见的唯一键。复用同名项，保留本地目录，只为传入的同标识异名项分配新标识。 */
private fun mergeFocusTags(local: List<FocusTagEntity>, incoming: List<FocusTagEntity>): MergedTags {
    val directory = local.associateByTo(linkedMapOf()) { it.id }
    val names = TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER)
    local.forEach { names[it.name] = it.id }
    val reserved = incoming.mapTo(hashSetOf()) { it.id }
    val ids = hashMapOf<String, String>()
    for (tag in incoming.sortedBy { it.id }) {
        val reused = names[tag.name]
        if (reused != null) {
            ids[tag.id] = reused
            continue
        }
        var id = tag.id
        var attempt = 0
        if (id in directory) {
            // 预览与提交稳定，不把私人名称编码到新标识中。避开其他待导入标签的原标识。
            do {
                val key = "pillbox:focus-tag:${tag.id}:${attempt++}"
                id = UUID.nameUUIDFromBytes(key.encodeToByteArray()).toString()
            } while (id in reserved || id in directory)
        }
        directory[id] = tag.copy(id = id)
        names[tag.name] = id
        ids[tag.id] = id
    }
    return MergedTags(directory.values.toList(), ids)
}

private class MedicationDay(val taken: MedicationLogEntity?, val mark: NotTakenMarkEntity?) {
    fun description(): String = taken?.let { "已服用 · " + it.takenAt.atSavedOffset(it.offsetMinutes) } ?: "未服用"
}

private fun BackupSnapshot.medicationDays(): MutableMap<LocalDate, MedicationDay> {
    val days = linkedMapOf<LocalDate, MedicationDay>()
    for (log in logs) days[log.date] = MedicationDay(log, null)
    for (mark in notTaken) days[mark.date] = MedicationDay(null, mark)
    return days
}

private fun BoardEntity.effectiveEnd() = lastPlannedDate ?: startDate.plusDays(pillCount - 1L)

private fun BleedingPeriodEntity.description() = endDate?.let { "$startDate 至 $it" } ?: "$startDate 开始，进行中"

private fun Instant.atSavedOffset(minutes: Int): String =
    atOffset(ZoneOffset.ofTotalSeconds(minutes * 60)).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME).replace('T', ' ')

private fun FocusSessionEntity.description(): String {
    val label = if (tagId == null) "" else " · 已设标签"
    if (manual) return "手动补记 · $date · ${activeSeconds / 60} 分钟$label"
    val statusLabel = if (status == FocusStatus.COMPLETED) "已完成" else "已取消"
    val goal = targetSeconds?.let { "目标 ${it.duration()}" } ?: "自由计时"
    val start = startedAt.atSavedOffset(offsetMinutes)
    val end = requireNotNull(endedAt).atSavedOffset(offsetMinutes)
    return "$statusLabel · ${activeSeconds.duration()} · $goal$label\n$start 至 $end"
}

private fun Int.duration(): String = "${this / 60}分${this % 60}秒"

private class RangeCounter {
    private var count = 0
    private var first: LocalDate? = null
    private var last: LocalDate? = null

    fun add(start: LocalDate, end: LocalDate = start) {
        count++
        first = first?.let { minOf(it, start) } ?: start
        last = last?.let { maxOf(it, end) } ?: end
    }

    fun range() = BackupRange(count, first, last)
}
