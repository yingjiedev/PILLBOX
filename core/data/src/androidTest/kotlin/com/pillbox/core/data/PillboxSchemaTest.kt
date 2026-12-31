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

    private companion object {
        const val TEST_DB = "pillbox-schema-test.db"
    }
}
