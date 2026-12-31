package com.pillbox.app.update

import android.graphics.Bitmap
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.pillbox.app.settings.SettingsScreen
import com.pillbox.app.settings.FakeDataOwner
import com.pillbox.app.settings.FakePrivacySettingsStore
import com.pillbox.core.designsystem.theme.PillboxTheme
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class UpdateControlsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun startupOffersDownloadAndInstallationCanResumeAfterPermission() {
        val client = TestClient()
        var attempts = 0
        show(client) {
            attempts++
            if (attempts == 1) InstallHandoff.PermissionRequired else InstallHandoff.Opened
        }
        compose.onNodeWithText("发现新版本 0.3.0").assertIsDisplayed()
        compose.onNodeWithText("GitHub", substring = true).assertDoesNotExist()
        compose.onNodeWithText("CNB", substring = true).assertDoesNotExist()
        assertEquals(0, client.downloads)
        captureUpdateScreen("available")
        click("下载更新")
        compose.onNodeWithText("0.3.0 已下载").assertIsDisplayed()
        click("安装更新")
        compose.onNodeWithText("在系统设置中授权后，返回此页继续安装。").assertIsDisplayed()
        click("安装更新")
        compose.onNodeWithText("请在系统安装界面确认更新。").assertIsDisplayed()
        assertEquals(2, attempts)
    }

    @Test
    fun dismissOnceThenManuallyCheckAgain() {
        val client = TestClient()
        val allowed = mutableStateOf(false)
        show(client, allowed)
        compose.onNodeWithText("下载更新").assertDoesNotExist()
        compose.runOnIdle { allowed.value = true }
        click("稍后再说")
        compose.runOnIdle { allowed.value = false }
        compose.runOnIdle { allowed.value = true }
        compose.onNodeWithText("下载更新").assertDoesNotExist()
        assertEquals(1, client.checks)
        checkFromAbout()
        compose.onNodeWithText("下载更新").assertIsDisplayed()
        assertEquals(2, client.checks)
    }

    @Test
    fun manualCheckJoinsStartupRequestAndReportsCurrentVersion() {
        val gate = CompletableDeferred<Unit>()
        val client = TestClient().apply { holdCheck = gate; status = UpdateStatus.Current }
        show(client)
        compose.onNodeWithText("正在检查更新…").assertDoesNotExist()
        checkFromAbout()
        compose.onNodeWithText("正在检查更新…").assertIsDisplayed()
        compose.runOnIdle { gate.complete(Unit) }
        compose.onNodeWithText("当前已是最新版本。").assertIsDisplayed()
        assertEquals(1, client.checks)
    }

    @Test
    fun longNotesKeepBothActionsVisible() {
        val client = TestClient().apply {
            status = UpdateStatus.Available(release.copy(notes = "新版说明。".repeat(400)))
        }
        show(client)
        compose.onNodeWithText("下载更新").assertIsDisplayed()
        compose.onNodeWithText("稍后再说").assertIsDisplayed()
        click("稍后再说")
        compose.onNode(isDialog()).assertDoesNotExist()
    }

    @Test
    fun incompatibleStartupIsSilentAndManualCheckExplains() {
        val client = TestClient().apply { status = UpdateStatus.Incompatible(release) }
        show(client)
        compose.onNode(isDialog()).assertDoesNotExist()
        checkFromAbout()
        compose.onNodeWithText("设备系统版本过低", substring = true).assertIsDisplayed()
        compose.onNodeWithText("下载更新").assertDoesNotExist()
    }

    @Test
    fun currentStartupDoesNotInterrupt() {
        val client = TestClient().apply { status = UpdateStatus.Current }
        show(client)
        compose.onNode(isDialog()).assertDoesNotExist()
        assertEquals(1, client.checks)
    }

    @Test
    fun checkFailureAndCancelDownloadCanBeRetried() {
        val client = TestClient().apply { failCheck = true; holdDownload = true }
        show(client)
        compose.onNode(isDialog()).assertDoesNotExist()
        checkFromAbout()
        compose.onNodeWithText("无法检查更新，请检查网络后重试。").assertIsDisplayed()
        captureUpdateScreen("failure")
        compose.runOnIdle { client.failCheck = false }
        click("重试检查")
        click("下载更新")
        click("取消下载")
        compose.onNodeWithText("已取消下载。").assertIsDisplayed()
        compose.runOnIdle { client.holdDownload = false }
        click("下载更新")
        compose.onNodeWithText("0.3.0 已下载").assertIsDisplayed()
    }

    private fun show(
        client: UpdateClient,
        allowed: State<Boolean> = mutableStateOf(true),
        onInstall: (File) -> InstallHandoff = { InstallHandoff.Unavailable },
    ) {
        val model = compose.runOnUiThread { UpdateViewModel(client) }
        val privacy = FakePrivacySettingsStore()
        val owner = FakeDataOwner()
        compose.setContent {
            PillboxTheme {
                SettingsScreen(privacy, owner, onBack = {}, onCheckUpdates = model::checkManually)
                UpdateDialog(model, allowed.value, onInstall)
            }
        }
    }

    private fun checkFromAbout() {
        compose.onNodeWithText("关于有时").performScrollTo().performClick()
        click("检查更新")
    }

    private fun click(text: String) =
        compose.onNodeWithText(text).assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).performClick()

    private class TestClient : UpdateClient {
        val release = UpdateRelease("0.3.0", 3, 26, 123, "0".repeat(64), "优化日历与服药记录的显示。")
        var status: UpdateStatus = UpdateStatus.Available(release)
        var checks = 0
        var downloads = 0
        var holdCheck: CompletableDeferred<Unit>? = null
        var failCheck = false
        var holdDownload = false

        override suspend fun check(): CheckedUpdate {
            checks++
            holdCheck?.await()
            if (failCheck) throw IOException()
            return CheckedUpdate(UpdateSource.CNB, status)
        }

        override suspend fun download(update: CheckedUpdate, onProgress: (Int) -> Unit): File {
            downloads++
            if (holdDownload) awaitCancellation()
            return File("synthetic.apk")
        }
    }
}

internal fun captureUpdateScreen(name: String) {
    if (InstrumentationRegistry.getArguments().getString("captureUpdateScreens") != "true") return
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val screenshot = instrumentation.uiAutomation.takeScreenshot() ?: return
    File(instrumentation.targetContext.cacheDir, "update-$name.png").outputStream().use {
        screenshot.compress(Bitmap.CompressFormat.PNG, 100, it)
    }
}
