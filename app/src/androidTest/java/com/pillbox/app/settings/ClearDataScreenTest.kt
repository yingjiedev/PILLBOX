package com.pillbox.app.settings

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pillbox.core.data.storage.DataResetFailedException
import com.pillbox.core.designsystem.component.PillboxPageBackground
import com.pillbox.core.designsystem.theme.PillboxTheme
import com.pillbox.core.model.store.DataClearScope
import com.pillbox.core.model.store.DataClearScope.ALL
import com.pillbox.core.model.store.DataClearScope.FOCUS
import com.pillbox.core.model.store.DataClearScope.MEDBOX
import com.pillbox.core.model.store.DataClearScope.PERIOD
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** #111 只记录清除请求与合成结果，不访问本机记录或通知。 */
@RunWith(AndroidJUnit4::class)
class ClearDataScreenTest {
    @get:Rule val compose = createComposeRule()

    private val calls = mutableListOf<DataClearScope>()
    private var returns = 0

    @Test
    fun choicesDescribeImpactAndCancelNeverClearsAnything() {
        launch()
        option(MEDBOX).assertIsSelected()
        tag("impact").assert(hasText("备药提醒设置", substring = true))
        tag("retained").assert(hasText("今日卡片布局", substring = true))
        compose.onNodeWithText("25 条服药记录 · 1 组提醒").assertExists()
        capture("medbox")
        option(PERIOD).performClick().assertIsSelected()
        option(MEDBOX).assertIsNotSelected()
        tag("impact").assert(hasText("私密备注", substring = true))
        tag("impact").assert(hasText("结束日提示设置", substring = true))
        tag("retained").assert(hasText("药盒、专注", substring = true))
        capture("period")
        option(FOCUS).performClick().assertIsSelected()
        tag("impact").assert(hasText("恢复预设标签", substring = true))
        tag("impact").assert(hasText("停止正在计时", substring = true))
        tag("impact").assert(hasText("取消结束提醒", substring = true))
        tag("retained").assert(hasText("服药和备药提醒", substring = true))
        next()
        assertConfirmation("清除专注？")
        action("dismiss").performClick()
        tag("dialog").assertDoesNotExist()
        option(FOCUS).assertIsSelected()
        action("all").performClick()
        assertConfirmation("清除全部本机数据？")
        action("dismiss").performClick()
        option(FOCUS).assertIsSelected()
        action("cancel", scroll = false).performClick()
        assertEquals(1, returns)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun staleConfirmationCannotDeleteAnotherModuleAndDoneReturns() {
        launch()
        next()
        assertConfirmation("清除药盒？")
        val oldConfirm = checkNotNull(action("confirm").fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        action("dismiss").performClick()
        option(PERIOD).performClick()
        next()
        assertConfirmation("清除经期与症状？")
        tag("dialog-impact").assert(hasText("出血量", substring = true))
        capture("confirm")
        compose.runOnIdle { oldConfirm() }
        assertTrue(calls.isEmpty())
        action("confirm").performClick()
        tag("title").assert(hasText("已清除经期与症状数据"))
        assertEquals(listOf(PERIOD), calls)
        capture("done")
        action("done").performClick()
        assertEquals(1, returns)
    }

    @Test
    fun busyRejectsRepeatedTapsAndFailedClearRetriesExactlyTheSameScope() {
        val first = CompletableDeferred<ClearResult>()
        launch { if (calls.size == 1) first.await() else ClearResult.CLEARED }
        next()
        val confirm = action("confirm")
        val click = checkNotNull(confirm.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        try {
            confirm.performClick()
            tag("confirm").assertIsNotEnabled().assert(hasText("正在清除…"))
            tag("dismiss").assertIsNotEnabled()
            tag("next").assertIsNotEnabled()
            tag("back").assertIsNotEnabled()
            compose.runOnIdle { click() }
            assertEquals(listOf(MEDBOX), calls)
            capture("busy")
        } finally {
            first.complete(ClearResult.FAILED)
        }
        compose.waitForIdle()
        tag("error").performScrollTo().assertIsDisplayed().assert(hasText("清除失败", substring = true))
        action("confirm").assert(hasText("重试清除"))
        capture("failure")
        compose.runOnIdle { click() }
        assertEquals(listOf(MEDBOX), calls)
        action("confirm").performClick()
        tag("title").assert(hasText("已清除药盒数据"))
        assertEquals(listOf(MEDBOX, MEDBOX), calls)
        assertEquals(0, returns)
    }

    @Test
    fun fullClearIsExplicitAndKeepsExternalFilesAndPrivacySettings() {
        launch()
        option(FOCUS).performClick()
        action("all").performClick()
        assertConfirmation("清除全部本机数据？")
        tag("dialog-impact").assert(hasText("取消所有提醒", substring = true))
            .assert(hasText("锁屏通知内容", substring = true))
            .assert(hasText("今日卡片布局", substring = true))
        assertTrue(calls.isEmpty())
        capture("all")
        action("confirm").performClick()
        tag("title").assert(hasText("已清除全部本机数据"))
        assertEquals(listOf(ALL), calls)
    }

    @Test
    fun resetFailureDoesNotOfferAnotherDestructiveWriteOrShowInternalErrors() {
        launch { throw DataResetFailedException(listOf(IllegalStateException("synthetic-fault"))) }
        option(FOCUS).performClick()
        next()
        action("confirm").performClick()
        tag("title").assert(hasText("已清除专注数据"))
        tag("reset-failed").performScrollTo().assertIsDisplayed()
        tag("confirm").assertDoesNotExist()
        compose.onNodeWithText("synthetic-fault", substring = true).assertDoesNotExist()
        capture("reset")
        action("done").performClick()
        assertEquals(listOf(FOCUS), calls)
        assertEquals(1, returns)
    }

    @Test
    fun narrowDoubleFontKeepsBothImpactSectionsAndConfirmationReachable() {
        launch(narrow = true)
        action("back", scroll = false)
        option(MEDBOX)
        option(FOCUS)
        option(PERIOD).performClick().assertIsSelected()
        capture("narrow")
        tag("impact").performScrollTo().assertIsDisplayed()
        tag("retained").performScrollTo().assertIsDisplayed()
        action("all")
        action("cancel", scroll = false)
        next()
        assertConfirmation("清除经期与症状？")
        tag("dialog-impact").performScrollTo().assertIsDisplayed()
        tag("dialog-retained").performScrollTo().assertIsDisplayed()
        action("dismiss")
        action("confirm")
        capture("narrow-confirm")
        action("dismiss").performClick()
        tag("dialog").assertDoesNotExist()
        assertTrue(calls.isEmpty())
    }

    private fun assertConfirmation(title: String) {
        tag("title").performScrollTo().assertIsDisplayed().assert(hasText(title))
        tag("dialog-retained").assert(hasText("外部备份文件、应用锁和私密显示设置不变", substring = true))
        tag("risk").assert(hasText("清除后无法恢复"))
    }

    private fun option(target: DataClearScope) = action("option-${target.name}")

    private fun next() = action("next", scroll = false).performClick()

    private fun tag(id: String) = compose.onNodeWithTag("clear-$id")

    private fun action(id: String, scroll: Boolean = true): SemanticsNodeInteraction {
        val node = tag(id)
        if (scroll) node.performScrollTo()
        return node.assertIsDisplayed().assertIsEnabled().assertHasClickAction()
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
    }

    private fun launch(
        narrow: Boolean = false,
        execute: suspend (DataClearScope) -> ClearResult = { ClearResult.CLEARED },
    ) {
        compose.setContent {
            val content: @Composable () -> Unit = {
                PillboxTheme {
                    PillboxPageBackground {
                        ClearDataScreen(
                            onBack = { returns++ },
                            onClear = {
                                calls += it
                                execute(it)
                            },
                            modifier = Modifier.safeDrawingPadding(),
                            summary = {
                                when (it) {
                                    MEDBOX -> "25 条服药记录 · 1 组提醒"
                                    PERIOD -> "8 天出血与症状记录"
                                    FOCUS -> "12 段专注记录"
                                    ALL -> null
                                }
                            },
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

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("captureClear") != "true") return
        val source = InstrumentationRegistry.getInstrumentation()
        compose.waitForIdle()
        source.waitForIdleSync()
        SystemClock.sleep(400)
        val frame = checkNotNull(source.uiAutomation.takeScreenshot())
        try {
            val dir = File(source.targetContext.filesDir, "clear-qa").apply { mkdirs() }
            File(dir, "clear-$name.png").outputStream().use {
                check(frame.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            frame.recycle()
        }
    }
}
