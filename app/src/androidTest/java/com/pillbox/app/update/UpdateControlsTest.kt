package com.pillbox.app.update

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.pillbox.core.designsystem.theme.PillboxTheme
import java.io.File
import java.io.IOException
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class UpdateControlsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun sourceSelectionCheckDownloadPermissionAndInstallRetry() {
        val client = TestClient()
        val changes = mutableListOf<UpdateSource>()
        var attempts = 0
        show(client, { changes += it }) {
            attempts++
            if (attempts == 1) InstallHandoff.PermissionRequired else InstallHandoff.Opened
        }
        compose.onNodeWithText("当前版本 0.2.0").assertExists()
        compose.onNodeWithText("GitHub").assertIsSelected()
        click("CNB 国内镜像")
        compose.onNodeWithText("CNB 国内镜像").assertIsSelected().assertHeightIsAtLeast(48.dp)
        assertEquals(listOf(UpdateSource.CNB), changes)
        click("检查更新")
        compose.onNodeWithText("发现新版本 0.3.0").performScrollTo().assertExists()
        capture("available")
        click("下载更新")
        compose.onNodeWithText("0.3.0 已下载").performScrollTo().assertExists()
        click("安装更新")
        compose.onNodeWithText("在系统设置中授权后，返回此页继续安装。").performScrollTo().assertExists()
        click("安装更新")
        compose.onNodeWithText("请在系统安装界面确认更新。").performScrollTo().assertExists()
        assertEquals(2, attempts)
    }

    @Test
    fun checkFailureAndCancelDownloadCanBeRetried() {
        val client = TestClient().apply { failCheck = true; holdDownload = true }
        show(client)
        click("检查更新")
        compose.onNodeWithText("无法检查更新，请检查网络后重试。").performScrollTo().assertExists()
        capture("failure")
        compose.runOnIdle { client.failCheck = false }
        click("重试检查")
        click("下载更新")
        click("取消下载")
        compose.onNodeWithText("已取消下载。").performScrollTo().assertExists()
        compose.runOnIdle { client.holdDownload = false }
        click("下载更新")
        compose.onNodeWithText("0.3.0 已下载").performScrollTo().assertExists()
    }

    private fun show(
        client: UpdateClient,
        onSourceChanged: (UpdateSource) -> Unit = {},
        onInstall: (File) -> InstallHandoff = { InstallHandoff.Unavailable },
    ) {
        compose.setContent {
            PillboxTheme {
                Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
                    UpdateControls("0.2.0", client, UpdateSource.GITHUB, onSourceChanged, onInstall)
                }
            }
        }
    }

    private fun click(text: String) =
        compose.onNodeWithText(text).performScrollTo().assertHeightIsAtLeast(48.dp).performClick()

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("captureUpdateScreens") != "true") return
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val screenshot = instrumentation.uiAutomation.takeScreenshot() ?: return
        File(instrumentation.targetContext.cacheDir, "update-$name.png").outputStream().use {
            screenshot.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private class TestClient : UpdateClient {
        override val sources = UpdateSource.entries
        var failCheck = false
        var holdDownload = false

        override suspend fun check(preferred: UpdateSource): CheckedUpdate {
            if (failCheck) throw IOException()
            val release = UpdateRelease("0.3.0", 3, 26, 123, "0".repeat(64), "优化日历与服药记录的显示。")
            return CheckedUpdate(preferred, UpdateStatus.Available(release))
        }

        override suspend fun download(update: CheckedUpdate, onProgress: (Int) -> Unit): File {
            if (holdDownload) awaitCancellation()
            return File("synthetic.apk")
        }
    }
}
