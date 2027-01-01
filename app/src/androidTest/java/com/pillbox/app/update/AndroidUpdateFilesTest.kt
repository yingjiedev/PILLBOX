package com.pillbox.app.update

import android.content.ContentUris
import android.provider.MediaStore
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test

@SdkSuppress(minSdkVersion = 29)
class AndroidUpdateFilesTest {
    @Test
    fun publishesCompleteDownloadsWithoutOverwritingOrLeavingFailedEntries() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val resolver = context.contentResolver
        val files = AndroidUpdateFiles(resolver)
        val downloads = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val apk = File.createTempFile("update-test-", ".apk", context.cacheDir)
        val columns = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME)
        fun entries() = resolver.query(
            downloads, columns, "${columns[1]} LIKE ?", arrayOf("${apk.nameWithoutExtension}%"), null,
        )!!.use { cursor ->
            buildMap {
                while (cursor.moveToNext()) {
                    put(cursor.getString(1), ContentUris.withAppendedId(downloads, cursor.getLong(0)))
                }
            }
        }
        try {
            apk.writeText("one")
            val first = files.saveToDownloads(apk, apk.name)
            apk.writeText("two")
            val second = files.saveToDownloads(apk, apk.name)
            assertNotEquals(first, second)
            apk.delete()
            assertThrows(IOException::class.java) { files.saveToDownloads(apk, apk.name) }
            val saved = entries()
            assertEquals(setOf(first, second), saved.keys)
            for ((name, content) in listOf(first to "one", second to "two")) {
                val uri = saved.getValue(name)
                assertEquals(APK_MIME_TYPE, resolver.getType(uri))
                assertArrayEquals(content.encodeToByteArray(), resolver.openInputStream(uri)!!.use { it.readBytes() })
            }
        } finally {
            apk.delete()
            entries().values.forEach { resolver.delete(it, null, null) }
        }
    }
}
