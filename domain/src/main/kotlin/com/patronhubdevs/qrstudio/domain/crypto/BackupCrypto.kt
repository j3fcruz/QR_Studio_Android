package com.patronhubdevs.qrstudio.domain.crypto

import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

sealed interface BackupDecryptResult {
    class Ok(val plaintext: ByteArray) : BackupDecryptResult
    /** Wrong password OR modified file: AES-GCM cannot (and must not) tell them apart. */
    data object BadPasswordOrTampered : BackupDecryptResult
    data object NotEncrypted : BackupDecryptResult
    data class Unsupported(val reason: String) : BackupDecryptResult
}

/**
 * Password-based authenticated encryption for backup files, built only from standard JCE primitives:
 * PBKDF2-HMAC-SHA256 (random 128-bit salt) derives a 256-bit key; AES-256-GCM (random 96-bit IV, 128-bit tag) encrypts.
 *
 * Layout: MAGIC "QSB1" | version 1 | kdf id 1 | iterations (u32 BE) | salt[16] | iv[12] | ciphertext || tag
 * The whole header is authenticated as GCM associated data, so changing any header byte makes decryption fail.
 * Nothing about this design is novel; it should still be reviewed by a cryptography specialist before a public release.
 */
object BackupCrypto {
    private val MAGIC = byteArrayOf('Q'.code.toByte(), 'S'.code.toByte(), 'B'.code.toByte(), '1'.code.toByte())
    private const val VERSION: Byte = 1
    private const val KDF_PBKDF2_SHA256: Byte = 1
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val HEADER_BYTES = 4 + 1 + 1 + 4 + SALT_BYTES + IV_BYTES

    const val DEFAULT_ITERATIONS = 600_000
    const val MIN_ITERATIONS = 100_000
    /** Upper bound so a tampered header cannot make decryption burn minutes of CPU before authentication fails. */
    const val MAX_ITERATIONS = 2_000_000
    const val MIN_PASSWORD_LENGTH = 10

    fun isEncrypted(bytes: ByteArray): Boolean =
        bytes.size >= MAGIC.size && MAGIC.indices.all { bytes[it] == MAGIC[it] }

    fun passwordProblem(password: CharArray): String? = when {
        password.size < MIN_PASSWORD_LENGTH -> "Use at least $MIN_PASSWORD_LENGTH characters."
        password.all { it == password[0] } -> "Use a password that is not one repeated character."
        else -> null
    }

    fun encrypt(
        plaintext: ByteArray,
        password: CharArray,
        iterations: Int = DEFAULT_ITERATIONS,
        random: SecureRandom = SecureRandom(),
    ): ByteArray {
        require(passwordProblem(password) == null) { "password too weak" }
        require(iterations in MIN_ITERATIONS..MAX_ITERATIONS) { "iterations out of range" }
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val header = ByteBuffer.allocate(HEADER_BYTES).put(MAGIC).put(VERSION).put(KDF_PBKDF2_SHA256).putInt(iterations).put(salt).put(iv).array()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deriveKey(password, salt, iterations), GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(header)
        return header + cipher.doFinal(plaintext)
    }

    fun decrypt(blob: ByteArray, password: CharArray): BackupDecryptResult {
        if (!isEncrypted(blob)) return BackupDecryptResult.NotEncrypted
        if (blob.size < HEADER_BYTES + TAG_BITS / 8) return BackupDecryptResult.Unsupported("The file is truncated.")
        val buf = ByteBuffer.wrap(blob)
        buf.position(MAGIC.size)
        val version = buf.get()
        val kdf = buf.get()
        if (version != VERSION) return BackupDecryptResult.Unsupported("This backup was made by a different version of the app.")
        if (kdf != KDF_PBKDF2_SHA256) return BackupDecryptResult.Unsupported("Unsupported key-derivation method.")
        val iterations = buf.int
        if (iterations !in MIN_ITERATIONS..MAX_ITERATIONS) return BackupDecryptResult.Unsupported("The file header is invalid.")
        val salt = ByteArray(SALT_BYTES).also(buf::get)
        val iv = ByteArray(IV_BYTES).also(buf::get)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, deriveKey(password, salt, iterations), GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(blob, 0, HEADER_BYTES)
            BackupDecryptResult.Ok(cipher.doFinal(blob, HEADER_BYTES, blob.size - HEADER_BYTES))
        } catch (e: GeneralSecurityException) {
            BackupDecryptResult.BadPasswordOrTampered
        }
    }

    private fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}
