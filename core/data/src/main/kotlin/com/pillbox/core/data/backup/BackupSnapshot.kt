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

/** 仅在内存中交换数据。诊断字符串不得包含内容、日期、标识符或记录数量。 */
data class BackupSnapshot(
    val boards: List<BoardEntity> = emptyList(),
    val logs: List<MedicationLogEntity> = emptyList(),
    val notTaken: List<NotTakenMarkEntity> = emptyList(),
    val periods: List<BleedingPeriodEntity> = emptyList(),
    val amounts: List<BleedingAmountEntity> = emptyList(),
    val notes: List<PrivateNoteEntity> = emptyList(),
    val symptoms: List<SymptomDayEntity> = emptyList(),
    val common: List<CommonSymptomEntity> = emptyList(),
    val preferences: List<CommonSymptomPreferenceEntity> = emptyList(),
    val threshold: Int = 8,
    val deferrals: List<EndCheckDeferralEntity> = emptyList(),
    val sessions: List<FocusSessionEntity> = emptyList(),
    val settings: AppSettingsEntity = AppSettingsEntity(),
    val cards: String? = null,
    val focusTags: List<FocusTagEntity> = emptyList(),
) {
    override fun toString(): String = "BackupSnapshot([redacted])"
}

/** 已删除的标签不能随旧会话跨设备复活，也不能碰巧匹配到目标设备上的同一标识。 */
internal fun BackupSnapshot.withoutMissingTags(): BackupSnapshot {
    if (sessions.none { it.tagId != null }) return this
    val ids = focusTags.mapTo(hashSetOf()) { it.id }
    return copy(sessions = sessions.map { row ->
        if (row.tagId == null || row.tagId in ids) row else row.copy(tagId = null)
    })
}
