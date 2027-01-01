package com.pillbox.app.update

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.annotation.RequiresApi
import java.io.File
import java.io.IOException

internal const val APK_MIME_TYPE = "application/vnd.android.package-archive"

/** Only export the verified APK. The user opens it separately in their file manager. */
internal class AndroidUpdateFiles(private val resolver: ContentResolver) {
    @RequiresApi(Build.VERSION_CODES.Q)
    fun saveToDownloads(apk: File, name: String): String {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, APK_MIME_TYPE)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Cannot create download")
        try {
            copy(apk, uri)
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            if (resolver.update(uri, values, null, null) != 1) throw IOException("Cannot publish download")
        } catch (error: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw error
        }
        // MediaStore can rename a download when a file with the same name exists.
        return displayName(uri) ?: name
    }

    fun saveDocument(apk: File, uri: Uri): String {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) throw IOException("Invalid destination")
        copy(apk, uri)
        return displayName(uri).orEmpty()
    }

    private fun copy(apk: File, uri: Uri) {
        apk.inputStream().use { input ->
            val output = resolver.openOutputStream(uri) ?: throw IOException("Cannot open destination")
            val written = output.use { input.copyTo(it) }
            if (written == 0L || written != apk.length()) throw IOException("Incomplete copy")
        }
    }

    private fun displayName(uri: Uri): String? = try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    } catch (_: RuntimeException) {
        null
    }
}
