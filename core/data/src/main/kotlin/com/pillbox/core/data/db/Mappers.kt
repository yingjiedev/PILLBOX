package com.pillbox.core.data.db

import com.pillbox.core.model.focus.FocusSession
import com.pillbox.core.model.medbox.MedicationLog
import com.pillbox.core.model.medbox.PillBoard
import com.pillbox.core.model.period.BleedingPeriod
import com.pillbox.core.model.period.SymptomDay

/**
 * 领域模型与表行之间的映射。
 *
 * 只做字段搬运，不补默认值、不派生状态；「未记录」等状态仍由业务模块从记录推导。
 */

internal fun BoardEntity.toDomain(): PillBoard = PillBoard(
    id = id,
    startDate = startDate,
    pillCount = pillCount,
    activeCount = activeCount,
    createdAt = createdAt,
    lastPlannedDate = lastPlannedDate,
)

internal fun PillBoard.toEntity(): BoardEntity = BoardEntity(
    id = id,
    startDate = startDate,
    pillCount = pillCount,
    activeCount = activeCount,
    createdAt = createdAt,
    lastPlannedDate = lastPlannedDate,
)

internal fun MedicationLogEntity.toDomain(): MedicationLog = MedicationLog(
    id = id,
    boardId = boardId,
    date = date,
    takenAt = takenAt,
    offsetMinutes = offsetMinutes,
)

internal fun MedicationLog.toEntity(): MedicationLogEntity = MedicationLogEntity(
    id = id,
    boardId = boardId,
    date = date,
    takenAt = takenAt,
    offsetMinutes = offsetMinutes,
)

internal fun BleedingPeriodEntity.toDomain(): BleedingPeriod = BleedingPeriod(
    id = id,
    startDate = startDate,
    endDate = endDate,
)

internal fun BleedingPeriod.toEntity(): BleedingPeriodEntity = BleedingPeriodEntity(
    id = id,
    startDate = startDate,
    endDate = endDate,
)

internal fun SymptomDayEntity.toDomain(): SymptomDay = SymptomDay(
    date = date,
    pain = pain,
    mood = mood,
    energy = energy,
    sleep = sleep,
)

internal fun SymptomDay.toEntity(): SymptomDayEntity = SymptomDayEntity(
    date = date,
    pain = pain,
    mood = mood,
    energy = energy,
    sleep = sleep,
)

internal fun FocusSessionEntity.toDomain(): FocusSession = FocusSession(
    id = id,
    date = date,
    startedAt = startedAt,
    offsetMinutes = offsetMinutes,
    endedAt = endedAt,
    activeSeconds = activeSeconds,
    status = status,
    paused = paused,
    targetSeconds = targetSeconds,
    bootCount = bootCount,
    deadlineNanos = deadlineNanos,
    manual = manual,
    tagId = tagId,
)

internal fun FocusSession.toEntity(): FocusSessionEntity = FocusSessionEntity(
    id = id,
    date = date,
    startedAt = startedAt,
    offsetMinutes = offsetMinutes,
    endedAt = endedAt,
    activeSeconds = activeSeconds,
    status = status,
    paused = paused,
    targetSeconds = targetSeconds,
    bootCount = bootCount,
    deadlineNanos = deadlineNanos,
    manual = manual,
    tagId = tagId,
)
