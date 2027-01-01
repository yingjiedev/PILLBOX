package com.pillbox.app.update

import android.Manifest
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.requestFocus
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
class UpdateControlsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun updateOpensOnlyTheDownloadsListOnRequest() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        assertFalse(Manifest.permission.REQUEST_INSTALL_PACKAGES in info.requestedPermissions.orEmpty())
        val client = TestClient()
        var opened: Intent? = null
        show(client, save = { _, name -> name.replace(".apk", " (1).apk") }) {
            opened = it
            throw ActivityNotFoundException()
        }
        compose.onNodeWithText("发现新版本").assertIsDisplayed()
        compose.onNodeWithText("有时 0.3.0", substring = true).assertIsDisplayed()
        compose.onNodeWithText("GitHub", substring = true).assertDoesNotExist()
        compose.onNodeWithText("CNB", substring = true).assertDoesNotExist()
        assertEquals(0, client.downloads)
        captureUpdateScreen("available")
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
        compose.onNodeWithText("下载更新").requestFocus().assertIsFocused()
        click("下载更新")
        compose.waitUntilExactlyOneExists(hasText("打开下载列表"), 5_000)
        compose.onNodeWithText("Interlude-v0.3.0 (1).apk").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("安装更新").assertDoesNotExist()
        assertNull(opened)
        captureUpdateScreen("saved")
        click("打开下载列表")
        assertEquals(DownloadManager.ACTION_VIEW_DOWNLOADS, opened?.action)
        assertNull(opened?.data)
        assertNull(opened?.type)
        compose.onNodeWithText("无法打开下载列表，请手动打开文件管理器。").performScrollTo().assertIsDisplayed()
        captureUpdateScreen("unavailable")
        click("关闭")
        compose.onNode(isDialog()).assertDoesNotExist()
    }

    @Test
    fun failedSaveCanUseAnotherDestinationWithoutDownloadingAgain() {
        val client = TestClient()
        val model = show(client, save = { _, _ -> throw IOException() })
        click("下载更新")
        compose.waitUntilExactlyOneExists(hasText("保存安装包"), 5_000)
        compose.onNodeWithText("保存失败，请检查存储空间或另选位置。").assertIsDisplayed()
        compose.runOnIdle { model.saveDocument { "update.apk" } }
        compose.waitUntilExactlyOneExists(hasText("update.apk"), 5_000)
        compose.onNodeWithText("打开下载列表").assertDoesNotExist()
        assertEquals(1, client.downloads)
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
        compose.onNodeWithText("保存安装包").assertIsDisplayed()
        click("稍后再说")
    }

    private fun show(
        client: UpdateClient,
        allowed: State<Boolean> = mutableStateOf(true),
        save: ((File, String) -> String)? = null,
        onOpenDownloads: (Intent) -> Unit = { error("Unexpected launch") },
    ): UpdateViewModel {
        val model = compose.runOnUiThread { UpdateViewModel(client, save) }
        val privacy = FakePrivacySettingsStore()
        val owner = FakeDataOwner()
        compose.setContent {
            PillboxTheme {
                SettingsScreen(privacy, owner, onBack = {}, onCheckUpdates = model::checkManually)
                UpdateDialog(model, allowed.value, onOpenDownloads)
            }
        }
        return model
    }

    private fun checkFromAbout() {
        compose.onNodeWithText("关于有时").performScrollTo().performClick()
        click("检查更新")
    }

    private fun click(text: String) =
        compose.onNodeWithText(text).assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).performClick()

    private class TestClient : UpdateClient {
        val release = UpdateRelease("0.3.0", 3, 26, 9_000_000, "0".repeat(64), "优化日历与服药记录的显示。")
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
            return File.createTempFile("synthetic-", ".apk", InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)
        }
    }
}

internal fun captureUpdateScreen(name: String) {
    if (InstrumentationRegistry.getArguments().getString("captureUpdateScreens") != "true") return
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    // Wait for Android's window animation after Compose has settled.
    instrumentation.waitForIdleSync()
    android.os.SystemClock.sleep(450)
    val screenshot = instrumentation.uiAutomation.takeScreenshot() ?: return
    File(instrumentation.targetContext.cacheDir, "update-$name.png").outputStream().use {
        screenshot.compress(Bitmap.CompressFormat.PNG, 100, it)
    }
}
