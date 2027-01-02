package com.pillbox.core.data.storage

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import com.pillbox.core.data.db.FocusTagDao
import com.pillbox.core.data.db.PillboxDatabase
import com.pillbox.core.data.db.PillboxMigrations
import com.pillbox.core.data.store.EndCheckStore
import com.pillbox.core.data.store.RoomBleedingAmountStore
import com.pillbox.core.data.store.RoomBleedingPeriodStore
import com.pillbox.core.data.store.RoomCommonSymptomStore
import com.pillbox.core.data.store.RoomEndCheckStore
import com.pillbox.core.data.store.RoomFocusSessionStore
import com.pillbox.core.data.store.RoomMedicationLogStore
import com.pillbox.core.data.store.RoomPillBoardStore
import com.pillbox.core.data.store.RoomPrivacySettingsStore
import com.pillbox.core.data.store.RoomPrivateNoteStore
import com.pillbox.core.data.store.RoomReminderSettingsStore
import com.pillbox.core.data.store.RoomSymptomDayStore
import com.pillbox.core.model.reminder.ReminderScheduler
import com.pillbox.core.model.store.BleedingAmountStore
import com.pillbox.core.model.store.BleedingPeriodStore
import com.pillbox.core.model.store.CommonSymptomStore
import com.pillbox.core.model.store.DataClearScope
import com.pillbox.core.model.store.FocusSessionStore
import com.pillbox.core.model.store.MedicationLogStore
import com.pillbox.core.model.store.PillBoardStore
import com.pillbox.core.model.store.PrivacySettingsStore
import com.pillbox.core.model.store.PrivateNoteStore
import com.pillbox.core.model.store.ReminderSettingsStore
import com.pillbox.core.model.store.SymptomDayStore

/**
 * 本机存储的组装入口。
 *
 * 生命周期与 Application 一致：进程内只创建一个实例，退出进程即释放。
 * 数据库文件位于应用内部存储，`allowBackup = false` 且备份规则全部排除，
 * 不随系统备份或设备迁移复制出去。
 */
class PillboxStorage private constructor(
    private val database: PillboxDatabase,
    /** 药板与当前板指针。 */
    val boards: PillBoardStore,
    /** 服药记录。 */
    val medicationLogs: MedicationLogStore,
    /** 出血区间。 */
    val bleedingPeriods: BleedingPeriodStore,
    /** 每日出血量。 */
    val bleedingAmounts: BleedingAmountStore,
    /** 按本地日期保存的私密备注。 */
    val privateNotes: PrivateNoteStore,
    /** 常用症状多选记录及显示偏好。 */
    val commonSymptoms: CommonSymptomStore,
    /** 结束日提示偏好和按区间保存的延期。 */
    val endChecks: EndCheckStore,
    /** 每日症状。 */
    val symptomDays: SymptomDayStore,
    /** 专注会话与运行中恢复。 */
    val focusSessions: FocusSessionStore,
    /** 提醒设置。 */
    val reminderSettings: ReminderSettingsStore,
    /** 隐私默认设置。 */
    val privacySettings: PrivacySettingsStore,
    /** 清除数据入口。 */
    val dataOwner: PillboxDataOwner,
) {

    val backups = com.pillbox.core.data.backup.RoomBackup(database)

    val focusTags: FocusTagDao = database.focusTagDao()

    /** 关闭数据库；仅测试或进程退出时调用。 */
    fun close() {
        database.close()
    }

    suspend fun clearCounts() = database.maintenanceDao().clearCounts()

    suspend fun writeSnapshot(block: suspend () -> Unit) = database.withTransaction { block() }

    suspend fun clearMedicationData() = database.maintenanceDao().clearMedicationData()

    /** 仅清空业务记录与设置，不取消通知也不回调模块；供已持有写队列的模块复用。 */
    suspend fun clearBusinessData() {
        RoomBusinessDataCleaner(database).clear(DataClearScope.ALL)
    }

    /**
     * 仅清空经期记录、常用症状的显示偏好和结束日提示设置。
     *
     * 与 [clearBusinessData] 分开：经期模块的写队列独立于其他模块，
     * 清除自己的数据时不应波及其他模块的记录。
     */
    suspend fun clearPeriodData() {
        database.maintenanceDao().clearPeriodData()
    }

    companion object {

        /**
         * 打开数据库并装配 Store。
         *
         * @param reminderScheduler 药盒通知调度，清除药盒或全部数据时才取消。
         * @param clearScope 平台按范围暂停并恢复提醒、通知及小组件更新。
         */
        fun create(
            context: Context,
            reminderScheduler: ReminderScheduler,
            clearScope: suspend (DataClearScope, suspend () -> Unit) -> Unit = { _, clear -> clear() },
        ): PillboxStorage {
            val database = Room.databaseBuilder(
                context.applicationContext,
                PillboxDatabase::class.java,
                PillboxDatabase.NAME,
            )
                .addMigrations(*PillboxMigrations.ALL)
                .addCallback(PillboxDatabase.SEED_FOCUS_TAGS)
                .build()

            return PillboxStorage(
                database = database,
                boards = RoomPillBoardStore(database),
                medicationLogs = RoomMedicationLogStore(database),
                bleedingPeriods = RoomBleedingPeriodStore(database),
                bleedingAmounts = RoomBleedingAmountStore(database),
                privateNotes = RoomPrivateNoteStore(database),
                commonSymptoms = RoomCommonSymptomStore(database),
                endChecks = RoomEndCheckStore(database),
                symptomDays = RoomSymptomDayStore(database),
                focusSessions = RoomFocusSessionStore(database),
                reminderSettings = RoomReminderSettingsStore(database),
                privacySettings = RoomPrivacySettingsStore(database),
                dataOwner = PillboxDataOwner(
                    cleaner = RoomBusinessDataCleaner(database),
                    reminderScheduler = reminderScheduler,
                    clearScope = clearScope,
                ),
            )
        }
    }
}

/** Room 实现的清除入口。 */
private class RoomBusinessDataCleaner(
    private val database: PillboxDatabase,
) : BusinessDataCleaner {

    override suspend fun clear(scope: DataClearScope) {
        val dao = database.maintenanceDao()
        when (scope) {
            DataClearScope.MEDBOX -> dao.clearMedicationData()
            DataClearScope.PERIOD -> dao.clearPeriodData()
            DataClearScope.FOCUS -> dao.clearFocusData()
            DataClearScope.ALL -> dao.clearAll()
        }
    }
}
