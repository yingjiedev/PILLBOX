package com.pillbox.core.data

import androidx.room.migration.Migration
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pillbox.core.data.db.PillboxDatabase
import com.pillbox.core.data.db.PillboxMigrations
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 校验导出的 schema 与迁移结果。
 *
 * 导出文件在 `core/data/schemas/`，随代码提交；
 * 升级时以旧版本 schema 编写迁移，并用 helper 跑 `runMigrationsAndValidate`。
 */
@RunWith(AndroidJUnit4::class)
class PillboxSchemaTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        PillboxDatabase::class.java,
    )

    @Test
    fun exportedSchemaMatchesVersion2() {
        helper.createDatabase(TEST_DB, 1).close()
        helper.runMigrationsAndValidate(TEST_DB, 2, true, *PillboxMigrations.ALL).close()
    }

    @Test
    fun migrationKeepsExistingFocusSessions() {
        val v1 = helper.createDatabase(TEST_DB, 1)
        v1.execSQL(
            """
            INSERT INTO focus_sessions
                (id, date, started_at, offset_minutes, ended_at, active_seconds, status, paused)
            VALUES
                ('f_old', '2026-12-07', 1765000000000, 480, 1765000600000, 600, 'COMPLETED', 0)
            """.trimIndent(),
        )
        v1.close()

        val v2 = helper.runMigrationsAndValidate(TEST_DB, 2, true, *PillboxMigrations.ALL)
        v2.query(
            "SELECT target_seconds, active_seconds, status FROM focus_sessions WHERE id = 'f_old'",
        ).use { cursor ->
            assertTrue("旧会话应保留", cursor.moveToFirst())
            assertTrue("历史会话没有目标时长", cursor.isNull(0))
            assertEquals(600, cursor.getInt(1))
            assertEquals("COMPLETED", cursor.getString(2))
        }
        v2.close()
    }

    @Test
    fun migrationCanRetryAfterInterruption() {
        val v1 = helper.createDatabase(TEST_DB, 1)
        v1.execSQL(
            """
            INSERT INTO focus_sessions
                (id, date, started_at, offset_minutes, ended_at, active_seconds, status, paused)
            VALUES
                ('f_old', '2026-12-07', 1765000000000, 480, 1765000600000, 600, 'COMPLETED', 0)
            """.trimIndent(),
        )
        v1.close()

        // 模拟升级途中断电：迁移抛异常，数据库应保持可重试状态。
        val interrupted = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                throw IllegalStateException("模拟迁移中断")
            }
        }
        val failed = runCatching {
            helper.runMigrationsAndValidate(TEST_DB, 2, true, interrupted)
        }
        assertTrue("中断的迁移应失败", failed.isFailure)

        val v2 = helper.runMigrationsAndValidate(TEST_DB, 2, true, *PillboxMigrations.ALL)
        v2.query(
            "SELECT target_seconds, active_seconds FROM focus_sessions WHERE id = 'f_old'",
        ).use { cursor ->
            assertTrue("重试后旧会话应保留", cursor.moveToFirst())
            assertTrue("历史会话没有目标时长", cursor.isNull(0))
            assertEquals(600, cursor.getInt(1))
        }
        v2.close()
    }

    @Test
    fun interruptedDeadlineMigrationPreservesRunningSessionOnRetry() {
        helper.createDatabase(TEST_DB, 2).use {
            it.execSQL(
                """INSERT INTO focus_sessions
                   (id, date, started_at, offset_minutes, active_seconds, status, paused, target_seconds)
                   VALUES ('running', '2026-12-07', 1765000000000, 480, 17, 'RUNNING', 0, 60)""",
            )
        }
        val interrupted = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE focus_sessions ADD COLUMN boot_count INTEGER")
                error("模拟中断")
            }
        }
        assertTrue(runCatching { helper.runMigrationsAndValidate(TEST_DB, 3, true, interrupted) }.isFailure)
        helper.runMigrationsAndValidate(TEST_DB, 3, true, *PillboxMigrations.ALL).use { db ->
            db.query("SELECT active_seconds, target_seconds, boot_count, deadline_nanos FROM focus_sessions").use {
                assertTrue(it.moveToFirst())
                assertEquals(17, it.getInt(0))
                assertEquals(60, it.getInt(1))
                assertTrue(it.isNull(2) && it.isNull(3))
            }
        }
    }

    @Test
    fun directV1ToV3PreservesAllDomainsAndNewColumnsAreNull() {
        verifyAllDomainsMigration(1)
    }

    @Test
    fun v2ToV3PreservesAllDomainsIncludingSavedCountdownTarget() {
        verifyAllDomainsMigration(2)
    }

    @Test
    fun everyOldVersionKeepsAllRecordsAndDefaultsToFullBoard() {
        for (from in 1..3) verifyAllDomainsMigration(from, to = 4)
    }

    @Test
    fun v1ThroughV4KeepAllDomainsWithoutInferringNotTakenDates() {
        for (from in 1..4) verifyAllDomainsMigration(from, to = 5)
    }

    @Test
    fun v1ThroughV5KeepAllDomainsWithoutInferringBleedingAmounts() {
        for (from in 1..5) verifyAllDomainsMigration(from, to = 6)
    }

    @Test
    fun v1ThroughV6KeepAllDomainsAndStartWithoutNotes() {
        for (from in 1..6) verifyAllDomainsMigration(from, to = 7)
    }

    @Test
    fun v1ThroughV7KeepAllDomainsWithoutInventingCommonSymptomsOrPreferences() {
        for (from in 1..7) verifyAllDomainsMigration(from, to = 8)
    }

    @Test
    fun v1ThroughV8KeepAllDomainsWithoutClosingPeriodsOrInventingDeferrals() {
        for (from in 1..8) verifyAllDomainsMigration(from, to = 9)
    }

    @Test
    fun v1ThroughV9KeepAllDomainsAndDoNotRelabelTimersAsManual() {
        for (from in 1..9) verifyAllDomainsMigration(from, to = 10)
    }

    @Test
    fun v1ThroughV10PreserveAllDomainsAndDoNotInventTags() {
        for (from in 1..10) verifyAllDomainsMigration(from, to = 11)
    }

    @Test
    fun interruptedTagMigrationRollsBackAndKeepsManualAndRunningSessionsOnRetry() {
        val original = helper.createDatabase(TEST_DB, 10).use { db ->
            db.execSQL(
                """INSERT INTO focus_sessions
                   (id, date, started_at, offset_minutes, ended_at, active_seconds, status, paused,
                    target_seconds, boot_count, deadline_nanos, manual)
                   VALUES ('timer', '2026-12-31', 1798723200000, 480, 1798724700000, 1500, 'COMPLETED', 0, 1500, NULL, NULL, 0),
                          ('manual', '2026-12-31', 1798790400000, 480, NULL, 600, 'COMPLETED', 0, NULL, NULL, NULL, 1),
                          ('running', '2027-01-01', 1798790400000, 480, NULL, 17, 'RUNNING', 0, 60, 5, 67000000000, 0)""",
            )
            snapshot(db, "focus_sessions", "id")
        }
        var reachedUpdate = false
        val interrupted = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                PillboxMigrations.MIGRATION_10_11.migrate(db)
                db.execSQL("UPDATE focus_sessions SET tag_id='sample', manual=0, active_seconds=0")
                db.execSQL("DELETE FROM focus_tags")
                reachedUpdate = true
                error("模拟标签迁移中断")
            }
        }
        assertTrue(runCatching { helper.runMigrationsAndValidate(TEST_DB, 11, true, interrupted) }.isFailure)
        assertTrue(reachedUpdate)
        helper.runMigrationsAndValidate(TEST_DB, 11, true, *PillboxMigrations.ALL).use { db ->
            assertEquals(original, snapshot(db, "focus_sessions", "id", original.columns))
            verifyDefaultFocusTags(db)
            assertEquals(
                List(original.rows.size) { listOf(null) },
                snapshot(db, "focus_sessions", "id", listOf("tag_id")).rows,
            )
        }
    }

    @Test
    fun interruptedManualFocusMigrationRollsBackFlagAndRetriesWithoutChangingSessions() {
        val original = helper.createDatabase(TEST_DB, 9).use { db ->
            db.execSQL(
                """INSERT INTO focus_sessions
                   (id, date, started_at, offset_minutes, ended_at, active_seconds, status, paused,
                    target_seconds, boot_count, deadline_nanos)
                   VALUES ('timer', '2026-12-31', 1798723200000, 480, 1798724700000, 1500, 'COMPLETED', 0, 1500, NULL, NULL),
                          ('cancel', '2026-12-31', 1798724800000, 480, 1798724830000, 30, 'CANCELLED', 0, NULL, NULL, NULL),
                          ('paused', '2027-01-01', 1798790400000, 480, NULL, 17, 'RUNNING', 1, 60, NULL, NULL)""",
            )
            snapshot(db, "focus_sessions", "id")
        }
        var reachedUpdate = false
        val interrupted = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                PillboxMigrations.MIGRATION_9_10.migrate(db)
                db.execSQL("UPDATE focus_sessions SET manual=1, active_seconds=0")
                reachedUpdate = true
                error("模拟补记字段迁移中断")
            }
        }
        assertTrue(runCatching { helper.runMigrationsAndValidate(TEST_DB, 10, true, interrupted) }.isFailure)
        assertTrue(reachedUpdate)
        helper.runMigrationsAndValidate(TEST_DB, 10, true, *PillboxMigrations.ALL).use { db ->
            assertEquals(original, snapshot(db, "focus_sessions", "id", original.columns))
            assertEquals(
                listOf(listOf("0"), listOf("0"), listOf("0")),
                snapshot(db, "focus_sessions", "id", listOf("manual")).rows,
            )
        }
    }

    @Test
    fun interruptedEndCheckMigrationRollsBackBothTablesAndRetries() {
        helper.createDatabase(TEST_DB, 8).use { db ->
            db.execSQL("INSERT INTO bleeding_periods VALUES ('open', '2028-02-20', NULL)")
            db.execSQL("INSERT INTO common_symptoms VALUES ('2028-02-29', 'HEADACHE')")
        }
        var inserted = false
        val interrupted = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                PillboxMigrations.MIGRATION_8_9.migrate(db)
                db.execSQL("INSERT INTO end_check_settings VALUES (0, 10)")
                db.execSQL("INSERT INTO end_check_deferrals VALUES ('open', '2028-02-29')")
                inserted = true
                error("模拟结束日提示迁移中断")
            }
        }
        assertTrue(runCatching { helper.runMigrationsAndValidate(TEST_DB, 9, true, interrupted) }.isFailure)
        assertTrue(inserted)
        helper.runMigrationsAndValidate(TEST_DB, 9, true, *PillboxMigrations.ALL).use { db ->
            assertTrue(snapshot(db, "end_check_settings", "id").rows.isEmpty())
            assertTrue(snapshot(db, "end_check_deferrals", "period_id").rows.isEmpty())
            assertEquals(listOf("open", "2028-02-20", null), snapshot(db, "bleeding_periods", "id").rows.single())
            assertEquals(
                listOf("2028-02-29", "HEADACHE"),
                snapshot(db, "common_symptoms", "date, symptom").rows.single(),
            )
        }
    }

    @Test
    fun interruptedCommonSymptomMigrationRollsBackBothTablesAndRetries() {
        helper.createDatabase(TEST_DB, 7).use { db ->
            db.execSQL("INSERT INTO private_notes VALUES ('2028-02-29', 'synthetic')")
            db.execSQL("INSERT INTO symptom_days VALUES ('2028-02-29', 'MILD', NULL, NULL, NULL)")
        }
        var inserted = false
        val interrupted = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                PillboxMigrations.MIGRATION_7_8.migrate(db)
                db.execSQL("INSERT INTO common_symptoms VALUES ('2028-02-29', 'HEADACHE')")
                db.execSQL("INSERT INTO common_symptom_preferences VALUES ('HEADACHE', 0, 0)")
                inserted = true
                error("模拟常用症状迁移中断")
            }
        }
        assertTrue(runCatching { helper.runMigrationsAndValidate(TEST_DB, 8, true, interrupted) }.isFailure)
        assertTrue(inserted)
        helper.runMigrationsAndValidate(TEST_DB, 8, true, *PillboxMigrations.ALL).use { db ->
            assertTrue(snapshot(db, "common_symptoms", "date, symptom").rows.isEmpty())
            assertTrue(snapshot(db, "common_symptom_preferences", "position").rows.isEmpty())
            assertEquals(listOf("2028-02-29", "synthetic"), snapshot(db, "private_notes", "date").rows.single())
            assertEquals(
                listOf("2028-02-29", "MILD", null, null, null),
                snapshot(db, "symptom_days", "date").rows.single(),
            )
        }
    }

    @Test
    fun interruptedNoteMigrationRollsBackAndPreservesPeriodHistoryOnRetry() {
        helper.createDatabase(TEST_DB, 6).use { db ->
            db.execSQL("INSERT INTO bleeding_periods VALUES ('open', '2028-02-29', NULL)")
            db.execSQL("INSERT INTO bleeding_amounts VALUES ('2028-02-29', 'LIGHT')")
            db.execSQL("INSERT INTO symptom_days VALUES ('2028-02-29', 'MILD', NULL, NULL, NULL)")
        }
        var inserted = false
        val interrupted = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                PillboxMigrations.MIGRATION_6_7.migrate(db)
                db.execSQL("INSERT INTO private_notes VALUES ('2028-02-29', 'synthetic')")
                inserted = true
                error("模拟新增备注表后中断")
            }
        }
        assertTrue(runCatching { helper.runMigrationsAndValidate(TEST_DB, 7, true, interrupted) }.isFailure)
        assertTrue(inserted)
        helper.runMigrationsAndValidate(TEST_DB, 7, true, *PillboxMigrations.ALL).use { db ->
            val notes = snapshot(db, "private_notes", "date")
            assertEquals(listOf("date", "body"), notes.columns)
            assertTrue(notes.rows.isEmpty())
            assertEquals(listOf("open", "2028-02-29", null), snapshot(db, "bleeding_periods", "id").rows.single())
            assertEquals(listOf("2028-02-29", "LIGHT"), snapshot(db, "bleeding_amounts", "date").rows.single())
            assertEquals(
                listOf("2028-02-29", "MILD", null, null, null),
                snapshot(db, "symptom_days", "date").rows.single(),
            )
        }
    }

    @Test
    fun interruptedAmountMigrationRollsBackAndPreservesOverlappingPeriodsOnRetry() {
        helper.createDatabase(TEST_DB, 5).use { db ->
            db.execSQL("INSERT INTO bleeding_periods VALUES ('closed', '2028-02-28', '2028-02-29')")
            db.execSQL("INSERT INTO bleeding_periods VALUES ('open', '2028-02-29', NULL)")
            db.execSQL("INSERT INTO symptom_days VALUES ('2028-02-29', 'MILD', NULL, NULL, NULL)")
        }
        var inserted = false
        val interrupted = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                PillboxMigrations.MIGRATION_5_6.migrate(db)
                db.execSQL("INSERT INTO bleeding_amounts VALUES ('2028-02-29', 'LIGHT')")
                inserted = true
                error("模拟新增出血量表后中断")
            }
        }
        assertTrue(runCatching { helper.runMigrationsAndValidate(TEST_DB, 6, true, interrupted) }.isFailure)
        assertTrue(inserted)
        helper.runMigrationsAndValidate(TEST_DB, 6, true, *PillboxMigrations.ALL).use { db ->
            val amounts = snapshot(db, "bleeding_amounts", "date")
            assertEquals(listOf("date", "amount"), amounts.columns)
            assertTrue(amounts.rows.isEmpty())
            assertEquals(
                listOf(
                    listOf("closed", "2028-02-28", "2028-02-29"),
                    listOf("open", "2028-02-29", null),
                ),
                snapshot(db, "bleeding_periods", "id").rows,
            )
            assertEquals(
                listOf("2028-02-29", "MILD", null, null, null),
                snapshot(db, "symptom_days", "date").rows.single(),
            )
        }
    }

    @Test
    fun interruptedNotTakenMigrationRollsBackTheNewTableAndCanRetry() {
        helper.createDatabase(TEST_DB, 4).use { db ->
            db.execSQL("INSERT INTO boards VALUES ('old', '2028-02-20', 28, 24, 1796083200000, '2028-03-01')")
            db.execSQL("INSERT INTO medication_logs VALUES ('log', 'old', '2028-02-29', 1835433600123, 480)")
            db.execSQL("INSERT INTO app_settings VALUES (0, 'old', 1, '21:00', 0)")
        }
        var created = false
        val interrupted = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                PillboxMigrations.MIGRATION_4_5.migrate(db)
                db.execSQL("INSERT INTO not_taken_marks VALUES ('old', '2028-02-28')")
                created = true
                error("模拟新增标记表后中断")
            }
        }
        assertTrue(runCatching { helper.runMigrationsAndValidate(TEST_DB, 5, true, interrupted) }.isFailure)
        assertTrue(created)
        helper.runMigrationsAndValidate(TEST_DB, 5, true, *PillboxMigrations.ALL).use { db ->
            val marks = snapshot(db, "not_taken_marks", "board_id, date")
            assertEquals(listOf("board_id", "date"), marks.columns)
            assertTrue(marks.rows.isEmpty())
            db.query(
                """SELECT b.last_planned_date, l.date, l.taken_at, l.offset_minutes, s.reminder_time
                   FROM boards b JOIN medication_logs l ON b.id = l.board_id
                   JOIN app_settings s ON s.current_board_id = b.id WHERE s.id = 0""",
            ).use {
                assertTrue(it.moveToFirst())
                assertEquals("2028-03-01", it.getString(0))
                assertEquals("2028-02-29", it.getString(1))
                assertEquals(1835433600123L, it.getLong(2))
                assertEquals(480, it.getInt(3))
                assertEquals("21:00", it.getString(4))
                assertTrue(!it.moveToNext())
            }
        }
    }

    @Test
    fun interruptedPlanEndMigrationRollsBackTheColumnAndCanRetry() {
        helper.createDatabase(TEST_DB, 3).use { db ->
            db.execSQL("INSERT INTO boards VALUES ('old', '2028-02-20', 28, 24, 1796083200000)")
            db.execSQL("INSERT INTO medication_logs VALUES ('log', 'old', '2028-02-29', 1835433600123, 480)")
            db.execSQL("INSERT INTO app_settings VALUES (0, 'old', 1, '21:00', 0)")
        }
        var columnAdded = false
        val interrupted = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                PillboxMigrations.MIGRATION_3_4.migrate(db)
                columnAdded = true
                error("模拟新增截止日后中断")
            }
        }
        assertTrue(runCatching { helper.runMigrationsAndValidate(TEST_DB, 4, true, interrupted) }.isFailure)
        assertTrue(columnAdded)

        // 真实迁移再次执行相同的 ALTER。若第一次操作未回滚，此处会因重复列而失败。
        helper.runMigrationsAndValidate(TEST_DB, 4, true, *PillboxMigrations.ALL).use { db ->
            db.query(
                """SELECT b.last_planned_date, b.pill_count, b.active_count, l.date, l.taken_at, l.offset_minutes
                   FROM boards b JOIN medication_logs l ON b.id = l.board_id
                   JOIN app_settings s ON s.current_board_id = b.id WHERE s.id = 0""",
            ).use {
                assertTrue(it.moveToFirst())
                assertTrue(it.isNull(0))
                assertEquals(28, it.getInt(1))
                assertEquals(24, it.getInt(2))
                assertEquals("2028-02-29", it.getString(3))
                assertEquals(1835433600123L, it.getLong(4))
                assertEquals(480, it.getInt(5))
                assertTrue(!it.moveToNext())
            }
        }
    }

    private data class Snapshot(val columns: List<String>, val rows: List<List<String?>>)

    private fun verifyDefaultFocusTags(db: SupportSQLiteDatabase) {
        assertEquals(
            listOf(listOf("reading", "阅读"), listOf("study", "学习"), listOf("work", "工作")),
            snapshot(db, "focus_tags", "id", listOf("id", "name")).rows,
        )
    }

    private fun snapshot(db: SupportSQLiteDatabase, table: String, order: String, columns: List<String>? = null): Snapshot {
        val projection = columns?.joinToString(", ") { "`$it`" } ?: "*"
        return db.query("SELECT $projection FROM $table ORDER BY $order").use { cursor ->
            val names = cursor.columnNames.toList()
            val rows = buildList {
                while (cursor.moveToNext()) {
                    add(names.indices.map { i -> if (cursor.isNull(i)) null else cursor.getString(i) })
                }
            }
            Snapshot(names, rows)
        }
    }

    private fun verifyAllDomainsMigration(from: Int, to: Int = 3) {
        val dbName = "pillbox-all-domains-v$from-to-$to.db"
        val tables = linkedMapOf(
            "boards" to "id",
            "medication_logs" to "id",
            "bleeding_periods" to "id",
            "symptom_days" to "date",
            "focus_sessions" to "id",
            "app_settings" to "id",
        )
        if (from >= 5) tables["not_taken_marks"] = "board_id, date"
        if (from >= 6) tables["bleeding_amounts"] = "date"
        if (from >= 7) tables["private_notes"] = "date"
        if (from >= 8) {
            tables["common_symptoms"] = "date, symptom"
            tables["common_symptom_preferences"] = "position"
        }
        if (from >= 9) {
            tables["end_check_settings"] = "id"
            tables["end_check_deferrals"] = "period_id"
        }
        val before = helper.createDatabase(dbName, from).use { db ->
            db.execSQL(
                """INSERT INTO boards (id, start_date, pill_count, active_count, created_at)
                   VALUES ('board_old', '2026-12-04', 28, 24, 1796083200000)""",
            )
            if (from >= 4) db.execSQL("UPDATE boards SET last_planned_date='2026-12-31' WHERE id='board_old'")
            if (from >= 5) db.execSQL("INSERT INTO not_taken_marks VALUES ('board_old', '2026-12-30')")
            db.execSQL("INSERT INTO medication_logs VALUES ('dose_old', 'board_old', '2026-12-31', 1798723200000, 480)")
            db.execSQL("INSERT INTO bleeding_periods VALUES ('bleed_old', '2026-12-29', '2027-01-02')")
            if (to >= 9) db.execSQL("INSERT INTO bleeding_periods VALUES ('open', '2027-01-03', NULL)")
            if (from >= 9) {
                db.execSQL("INSERT INTO end_check_settings VALUES (0, 10)")
                db.execSQL("INSERT INTO end_check_deferrals VALUES ('open', '2027-01-15')")
            }
            if (from >= 8) {
                db.execSQL("INSERT INTO common_symptoms VALUES ('2026-12-31', 'HEADACHE')")
                db.execSQL(
                    """INSERT INTO common_symptom_preferences VALUES
                        ('BACKACHE', 0, 1), ('HEADACHE', 1, 0), ('BLOATING', 2, 1),
                        ('NAUSEA', 3, 1), ('FATIGUE', 4, 0), ('DIARRHEA', 5, 0)""",
                )
            }
            if (from >= 6) db.execSQL("INSERT INTO bleeding_amounts VALUES ('2026-12-31', 'MODERATE')")
            if (from >= 7) db.execSQL("INSERT INTO private_notes VALUES ('2026-12-31', 'synthetic')")
            db.execSQL("INSERT INTO symptom_days VALUES ('2026-12-31', 'NONE', NULL, 'MEDIUM', 'GOOD')")
            db.execSQL("INSERT INTO app_settings VALUES (0, 'board_old', 1, '21:00', 0)")
            db.execSQL(
                """INSERT INTO focus_sessions
                   (id, date, started_at, offset_minutes, ended_at, active_seconds, status, paused)
                   VALUES ('completed', '2026-12-31', 1798723200000, 480, 1798723800000, 600, 'COMPLETED', 0),
                          ('running', '2027-01-01', 1798790400000, 480, NULL, 17, 'RUNNING', 0)""",
            )
            if (from >= 2) db.execSQL("UPDATE focus_sessions SET target_seconds=60 WHERE id='running'")
            if (from >= 3) {
                db.execSQL("UPDATE focus_sessions SET boot_count=5, deadline_nanos=67000000000 WHERE id='running'")
            }
            tables.mapValues { (table, order) -> snapshot(db, table, order) }
        }
        val expectedTables = when {
            from >= 9 -> 13
            from >= 8 -> 11
            from >= 7 -> 9
            from >= 6 -> 8
            from >= 5 -> 7
            else -> 6
        }
        assertEquals(expectedTables, before.size)
        assertTrue(before.values.all { it.rows.isNotEmpty() })

        helper.runMigrationsAndValidate(dbName, to, true, *PillboxMigrations.ALL).use { db ->
            tables.forEach { (table, order) ->
                val original = before.getValue(table)
                assertEquals("迁移前后的 $table 记录必须一致", original, snapshot(db, table, order, original.columns))
            }
            db.query("SELECT id, target_seconds, boot_count, deadline_nanos FROM focus_sessions ORDER BY id").use {
                assertTrue(it.moveToNext())
                assertEquals("completed", it.getString(0))
                assertTrue(it.isNull(1) && it.isNull(2) && it.isNull(3))
                assertTrue(it.moveToNext())
                assertEquals("running", it.getString(0))
                if (from == 1) assertTrue(it.isNull(1)) else assertEquals(60, it.getInt(1))
                if (from >= 3) {
                    assertEquals(5, it.getInt(2))
                    assertEquals(67000000000L, it.getLong(3))
                } else {
                    assertTrue(it.isNull(2) && it.isNull(3))
                }
                assertTrue(!it.moveToNext())
            }
            if (to >= 4) {
                db.query("SELECT last_planned_date FROM boards WHERE id = 'board_old'").use {
                    assertTrue(it.moveToFirst())
                    if (from >= 4) assertEquals("2026-12-31", it.getString(0)) else assertTrue(it.isNull(0))
                }
            }
            if (to >= 5 && from < 5) assertTrue(snapshot(db, "not_taken_marks", "board_id, date").rows.isEmpty())
            if (to >= 6 && from < 6) assertTrue(snapshot(db, "bleeding_amounts", "date").rows.isEmpty())
            if (to >= 7 && from < 7) assertTrue(snapshot(db, "private_notes", "date").rows.isEmpty())
            if (to >= 8 && from < 8) {
                assertTrue(snapshot(db, "common_symptoms", "date, symptom").rows.isEmpty())
                assertTrue(snapshot(db, "common_symptom_preferences", "position").rows.isEmpty())
            }
            if (to >= 9 && from < 9) {
                assertTrue(snapshot(db, "end_check_settings", "id").rows.isEmpty())
                assertTrue(snapshot(db, "end_check_deferrals", "period_id").rows.isEmpty())
            }
            if (to >= 10 && from < 10) {
                assertEquals(
                    listOf(listOf("0"), listOf("0")),
                    snapshot(db, "focus_sessions", "id", listOf("manual")).rows,
                )
            }
            if (to >= 11 && from < 11) {
                verifyDefaultFocusTags(db)
                assertEquals(
                    listOf(listOf(null), listOf(null)),
                    snapshot(db, "focus_sessions", "id", listOf("tag_id")).rows,
                )
            }
            db.query("PRAGMA foreign_key_check").use { assertEquals(0, it.count) }
        }
    }

    private companion object {
        const val TEST_DB = "pillbox-schema-test.db"
    }
}
