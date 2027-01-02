package com.pillbox.core.data.store

import com.pillbox.core.data.db.EndCheckDeferralEntity
import com.pillbox.core.data.db.EndCheckSettingsEntity
import com.pillbox.core.data.db.PillboxDatabase
import com.pillbox.core.model.period.PeriodRecords
import java.time.LocalDate

/** 经期快照的提示偏好和按区间保存的下次显示日期。由 RoomPeriodStore 在同一事务中写入。 */
interface EndCheckStore {
    suspend fun threshold(): Int
    suspend fun setThreshold(days: Int)
    suspend fun deferrals(): Map<String, LocalDate>
    suspend fun putDeferral(periodId: String, nextDate: LocalDate)
    suspend fun deleteDeferral(periodId: String)
}

class RoomEndCheckStore(private val db: PillboxDatabase) : EndCheckStore {
    override suspend fun threshold(): Int {
        val days = db.endCheckDao().threshold() ?: return PeriodRecords().endCheckThreshold
        // 只有空表才继承默认偏好，损坏值进入读取失败与重试流程。
        check(days in supportedDays)
        return days
    }

    override suspend fun setThreshold(days: Int) {
        require(days in supportedDays)
        db.endCheckDao().putSettings(EndCheckSettingsEntity(id = 0, threshold = days))
    }

    override suspend fun deferrals(): Map<String, LocalDate> =
        db.endCheckDao().deferrals().associate { it.periodId to it.nextDate }

    override suspend fun putDeferral(periodId: String, nextDate: LocalDate) {
        db.endCheckDao().putDeferral(EndCheckDeferralEntity(periodId, nextDate))
    }

    override suspend fun deleteDeferral(periodId: String) = db.endCheckDao().deleteDeferral(periodId)

    private companion object {
        val supportedDays = com.pillbox.core.model.period.END_CHECK_THRESHOLDS
    }
}
