package com.pillbox.core.data.backup

import java.io.InputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** 版本 1 固定派生参数，避免由外部文件指定计算成本。头部一并认证。 */
object BackupFile {
    private const val MAGIC = 0x50425846 // PBXF
    private const val VERSION = 1
    private const val SALT_BYTES = 16
    private const val NONCE_BYTES = 12
    private const val TAG_BYTES = 16
    private const val HEADER_BYTES = 8 + SALT_BYTES + NONCE_BYTES
    private const val MAX_CONTENT = BackupCodec.MAX_PLAINTEXT_BYTES
    private const val MAX_FILE = HEADER_BYTES + MAX_CONTENT + TAG_BYTES
    private const val ROUNDS = 600_000

    enum class Reason { UNKNOWN_FILE, VERSION_UNSUPPORTED, CANNOT_OPEN, TOO_LARGE }

    class Invalid(val reason: Reason) : Exception()

    /** 调用方在工作线程执行，并在完成或取消后擦除口令及明文。 */
    fun encrypt(content: ByteArray, password: CharArray): ByteArray {
        require(content.isNotEmpty() && content.size <= MAX_CONTENT)
        require(password.isNotEmpty())
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val file = ByteArray(HEADER_BYTES + content.size + TAG_BYTES)
        ByteBuffer.wrap(file).putInt(MAGIC).putInt(VERSION).put(salt).put(nonce)
        val cipher = cipher(Cipher.ENCRYPT_MODE, password, salt, nonce)
        cipher.updateAAD(file, 0, HEADER_BYTES)
        cipher.doFinal(content, 0, content.size, file, HEADER_BYTES)
        return file
    }

    /** 读取长度未知的系统文件。只有验证全部通过，才向解析器交付明文。 */
    fun decrypt(source: InputStream, password: CharArray): ByteArray {
        val file = readBounded(source)
        if (file.size < 8) throw Invalid(Reason.UNKNOWN_FILE)
        val input = ByteBuffer.wrap(file)
        if (input.int != MAGIC) throw Invalid(Reason.UNKNOWN_FILE)
        if (input.int != VERSION) throw Invalid(Reason.VERSION_UNSUPPORTED)
        if (file.size <= HEADER_BYTES + TAG_BYTES || password.isEmpty()) throw Invalid(Reason.CANNOT_OPEN)
        val salt = ByteArray(SALT_BYTES).also { input.get(it) }
        val nonce = ByteArray(NONCE_BYTES).also { input.get(it) }
        return try {
            val cipher = cipher(Cipher.DECRYPT_MODE, password, salt, nonce)
            cipher.updateAAD(file, 0, HEADER_BYTES)
            cipher.doFinal(file, HEADER_BYTES, file.size - HEADER_BYTES)
        } catch (_: GeneralSecurityException) {
            throw Invalid(Reason.CANNOT_OPEN)
        }
    }

    private fun cipher(mode: Int, password: CharArray, salt: ByteArray, nonce: ByteArray): Cipher {
        val spec = PBEKeySpec(password, salt, ROUNDS, 256)
        val key = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(8 * TAG_BYTES, nonce))
            }
        } finally {
            key.fill(0)
        }
    }

    private fun readBounded(input: InputStream): ByteArray {
        var bytes = ByteArray(8192)
        var size = 0
        while (true) {
            if (size == bytes.size) {
                if (size == MAX_FILE) {
                    if (input.read() != -1) throw Invalid(Reason.TOO_LARGE)
                    return bytes
                }
                bytes = bytes.copyOf(minOf(MAX_FILE, size * 2))
            }
            val read = input.read(bytes, size, bytes.size - size)
            if (read < 0) return bytes.copyOf(size)
            if (read == 0) throw Invalid(Reason.CANNOT_OPEN)
            size += read
        }
    }
}
