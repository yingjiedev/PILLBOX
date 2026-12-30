package com.pillbox.app.update

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal interface UpdateClient {
    val sources: List<UpdateSource>
    suspend fun check(preferred: UpdateSource): CheckedUpdate
    suspend fun download(update: CheckedUpdate, onProgress: (Int) -> Unit): File
}

internal class AppUpdateService(
    private val installedCode: Long,
    private val deviceApi: Int,
    private val endpoints: List<UpdateEndpoint>,
    private val directory: File,
    private val verifyApk: (File, UpdateRelease) -> Unit,
    private val transfer: UpdateTransfer = UpdateHttp(),
) : UpdateClient {
    override val sources = endpoints.map { it.source }

    override suspend fun check(preferred: UpdateSource): CheckedUpdate = withContext(Dispatchers.IO) {
        var failure: IOException = UpdateNotPublished()
        for (endpoint in ordered(preferred)) {
            ensureActive()
            try {
                val release = UpdateRelease.parse(transfer.manifest(endpoint))
                ensureActive()
                return@withContext CheckedUpdate(endpoint.source, release.compareWith(installedCode, deviceApi))
            } catch (error: IOException) {
                if (error !is UpdateNotPublished) failure = error
            }
        }
        throw failure
    }

    override suspend fun download(update: CheckedUpdate, onProgress: (Int) -> Unit): File =
        withContext(Dispatchers.IO) {
            val release = (update.status as UpdateStatus.Available).release
            if (!directory.mkdirs() && !directory.isDirectory) throw UpdateStorageFailure()
            val oldest = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(24)
            directory.listFiles()?.filter { it.lastModified() < oldest }?.forEach { it.delete() }

            var failure: IOException = IOException("Update download failed")
            for (endpoint in ordered(update.source)) {
                ensureActive()
                onProgress(0)
                val partial = try {
                    File.createTempFile("pillbox-", ".part", directory)
                } catch (error: IOException) {
                    throw UpdateStorageFailure(error)
                }
                try {
                    return@withContext saveApk(endpoint, release, partial, onProgress)
                } catch (error: RejectedApk) {
                    throw error
                } catch (error: IOException) {
                    if (error is UpdateStorageFailure) throw error
                    if (error is InvalidApk || failure !is InvalidApk) failure = error
                } finally {
                    partial.delete()
                }
            }
            throw failure
        }

    private suspend fun saveApk(
        endpoint: UpdateEndpoint,
        release: UpdateRelease,
        partial: File,
        onProgress: (Int) -> Unit,
    ): File {
        val hash = MessageDigest.getInstance("SHA-256")
        var received = 0L
        var previous = 0
        val output = try {
            partial.outputStream()
        } catch (error: IOException) {
            throw UpdateStorageFailure(error)
        }
        try {
            transfer.apk(endpoint, release) { bytes, count ->
                received += count
                if (received > release.size) throw InvalidApk()
                try {
                    output.write(bytes, 0, count)
                } catch (error: IOException) {
                    throw UpdateStorageFailure(error)
                }
                hash.update(bytes, 0, count)
                val progress = (received * 100 / release.size).toInt()
                if (progress != previous) {
                    previous = progress
                    onProgress(progress)
                }
            }
        } finally {
            try {
                output.close()
            } catch (error: IOException) {
                throw UpdateStorageFailure(error)
            }
        }
        if (received != release.size || hash.digest().toHexString() != release.sha256) throw InvalidApk()
        kotlin.coroutines.coroutineContext.ensureActive()
        // PackageManager requires an APK filename when it parses an archive.
        val apk = File(directory, "${partial.nameWithoutExtension}.apk")
        if (!partial.renameTo(apk)) throw UpdateStorageFailure()
        try {
            verifyApk(apk, release)
            kotlin.coroutines.coroutineContext.ensureActive()
            return apk
        } catch (error: Exception) {
            apk.delete()
            throw error
        }
    }

    private fun ordered(preferred: UpdateSource): List<UpdateEndpoint> =
        endpoints.sortedByDescending { it.source == preferred }
}

internal class InvalidApk(cause: Throwable? = null) : IOException(cause)

internal class RejectedApk(cause: Throwable? = null) : IOException(cause)

internal class UpdateStorageFailure(cause: Throwable? = null) : IOException(cause)
