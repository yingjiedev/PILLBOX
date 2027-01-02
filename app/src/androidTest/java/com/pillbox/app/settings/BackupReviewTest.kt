package com.pillbox.app.settings

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pillbox.core.data.backup.BackupConflict
import com.pillbox.core.data.backup.BackupPreview
import com.pillbox.core.data.backup.BackupRange
import com.pillbox.core.designsystem.theme.PillboxTheme
import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 仅使用合成的预览和回调，不访问设备上的备份与记录。 */
@RunWith(AndroidJUnit4::class)
class BackupReviewTest {
    @get:Rule val compose = createComposeRule()

    private val day = LocalDate.of(2027, 1, 25)
    private val amount = BackupConflict("amount:2027-01-21", day.minusDays(4), "出血量", "少量", "中等")
    private val dose = BackupConflict(
        "pill:2027-01-23", day.minusDays(2), "服药记录", "已服用 · 2027-01-23 21:00:00+08:00", "未服用",
    )
    private val preview = BackupPreview(
        medication = BackupRange(25, day.withDayOfMonth(1), day),
        period = BackupRange(8, day.withDayOfMonth(18), day),
        focus = BackupRange(12, day.withDayOfMonth(2), day.minusDays(1)),
        conflicts = listOf(amount, dose),
        medicationWarning = null,
        addedCount = 43,
        skippedCount = 2,
    )
    private val busy = mutableStateOf(false)
    private val error = mutableStateOf<String?>(null)
    private val confirmed = mutableListOf<Set<String>>()
    private var cancelled = 0

    @Test
    fun choicesAreIndependentAndImportRequiresFinalConfirmation() {
        open(preview.copy(addedFocusTags = 2))
        compose.onNodeWithText("将新增 2 个专注标签").performScrollTo().assertIsDisplayed()
        capture()
        option("local-0").assertIsSelected().assertContentDescriptionEquals("2027年1月21日，出血量，本机，少量")
        option("backup-0").assertIsNotSelected().performClick()
        option("local-0").assertIsNotSelected()
        option("local-1").assertIsSelected()
            .assertContentDescriptionEquals("2027年1月23日，服药记录，本机，已服用 · 2027-01-23 21:00:00+08:00")
        option("backup-1").assertIsNotSelected()
        compose.onNodeWithText("新增 43 条 · 替换 1 条 · 跳过 1 条").assertExists()
        capture("-selected")
        action("confirm").performClick()
        compose.onNodeWithText("确认导入备份？").assertIsDisplayed()
        capture("-confirm")
        compose.onNodeWithText("返回核对").performClick()
        assertTrue(confirmed.isEmpty())
        option("backup-0").assertIsSelected()
        option("backup-1").performClick()
        option("local-0").performClick()
        submit()
        compose.runOnIdle {
            assertEquals(listOf(setOf(dose.id)), confirmed)
            assertEquals(0, cancelled)
        }
    }

    @Test
    fun failedImportKeepsChoicesForRetryAndPreventsDuplicateSubmissions() {
        open()
        option("backup-0").performClick()
        submit()
        tag("confirm").assertIsNotEnabled()
        tag("cancel").assertIsNotEnabled()
        tag("local-0").assertIsNotEnabled()
        compose.runOnIdle {
            assertEquals(listOf(setOf(amount.id)), confirmed)
            error.value = "导入失败，本机记录没有改变。请重试。"
            busy.value = false
        }
        tag("error").assertIsDisplayed()
        compose.onNodeWithText("重试导入").assertIsDisplayed()
        capture("-failure")
        option("backup-0").assertIsSelected()
        submit()
        compose.runOnIdle { assertEquals(listOf(setOf(amount.id), setOf(amount.id)), confirmed) }
    }

    @Test
    fun longListPreservesOffscreenChoicesAndRedactsPrivateNotes() {
        val dates = List(80) { day.minusDays((79 - it).toLong()) }
        val conflicts = dates.map { date ->
            BackupConflict("note:$date", date, "私密备注", "合成本机私密正文", "合成备份私密正文")
        }
        val empty = BackupRange(0, null, null)
        open(
            BackupPreview(
                medication = empty, period = BackupRange(80, dates.first(), dates.last()), focus = empty,
                conflicts = conflicts, medicationWarning = null, addedCount = 0, skippedCount = 80,
            ),
        )
        option("backup-0").performClick()
        // 先按列表索引跨过中间记录，验证离屏再进入后选择仍然独立。
        tag("list").performScrollToIndex(81)
        tag("backup-79").performScrollTo().assertIsDisplayed().assertIsNotSelected()
            .assertContentDescriptionEquals("2027年1月25日，私密备注，备份，内容已隐藏").performClick()
        compose.onNodeWithText("私密正文", substring = true, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("私密正文", substring = true, useUnmergedTree = true).assertDoesNotExist()
        capture("-private")
        tag("list").performScrollToIndex(2)
        tag("backup-0").assertIsSelected()
        submit()
        compose.runOnIdle {
            assertEquals(listOf(setOf(conflicts.first().id, conflicts.last().id)), confirmed)
        }
    }

    @Test
    fun narrowDoubleFontSupportsLongValuesAndCancellingWithoutImport() {
        val focus = BackupConflict(
            "focus:sample", day, "专注记录",
            "已完成 · 25分0秒 · 目标 25分0秒\n2027-01-25 23:50:00+08:00 至 2027-01-26 00:15:00+08:00",
            "已完成 · 20分0秒 · 目标 25分0秒\n2027-01-25 23:50:00+08:00 至 2027-01-26 00:10:00+08:00",
        )
        open(preview.copy(conflicts = listOf(amount, focus)), narrow = true)
        option("local-0").assertIsSelected()
        option("backup-0").performClick()
        option("backup-0").assertIsSelected()
        capture("-narrow")
        option("backup-1").assertContentDescriptionEquals("2027年1月25日，专注记录，备份，${focus.backupValue}")
            .performClick()
        option("local-1").assertIsNotSelected()
        tag("list").performScrollToNode(hasTestTag("transfer-review-impact"))
        compose.onNodeWithText("新增 43 条 · 替换 2 条 · 跳过 0 条").assertIsDisplayed()
        action("confirm").performClick()
        compose.onNodeWithText("返回核对").performClick()
        action("cancel").performClick()
        compose.runOnIdle {
            assertTrue(confirmed.isEmpty())
            assertEquals(1, cancelled)
        }
    }

    @Test
    fun incompatibleBoardWarningAlsoAppearsAtConfirmationAndBackDoesNotImport() {
        val warning = "药板计划日期重叠。本次保留本机药盒，跳过备份中的全部药板和服药记录。"
        open(preview.copy(medicationWarning = warning, conflicts = emptyList(), addedCount = 20, skippedCount = 25))
        tag("list").performScrollToNode(hasText(warning))
        compose.onNodeWithText(warning).assertIsDisplayed()
        capture("-warning")
        action("confirm").performClick()
        compose.onNodeWithText("确认导入备份？").assertIsDisplayed()
        compose.onNodeWithText("返回核对").performClick()
        compose.onNodeWithContentDescription("返回，取消导入").performClick()
        compose.runOnIdle {
            assertTrue(confirmed.isEmpty())
            assertEquals(1, cancelled)
        }
    }

    private fun open(data: BackupPreview = preview, narrow: Boolean = false) {
        compose.setContent {
            val content: @Composable () -> Unit = {
                PillboxTheme {
                    BackupReview(
                        preview = data, busy = busy.value, error = error.value,
                        onConfirm = { confirmed.add(it); busy.value = true },
                        onCancel = { cancelled++ },
                    )
                }
            }
            if (narrow) {
                DeviceConfigurationOverride(
                    DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 640.dp)) then
                        DeviceConfigurationOverride.FontScale(2f),
                ) { content() }
            } else content()
        }
    }

    private fun tag(part: String) = compose.onNodeWithTag("transfer-review-$part")

    private fun action(part: String): SemanticsNodeInteraction =
        tag(part).assertIsDisplayed().assertHasClickAction().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)

    private fun option(part: String): SemanticsNodeInteraction {
        tag("list").performScrollToNode(hasTestTag("transfer-review-$part"))
        return action(part).assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
    }

    private fun submit() {
        action("confirm").performClick()
        action("import").performClick()
    }

    private fun capture(suffix: String = "") {
        if (InstrumentationRegistry.getArguments().getString("captureBackup") != "true") return
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        compose.waitForIdle()
        instrumentation.waitForIdleSync()
        SystemClock.sleep(500)
        val frame = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        try {
            val dir = File(instrumentation.targetContext.filesDir, "transfer-qa").apply { mkdirs() }
            File(dir, "transfer-review$suffix.png").outputStream().use {
                check(frame.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            frame.recycle()
        }
    }
}
