package com.pillbox.app.update

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UpdateServiceTest {
    @get:Rule val cache = TemporaryFolder()

    private val bytes = "synthetic APK".encodeToByteArray()
    private val identity = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()
    private val manifest = """{"schema":1,"versionName":"0.3.0","versionCode":3,"minSdk":26,"size":${bytes.size},"sha256":"$identity","notes":"测试"}"""
    private val endpoints = UpdateEndpoint.configured("example/Interlude")

    @Test
    fun missingMirrorConfigurationUsesGithub() {
        assertEquals(listOf(UpdateSource.GITHUB), UpdateEndpoint.configured("").map { it.source })
    }

    @Test
    fun checksCnbAndFallsBackOnInvalidManifest() = runBlocking {
        val transfer = FakeTransfer { if (it == UpdateSource.CNB) "invalid" else manifest }
        assertEquals(UpdateSource.GITHUB, service(transfer).check().source)
        assertEquals(listOf(UpdateSource.CNB, UpdateSource.GITHUB), transfer.checks)
    }

    @Test
    fun currentCnbManifestDoesNotFallBackOrDowngrade() = runBlocking {
        val transfer = FakeTransfer { manifest.replace("\"versionCode\":3", "\"versionCode\":1") }
        assertEquals(CheckedUpdate(UpdateSource.CNB, UpdateStatus.Current), service(transfer).check())
        assertEquals(listOf(UpdateSource.CNB), transfer.checks)
    }

    @Test
    fun missingManifestsHaveTheirOwnResultAndIncompatibleVersionCannotDownload() {
        val missing = FakeTransfer { throw UpdateNotPublished() }
        assertThrows(UpdateNotPublished::class.java) { runBlocking { service(missing).check() } }
        val incompatible = FakeTransfer { manifest.replace("\"minSdk\":26", "\"minSdk\":36") }
        assertTrue(runBlocking { service(incompatible).check().status } is UpdateStatus.Incompatible)
        assertTrue(incompatible.downloads.isEmpty())
    }

    @Test
    fun mirrorsMustMatchTheCheckedApkAndLeaveNoPartialFile() = runBlocking {
        val transfer = FakeTransfer { manifest }
        transfer.payload = { source -> if (source == UpdateSource.CNB) ByteArray(bytes.size) else bytes }
        var verified = 0
        val client = service(transfer) { file, release ->
            assertEquals(identity, release.sha256)
            assertArrayEquals(bytes, file.readBytes())
            verified++
        }
        val checked = client.check()
        val downloaded = client.download(checked) {}
        assertEquals(listOf(UpdateSource.CNB, UpdateSource.GITHUB), transfer.downloads)
        assertEquals(listOf(downloaded), cache.root.listFiles()?.toList())
        assertEquals(1, verified)
    }

    @Test
    fun rejectsUntrustedApkBeforeHandoffAndPreservesRetry() = runBlocking {
        val transfer = FakeTransfer { manifest }
        var reject = true
        val client = service(transfer) { _, _ -> if (reject) throw RejectedApk() }
        val checked = client.check()
        assertThrows(RejectedApk::class.java) { runBlocking { client.download(checked) {} } }
        assertEquals(listOf(UpdateSource.CNB), transfer.downloads)
        assertTrue(cache.root.listFiles().orEmpty().isEmpty())
        reject = false
        assertTrue(client.download(checked) {}.isFile)
    }

    @Test
    fun rejectsTruncatedOrMalformedValuesAndCrossOriginPaths() {
        assertThrows(InvalidRelease::class.java) { UpdateRelease.parse(manifest.dropLast(1)) }
        assertThrows(InvalidRelease::class.java) { UpdateRelease.parse(manifest.replace("\"versionCode\":3", "\"versionCode\":\"3\"")) }
        assertThrows(InvalidRelease::class.java) { UpdateRelease.parse(manifest.replace("0.3.0", "0.3.0/../../")) }
        assertEquals("https://github.com/yingjiedev/PILLBOX/releases/latest/download/latest.json", endpoints[1].manifestUrl)
    }

    @Test
    fun downloadAndSaveUseTheSameInterludeFilenameOnBothSources() {
        val release = UpdateRelease.parse(manifest.replace("0.3.0", "1.12.30"))
        val name = "Interlude-v1.12.30.apk"
        assertEquals("https://cnb.cool/example/Interlude/-/releases/download/v1.12.30/$name", endpoints[0].apkUrl(release))
        assertEquals("https://github.com/yingjiedev/PILLBOX/releases/download/v1.12.30/$name", endpoints[1].apkUrl(release))
        val update = CheckedUpdate(UpdateSource.CNB, UpdateStatus.Available(release))
        assertEquals(name, UpdateUiState.Ready(update, cache.newFile()).name)
    }

    private fun service(transfer: UpdateTransfer, verifier: (File, UpdateRelease) -> Unit = { _, _ -> }) =
        AppUpdateService(2, 35, endpoints, cache.root, verifier, transfer)

    private class FakeTransfer(private val respond: (UpdateSource) -> String) : UpdateTransfer {
        val checks = mutableListOf<UpdateSource>()
        val downloads = mutableListOf<UpdateSource>()
        var payload: (UpdateSource) -> ByteArray = { "synthetic APK".encodeToByteArray() }

        override suspend fun manifest(endpoint: UpdateEndpoint): String {
            checks += endpoint.source
            return respond(endpoint.source)
        }

        override suspend fun apk(endpoint: UpdateEndpoint, release: UpdateRelease, receive: (ByteArray, Int) -> Unit) {
            downloads += endpoint.source
            val bytes = payload(endpoint.source)
            if (bytes.size.toLong() != release.size) throw IOException("Incomplete download")
            receive(bytes, bytes.size)
        }
    }
}
