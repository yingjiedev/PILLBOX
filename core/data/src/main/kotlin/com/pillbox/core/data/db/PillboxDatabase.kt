package com.pillbox.core.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

internal const val INSERT_DEFAULT_FOCUS_TAGS =
    "INSERT INTO focus_tags (id, name) VALUES ('reading', '阅读'), ('study', '学习'), ('work', '工作')"

/**
 * 本机健康记录数据库。
 *
 * 迁移策略：
 * - schema 导出到 `core/data/schemas`，随代码提交；升级前用导出的旧 schema 编写迁移。
 * - 结构变更必须新增 [Migration] 并加入 [PillboxMigrations.ALL]，禁止破坏性回退；
 *   迁移失败时 Room 抛出异常、旧库保持原样，由上层提示用户重试或保留数据。
 * - 历史记录需要的字段新增时必须有默认值或缺省语义（见跨模块约定 §2.3）。
 */
@Database(
    entities = [
        BoardEntity::class,
        MedicationLogEntity::class,
        NotTakenMarkEntity::class,
        BleedingPeriodEntity::class,
        BleedingAmountEntity::class,
        PrivateNoteEntity::class,
        CommonSymptomEntity::class,
        CommonSymptomPreferenceEntity::class,
        EndCheckSettingsEntity::class,
        EndCheckDeferralEntity::class,
        SymptomDayEntity::class,
        FocusSessionEntity::class,
        FocusTagEntity::class,
        AppSettingsEntity::class,
    ],
    version = PillboxDatabase.VERSION,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class PillboxDatabase : RoomDatabase() {

    abstract fun boardDao(): BoardDao

    abstract fun medicationLogDao(): MedicationLogDao

    abstract fun bleedingPeriodDao(): BleedingPeriodDao

    abstract fun bleedingAmountDao(): BleedingAmountDao

    abstract fun privateNoteDao(): PrivateNoteDao

    abstract fun commonSymptomDao(): CommonSymptomDao

    abstract fun endCheckDao(): EndCheckDao

    abstract fun symptomDayDao(): SymptomDayDao

    abstract fun focusSessionDao(): FocusSessionDao

    abstract fun focusTagDao(): FocusTagDao

    abstract fun settingsDao(): SettingsDao

    abstract fun maintenanceDao(): MaintenanceDao

    companion object {
        /** 当前 schema 版本。 */
        const val VERSION: Int = 11

        /** 数据库文件名，位于应用内部存储。 */
        const val NAME: String = "pillbox.db"

        /** 仅首次建库写入。再次打开空目录仍为空，尊重用户删除全部标签的选择。 */
        val SEED_FOCUS_TAGS: RoomDatabase.Callback = object : RoomDatabase.Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(INSERT_DEFAULT_FOCUS_TAGS)
            }
        }
    }
}

/**
 * 迁移注册表。
 *
 * 版本 1 为首个结构。后续按 `MIGRATION_1_2`、`MIGRATION_2_3` 命名并追加到 [ALL]。
 */
object PillboxMigrations {

    /**
     * 1 → 2：专注会话增加目标时长。
     *
     * 历史会话没有目标，保留为 `NULL`，按自由计时展示；
     * 不重写 `activeSeconds` 或 `endedAt`，结算口径不变。
     */
    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE focus_sessions ADD COLUMN target_seconds INTEGER")
        }
    }

    /** 旧行无可靠单调时钟基准，从已保存的进度恢复。 */
    val MIGRATION_2_3: Migration = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE focus_sessions ADD COLUMN boot_count INTEGER")
            db.execSQL("ALTER TABLE focus_sessions ADD COLUMN deadline_nanos INTEGER")
        }
    }

    /**
     * 旧药板截止日为 NULL，仍覆盖整板。仅新增日期列，不改容量、历史归属和实际时点。
     * v3 无法表达提前结束，降级会重新启用已撤销的日期。保留原库，仅回退到兼容 v4 的构建。
     */
    val MIGRATION_3_4: Migration = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE boards ADD COLUMN last_planned_date TEXT")
        }
    }

    /** 旧库没有主动确认的未服用日期。保留原库，不将空白日回填为未服用，也不降级至 v4。 */
    val MIGRATION_4_5: Migration = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """CREATE TABLE not_taken_marks (
                    board_id TEXT NOT NULL,
                    date TEXT NOT NULL,
                    PRIMARY KEY(board_id, date),
                    FOREIGN KEY(board_id) REFERENCES boards(id) ON UPDATE NO ACTION ON DELETE RESTRICT
                )""",
            )
        }
    }

    /** 旧库没有出血量，不根据区间或症状推断。升级后保留原库，仅回退到兼容 v6 的构建。 */
    val MIGRATION_5_6: Migration = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE bleeding_amounts (date TEXT NOT NULL PRIMARY KEY, amount TEXT NOT NULL)")
        }
    }

    /** 历史日期均无备注，不从其他记录生成正文。保留原库，仅回退到兼容 v7 的构建。 */
    val MIGRATION_6_7: Migration = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE private_notes (date TEXT NOT NULL PRIMARY KEY, body TEXT NOT NULL)")
        }
    }

    /** 旧库不从快记或备注推断症状。空偏好表使用默认排序与可见项，仅回退到兼容 v8 的构建。 */
    val MIGRATION_7_8: Migration = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """CREATE TABLE common_symptoms (
                    date TEXT NOT NULL,
                    symptom TEXT NOT NULL,
                    PRIMARY KEY(date, symptom)
                )""",
            )
            db.execSQL(
                """CREATE TABLE common_symptom_preferences (
                    symptom TEXT NOT NULL PRIMARY KEY,
                    position INTEGER NOT NULL,
                    visible INTEGER NOT NULL
                )""",
            )
        }
    }

    /** 不补写结束日或延期。空表使用默认提示天数，保留原库，仅回退到兼容 v9 的构建。 */
    val MIGRATION_8_9: Migration = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE end_check_settings (id INTEGER NOT NULL PRIMARY KEY, threshold INTEGER NOT NULL)")
            db.execSQL(
                """CREATE TABLE end_check_deferrals (
                    period_id TEXT NOT NULL PRIMARY KEY,
                    next_date TEXT NOT NULL,
                    FOREIGN KEY(period_id) REFERENCES bleeding_periods(id) ON UPDATE NO ACTION ON DELETE CASCADE
                )""",
            )
        }
    }

    /**
     * 旧版只有计时会话，保留原始日期、起止时点及运行状态。v9 无法区分补记与计时，
     * 降级会把补记的提交时点当成专注开始时间。保留原库，仅回退到兼容 v10 的构建。
     */
    val MIGRATION_9_10: Migration = object : Migration(9, 10) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE focus_sessions ADD COLUMN manual INTEGER NOT NULL DEFAULT 0")
        }
    }

    /**
     * 旧记录没有标签，保留原有计时和补记数据。升级失败可在原库上重试。
     * v10 无法读取升级后的库，需保留原库并使用兼容 v11 的构建回退。
     */
    val MIGRATION_10_11: Migration = object : Migration(10, 11) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE focus_sessions ADD COLUMN tag_id TEXT")
            db.execSQL("CREATE TABLE focus_tags (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL)")
            db.execSQL(INSERT_DEFAULT_FOCUS_TAGS)
        }
    }

    /** 全部迁移，按起始版本升序。 */
    val ALL: Array<Migration> = arrayOf(
        MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8,
        MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11,
    )
}
