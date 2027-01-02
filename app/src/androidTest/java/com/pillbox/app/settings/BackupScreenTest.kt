package com.pillbox.app.settings

import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pillbox.app.RestoreDraft
import com.pillbox.core.data.backup.BackupFile
import com.pillbox.core.data.backup.BackupRestoreException
import com.pillbox.core.data.backup.BackupRestoreFailure
import com.pillbox.core.data.backup.BackupSnapshot
import com.pillbox.core.data.backup.previewBackup
import com.pillbox.core.data.db.BleedingAmountEntity
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.period.BleedingAmount
import java.io.File
import java.io.IOException
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 文件窗口和传输边界均使用测试替身。通过实际表单、核对和最终确认入口操作。 */
@RunWith(AndroidJUnit4::class)
class BackupScreenTest {
    @get:Rule val compose = createComposeRule()

    private val mounted = mutableStateOf(true)
    private val uri = Uri.parse("content://com.pillbox.test/fixture.pbxf")
    private val day = LocalDate.of(2027, 1, 21)
    private val local = BackupSnapshot(amounts = listOf(BleedingAmountEntity(day, BleedingAmount.LIGHT)))
    private val incoming = BackupSnapshot(
        amounts = listOf(
            BleedingAmountEntity(day, BleedingAmount.MODERATE),
            BleedingAmountEntity(day.plusDays(1), BleedingAmount.SPOTTING),
        ),
    )
    private val draft = RestoreDraft(local, incoming, previewBackup(local, incoming))
    private var createRequests = 0
    private var openRequests = 0
    private var exits = 0
    private var refreshes = 0
    private var failWrite = false
    private var failRead = false
    private var changed = false
    private val writes = mutableListOf<Call>()
    private val reads = mutableListOf<Call>()
    private val choices = mutableListOf<Set<String>>()

    // 记录传入数组的引用以便检查擦除。校验内容时不把口令转为字符串或写进断言消息。
    private class Call(val uri: Uri, val secret: CharArray, expected: String) {
        val matched = secret.size == expected.length && secret.indices.all { secret[it] == expected[it] }
    }

    private val model = BackupScreenModel(
        exportFile = { target, secret ->
            writes += Call(target, secret, NEW_PHRASE)
            if (failWrite) throw IOException("synthetic-private-path")
        },
        inspectFile = { source, secret ->
            reads += Call(source, secret, OLD_PHRASE)
            if (failRead) throw BackupFile.Invalid(BackupFile.Reason.CANNOT_OPEN)
            draft
        },
        restoreRecords = { current, selected ->
            check(current === draft)
            if (changed) throw BackupRestoreException(BackupRestoreFailure.LOCAL_CHANGED)
            choices += selected
            true
        },
    )

    @Test
    fun exportRequiresMatchingNonblankEightCharacterPassphraseAndCanCancel() {
        show()
        tag("save").assertIsNotEnabled()
        capture("entry")
        fill("password", "        ")
        fill("repeat", "        ")
        tag("save").assertIsNotEnabled()
        fill("password", "1234567")
        fill("repeat", "1234567")
        tag("save").assertIsNotEnabled()
        fill("password", NEW_PHRASE)
        fill("repeat", "fixture-B")
        tag("save").assertIsNotEnabled()
        compose.onNodeWithText("两次输入的口令不一致。").performScrollTo().assertIsDisplayed()
        capture("mismatch")
        fill("repeat", NEW_PHRASE)
        button("save").assertIsEnabled()
        capture("ready")
        button("save").performClick()
        tag("save").assertIsNotEnabled()
        compose.runOnIdle {
            assertEquals(1, createRequests)
            model.created(null)
            model.created(uri)
        }
        compose.onNodeWithText("已取消保存。").assertIsDisplayed()
        tag("save").assertIsNotEnabled()
        capture("cancelled")
        button("back").performClick()
        compose.runOnIdle {
            assertEquals(1, exits)
            assertTrue(writes.isEmpty())
        }
    }

    @Test
    fun selectedDestinationWaitsForScreenReturnAndExportWipesPassphrase() {
        show()
        requestExport()
        // 模拟切到 SAF 后应用锁撤下整棵 Compose 树，文件结果先于解锁到达。
        compose.runOnIdle { mounted.value = false }
        tag("save").assertDoesNotExist()
        compose.runOnIdle {
            model.created(uri)
            assertTrue(writes.isEmpty())
            mounted.value = true
        }
        tag("message").assertIsDisplayed()
        tag("save").assertIsNotEnabled()
        capture("saved")
        compose.runOnIdle {
            assertEquals(1, createRequests)
            assertWiped(writes.single())
            assertNull(model.destination)
            assertFalse(model.busy)
            model.created(uri)
        }
        compose.runOnIdle { assertEquals(1, writes.size) }
    }

    @Test
    fun cancellationPickerFailureAndWriteFailureClearOwnedArrays() {
        show()
        compose.runOnIdle {
            val cancelled = NEW_PHRASE.toCharArray()
            model.chooseSave(cancelled) {}
            model.created(null)
            assertTrue(cancelled.all { it == '\u0000' })
            val interrupted = NEW_PHRASE.toCharArray()
            model.chooseSave(interrupted) { throw SecurityException("synthetic-private-path") }
            assertTrue(interrupted.all { it == '\u0000' })
            val rejected = NEW_PHRASE.toCharArray()
            model.chooseSave(rejected) {}
            model.created(Uri.parse("file:///synthetic-private-path"))
            assertTrue(rejected.all { it == '\u0000' })
            assertTrue(writes.isEmpty())
            failWrite = true
        }
        requestExport()
        compose.runOnIdle { model.created(uri) }
        tag("error").assertIsDisplayed()
        compose.onNodeWithText("synthetic-private-path", substring = true, useUnmergedTree = true).assertDoesNotExist()
        tag("save").assertIsNotEnabled()
        capture("write-error")
        compose.runOnIdle { assertWiped(writes.single()) }
    }

    @Test
    fun cancelledFileSelectionAndIncorrectPasswordDoNotImportOrRevealDetails() {
        show()
        openEntry()
        compose.runOnIdle { model.opened(null) }
        compose.onNodeWithText("已取消选择。").assertIsDisplayed()
        tag("restore-password").assertDoesNotExist()
        openEntry()
        compose.runOnIdle {
            failRead = true
            model.opened(uri)
        }
        tag("inspect").assertIsNotEnabled()
        capture("restore")
        inspect()
        tag("error").assertIsDisplayed()
        compose.onNodeWithText("口令不正确或文件已损坏，请检查后重试。").assertIsDisplayed()
        tag("inspect").assertIsNotEnabled()
        tag("review-confirm").assertDoesNotExist()
        capture("read-error")
        compose.runOnIdle {
            assertEquals(2, openRequests)
            assertWiped(reads.single())
            assertTrue(choices.isEmpty())
            assertEquals(0, refreshes)
            failRead = false
        }
        // 旧备份允许短口令，前后空格必须原样交给读取接口。
        inspect()
        button("review-cancel").performClick()
        tag("password").assertExists()
        compose.runOnIdle {
            assertEquals(2, reads.size)
            assertWiped(reads.last())
            assertNull(model.draft)
            assertFalse(model.restoring)
            assertTrue(choices.isEmpty())
            assertEquals(0, refreshes)
        }
    }

    @Test
    fun restoreRequiresFinalConfirmationAndRefreshesOnceWithChosenConflict() {
        show()
        openEntry()
        compose.runOnIdle { model.opened(uri) }
        inspect()
        chooseIncoming()
        capture("review")
        button("review-confirm").performClick()
        compose.onNodeWithText("确认导入备份？").assertIsDisplayed()
        capture("confirm")
        compose.onNodeWithText("返回核对").performClick()
        compose.runOnIdle {
            assertTrue(choices.isEmpty())
            assertEquals(0, refreshes)
        }
        button("review-confirm").performClick()
        button("review-import").performClick()
        compose.onNodeWithText("备份已导入。").assertIsDisplayed()
        capture("imported")
        compose.runOnIdle {
            assertWiped(reads.single())
            assertEquals(listOf(setOf(draft.preview.conflicts.single().id)), choices)
            assertEquals(1, refreshes)
            assertNull(model.draft)
            mounted.value = false
        }
        tag("save").assertDoesNotExist()
        compose.runOnIdle { mounted.value = true }
        tag("save").assertExists()
        compose.runOnIdle { assertEquals(1, refreshes) }
    }

    @Test
    fun changedLocalDataInvalidatesPreviousDraftAndChoices() {
        show()
        openEntry()
        compose.runOnIdle {
            model.opened(uri)
            changed = true
        }
        inspect()
        chooseIncoming()
        button("review-confirm").performClick()
        button("review-import").performClick()
        tag("error").assertIsDisplayed()
        tag("inspect").assertIsNotEnabled()
        tag("review-confirm").assertDoesNotExist()
        compose.runOnIdle {
            assertNull(model.draft)
            assertEquals(0, refreshes)
            assertTrue(choices.isEmpty())
            changed = false
        }
        inspect()
        tag("review-list").performScrollToNode(hasTestTag("transfer-review-local-0"))
        tag("review-local-0").assertIsSelected()
        button("review-cancel").performClick()
    }

    @Test
    fun doubleFontNarrowScreenKeepsFieldsAndActionsReachable() {
        show(narrow = true)
        fill("password", NEW_PHRASE)
        fill("repeat", NEW_PHRASE)
        button("save").assertIsEnabled()
        capture("narrow")
        openEntry()
        compose.runOnIdle { model.opened(uri) }
        fill("restore-password", OLD_PHRASE)
        button("inspect").assertIsEnabled()
        capture("narrow-restore")
        button("cancel").performClick()
        tag("save").assertIsNotEnabled()
        button("back").performClick()
        compose.runOnIdle {
            assertEquals(1, exits)
            assertTrue(writes.isEmpty() && reads.isEmpty())
        }
    }

    private fun show(narrow: Boolean = false) {
        compose.setContent {
            val content: @Composable () -> Unit = {
                if (mounted.value) {
                    PillboxTheme {
                        BackupScreen(
                            onBack = { exits++ },
                            onRestored = { refreshes++ },
                            model = model,
                            onCreateDocument = { createRequests++ },
                            onOpenDocument = { openRequests++ },
                        )
                    }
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

    private fun assertWiped(call: Call) {
        assertEquals(uri, call.uri)
        assertTrue(call.matched)
        assertTrue(call.secret.all { it == '\u0000' })
    }

    private fun tag(part: String) = compose.onNodeWithTag("transfer-$part")

    private fun button(part: String): SemanticsNodeInteraction =
        tag(part).assertIsDisplayed().assertHasClickAction().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)

    private fun fill(part: String, text: String) {
        tag(part).performScrollTo().assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
            .assert(hasSetTextAction()).performTextReplacement(text)
        // 完成本次输入再滚动到下一项，避免软键盘展开时将下一项推出视口。
        closeSoftKeyboard()
    }

    private fun requestExport() {
        fill("password", NEW_PHRASE)
        fill("repeat", NEW_PHRASE)
        button("save").assertIsEnabled().performClick()
    }

    private fun openEntry() {
        tag("open").performScrollTo()
        button("open").performClick()
    }

    private fun inspect() {
        fill("restore-password", OLD_PHRASE)
        button("inspect").assertIsEnabled().performClick()
    }

    private fun chooseIncoming() {
        tag("review-list").performScrollToNode(hasTestTag("transfer-review-backup-0"))
        tag("review-local-0").assertIsSelected()
        button("review-backup-0").performClick().assertIsSelected()
    }

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("captureTransfer") != "true") return
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        compose.waitForIdle()
        instrumentation.waitForIdleSync()
        SystemClock.sleep(500)
        val frame = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        try {
            val dir = File(instrumentation.targetContext.filesDir, "transfer-qa").apply { mkdirs() }
            File(dir, "export-$name.png").outputStream().use {
                check(frame.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            frame.recycle()
        }
    }

    private companion object {
        const val NEW_PHRASE = "fixture-A"
        const val OLD_PHRASE = " abc "
    }
}
