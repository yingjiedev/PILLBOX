package com.pillbox.core.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pillbox.core.data.db.PillboxDatabase
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 校验导出的 schema 与当前数据库结构一致。
 *
 * 导出文件在 `core/data/schemas/`，随代码提交；
 * 后续升级时以旧版本 schema 编写迁移，并用 helper 跑 `runMigrationsAndValidate`。
 */
@RunWith(AndroidJUnit4::class)
class PillboxSchemaTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        PillboxDatabase::class.java,
    )

    @Test
    fun exportedSchemaMatchesVersion1() {
        helper.createDatabase(TEST_DB, 1).close()
        helper.runMigrationsAndValidate(TEST_DB, 1, true).close()
    }

    private companion object {
        const val TEST_DB = "pillbox-schema-test.db"
    }
}
