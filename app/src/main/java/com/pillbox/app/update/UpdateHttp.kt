package com.pillbox.app.update

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive

internal interface UpdateTransfer {
    suspend fun manifest(endpoint: UpdateEndpoint): String
    suspend fun apk(endpoint: UpdateEndpoint, release: UpdateRelease, receive: (ByteArray, Int) -> Unit)
}

internal class UpdateHttp : UpdateTransfer {
    override suspend fun manifest(endpoint: UpdateEndpoint): String =
        request(endpoint, endpoint.manifestUrl, timeoutSeconds = 12) { connection, checkpoint ->
            val output = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                input.receiveBytes(MAX_MANIFEST_BYTES.toLong(), checkpoint) { bytes, count ->
                    output.write(bytes, 0, count)
                }
            }
            output.toString(Charsets.UTF_8.name())
        }

    override suspend fun apk(
        endpoint: UpdateEndpoint,
        release: UpdateRelease,
        receive: (ByteArray, Int) -> Unit,
    ) = request(endpoint, endpoint.apkUrl(release), timeoutSeconds = 300) { connection, checkpoint ->
        val declaredSize = connection.contentLengthLong
        if (declaredSize >= 0 && declaredSize != release.size) throw InvalidApk()
        val received = connection.inputStream.use { it.receiveBytes(release.size, checkpoint, receive) }
        if (received != release.size) throw InvalidApk()
    }

    private suspend fun <T> request(
        endpoint: UpdateEndpoint,
        address: String,
        timeoutSeconds: Long,
        receive: (HttpsURLConnection, checkpoint: () -> Unit) -> T,
    ): T {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds)
        val context: CoroutineContext = coroutineContext
        val checkpoint = {
            context.ensureActive()
            if (System.nanoTime() >= deadline) throw SocketTimeoutException()
        }
        var url = URL(address)
        repeat(6) {
            checkpoint()
            if (url.protocol != "https" || !endpoint.allowsHost(url.host.lowercase()) ||
                url.userInfo != null || url.port !in setOf(-1, 443)
            ) throw IOException("Unexpected update host")
            val connection = url.openConnection() as HttpsURLConnection
            val timeout = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime()).coerceIn(1, 8000).toInt()
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = timeout
            connection.readTimeout = timeout
            connection.setRequestProperty("Accept-Encoding", "identity")
            try {
                when (connection.responseCode) {
                    HttpURLConnection.HTTP_OK -> return receive(connection, checkpoint)
                    HttpURLConnection.HTTP_NOT_FOUND -> throw UpdateNotPublished()
                    301, 302, 303, 307, 308 -> {
                        val location = connection.getHeaderField("Location") ?: throw IOException("Missing redirect")
                        url = URL(url, location)
                    }
                    else -> throw IOException("Update request failed")
                }
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("Too many update redirects")
    }
}

private fun InputStream.receiveBytes(
    limit: Long,
    checkpoint: () -> Unit,
    receive: (ByteArray, Int) -> Unit,
): Long {
    val buffer = ByteArray(32 * 1024)
    var total = 0L
    while (true) {
        checkpoint()
        val count = read(buffer)
        checkpoint()
        if (count == -1) return total
        total += count
        if (total > limit) throw IOException("Update response exceeds expected size")
        receive(buffer, count)
    }
}
