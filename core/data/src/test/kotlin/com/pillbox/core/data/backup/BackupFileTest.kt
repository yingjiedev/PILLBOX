package com.pillbox.core.data.backup

import java.io.InputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupFileTest {
    private val secret = "测试专用-Example-042".toCharArray()
    private val content = "合成样例 2027-01-25".toByteArray()

    @Test
    fun repeatedExportsUseDifferentFilesAndOpenWithTheSamePassword() {
        val bytes = BackupFile.encrypt(content, secret)
        val second = BackupFile.encrypt(content, secret)
        assertFalse(bytes.contentEquals(second))
        assertArrayEquals(content, BackupFile.decrypt(bytes.inputStream(), secret))
        assertArrayEquals(content, BackupFile.decrypt(second.inputStream(), secret))
    }

    @Test
    fun wrongPasswordOrIncompleteDocumentNeverReturnsPartialContent() {
        val bytes = BackupFile.encrypt(content, secret)
        fun failure(input: ByteArray, pass: CharArray = secret) = assertThrows(BackupFile.Invalid::class.java) {
            BackupFile.decrypt(input.inputStream(), pass)
        }.reason
        assertEquals(BackupFile.Reason.CANNOT_OPEN, failure(bytes, "other".toCharArray()))
        assertEquals(BackupFile.Reason.CANNOT_OPEN, failure(bytes.copyOf(bytes.size - 1)))
        assertEquals(BackupFile.Reason.CANNOT_OPEN, failure(bytes + byteArrayOf(1)))
        assertEquals(BackupFile.Reason.UNKNOWN_FILE, failure(byteArrayOf(0)))
        assertEquals(BackupFile.Reason.VERSION_UNSUPPORTED, failure(bytes.clone().also { it[7] = 2 }))
    }

    @Test
    fun sourceWithNoDeclaredLengthIsBoundedBeforeDecoding() {
        val tooLarge = object : InputStream() {
            override fun read() = 1
            override fun read(b: ByteArray, off: Int, len: Int) = len
        }
        assertEquals(BackupFile.Reason.TOO_LARGE, assertThrows(BackupFile.Invalid::class.java) {
            BackupFile.decrypt(tooLarge, secret)
        }.reason)
    }
}
