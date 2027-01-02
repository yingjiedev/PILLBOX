package com.pillbox.core.data.backup

import com.pillbox.core.data.db.AppSettingsEntity
import com.pillbox.core.data.db.toDomain
import com.pillbox.core.model.focus.FocusStatus
import com.pillbox.core.model.focus.FocusTag
import com.pillbox.core.model.focus.MANUAL_FOCUS_MINUTES
import com.pillbox.core.model.medbox.PillBoard
import com.pillbox.core.model.period.CommonSymptom
import com.pillbox.core.model.period.END_CHECK_THRESHOLDS
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.TreeSet
import java.util.UUID

/** 长度、日期、字符及枚举值已在编解码时验证。这里检查表间关系和产品状态。 */
internal fun BackupSnapshot.validateRelations() {
    require(settings.id == AppSettingsEntity.SINGLETON_ID)
    require(!settings.reminderEnabled || settings.reminderTime != null)
    if (!cards.isNullOrEmpty()) {
        val names = cards.split(',')
        requireUnique(names) { it }
        require(names.all { it == "MEDBOX" || it == "PERIOD" || it == "FOCUS" })
    }
    validateBoards()
    validatePeriods()
    validateFocusTags()
    requireUnique(sessions) { it.id }
    for (session in sessions) {
        require(!session.paused && session.bootCount == null && session.deadlineNanos == null)
        require(session.offsetMinutes in -1080..1080)
        if (session.manual) {
            // startedAt 只记录提交时点。跨时区或后续更正归属日时，不以提交日期改写用户选日。
            require(session.status == FocusStatus.COMPLETED && session.endedAt == null)
            require(session.targetSeconds == null)
            require(session.activeSeconds % 60 == 0 && session.activeSeconds / 60 in MANUAL_FOCUS_MINUTES)
            continue
        }
        require(session.status == FocusStatus.COMPLETED || session.status == FocusStatus.CANCELLED)
        require(session.endedAt != null && session.activeSeconds >= 0)
        require(session.targetSeconds == null || session.targetSeconds > 0)
        val offset = ZoneOffset.ofTotalSeconds(session.offsetMinutes * 60)
        require(session.startedAt.atOffset(offset).toLocalDate() == session.date)
        // 用户可更正时长，墙钟也可回拨。不能以目标秒数或起止差重算实际累计秒数。
    }
}

private fun BackupSnapshot.validateFocusTags() {
    requireUnique(focusTags) { it.id }
    // 对每项复用输入规则，同名检查集中处理，避免大目录逐项扫描所有前序名称。
    val names = TreeSet(String.CASE_INSENSITIVE_ORDER)
    for (tag in focusTags) {
        require(tag.id == "reading" || tag.id == "study" || tag.id == "work" ||
            UUID.fromString(tag.id).toString() == tag.id)
        require(tag.name == tag.name.trim() && FocusTag.validationError(tag.name, emptyList()) == null)
        require(names.add(tag.name))
    }
}

private fun BackupSnapshot.validateBoards() {
    val byId = HashMap<String, PillBoard>()
    val ordered = boards.sortedBy { it.startDate }
    var previous: PillBoard? = null
    for (row in ordered) {
        require(row.pillCount == PillBoard.DEFAULT_PILL_COUNT && row.activeCount == PillBoard.DEFAULT_ACTIVE_COUNT)
        val board = row.toDomain()
        require(board.endDate.year in 1..9999)
        require(previous == null || previous.endDate < board.startDate)
        require(byId.put(board.id, board) == null)
        previous = board
    }
    val pointer = settings.currentBoardId
    require((pointer == null) == boards.isEmpty())
    var successorId: String? = null
    if (pointer != null) {
        val current = requireNotNull(byId[pointer])
        val last = ordered.last()
        if (last.id != pointer) {
            // 连续接续只允许一块紧邻且无记录的后继板，不能把历史板误作待生效板。
            require(ordered[ordered.lastIndex - 1].id == pointer)
            require(current.lastPlannedDate == null && last.lastPlannedDate == null)
            require(last.startDate == current.endDate.plusDays(1))
            successorId = last.id
        }
    }
    val recorded = HashSet<LocalDate>()
    fun checkDay(boardId: String, date: LocalDate) {
        require(boardId != successorId && byId[boardId]?.indexOf(date) != null)
        require(recorded.add(date))
    }
    requireUnique(logs) { it.id }
    for (log in logs) {
        // 补记日期与实际服药日可以不同。
        require(log.offsetMinutes in -1080..1080)
        checkDay(log.boardId, log.date)
    }
    for (mark in notTaken) checkDay(mark.boardId, mark.date)
}

private fun BackupSnapshot.validatePeriods() {
    val byId = periods.associateBy { it.id }
    require(byId.size == periods.size)
    for (period in periods) require(period.endDate == null || period.endDate >= period.startDate)
    require(threshold in END_CHECK_THRESHOLDS && (threshold != 0 || deferrals.isEmpty()))
    requireUnique(deferrals) { it.periodId }
    for (deferral in deferrals) {
        val period = requireNotNull(byId[deferral.periodId])
        require(period.endDate == null && deferral.nextDate > period.startDate)
    }
    // 量值可以在区间删除时单独保留。备注、快记和常用症状也独立于区间。
    requireUnique(amounts) { it.date }
    requireUnique(notes) { it.date }
    require(notes.all { it.body.isNotBlank() })
    requireUnique(symptoms) { it.date }
    require(symptoms.none { it.toDomain().isEmpty })
    val known = CommonSymptom.entries.mapTo(mutableSetOf()) { it.name }
    requireUnique(common) { it.date to it.symptom }
    require(common.all { it.symptom in known })
    if (preferences.isNotEmpty()) {
        require(preferences.size == known.size)
        requireUnique(preferences) { it.symptom }
        requireUnique(preferences) { it.position }
        require(preferences.all { it.symptom in known && it.position in preferences.indices })
    }
}

private inline fun <T, K> requireUnique(rows: List<T>, key: (T) -> K) {
    val seen = HashSet<K>()
    for (row in rows) require(seen.add(key(row)))
}
