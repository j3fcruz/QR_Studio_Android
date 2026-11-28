package com.patronhubdevs.qrstudio.domain

import com.patronhubdevs.qrstudio.domain.crypto.BackupCrypto
import com.patronhubdevs.qrstudio.domain.crypto.BackupDecryptResult
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class BackupCryptoTest {
    private val pw = "correct horse battery".toCharArray()
    private val iter = BackupCrypto.MIN_ITERATIONS // keeps the suite fast; production default is 600,000
    private val secret = "WIFI:T:WPA;S:Home;P:SuperSecretPassw0rd;;"

    private fun enc(data: ByteArray = secret.toByteArray(), p: CharArray = pw) = BackupCrypto.encrypt(data, p, iterations = iter)
    private fun dec(blob: ByteArray, p: CharArray = pw) = BackupCrypto.decrypt(blob, p)
    private fun ok(r: BackupDecryptResult) = (r as BackupDecryptResult.Ok).plaintext

    @Test fun roundTrip_includingUnicodeAndEmpty() {
        val data = "Zürich ✓ 😀 \"quotes\" \n newline".toByteArray()
        assertArrayEquals(data, ok(dec(enc(data))))
        assertArrayEquals(ByteArray(0), ok(dec(enc(ByteArray(0)))))
        assertArrayEquals(ByteArray(300_000) { (it % 251).toByte() }, ok(dec(enc(ByteArray(300_000) { (it % 251).toByte() }))))
    }

    @Test fun fileIsRecognisedAndContainsNoPlaintext() {
        val blob = enc()
        assertTrue(BackupCrypto.isEncrypted(blob)); assertFalse(BackupCrypto.isEncrypted("{\"format\":1}".toByteArray())); assertFalse(BackupCrypto.isEncrypted(ByteArray(0)))
        assertEquals("QSB1", String(blob, 0, 4))
        assertFalse(String(blob, Charsets.ISO_8859_1).contains("SuperSecretPassw0rd")); assertFalse(String(blob, Charsets.ISO_8859_1).contains("WIFI"))
    }

    @Test fun everyEncryptionIsDifferent_soSaltAndIvAreFresh() {
        val a = enc(); val b = enc()
        assertFalse(a.contentEquals(b))
        assertFalse("salt must differ", a.copyOfRange(10, 26).contentEquals(b.copyOfRange(10, 26)))
        assertFalse("iv must differ", a.copyOfRange(26, 38).contentEquals(b.copyOfRange(26, 38)))
    }

    @Test fun wrongOrSimilarPassword_isRejected_withoutRevealingWhichPartWasWrong() {
        val blob = enc()
        assertEquals(BackupDecryptResult.BadPasswordOrTampered, dec(blob, "correct horse batterY".toCharArray()))
        assertEquals(BackupDecryptResult.BadPasswordOrTampered, dec(blob, "".toCharArray()))
        assertEquals(BackupDecryptResult.BadPasswordOrTampered, dec(blob, "wrong password entirely".toCharArray()))
    }

    @Test fun flippingAnySingleByte_neverDecrypts() {
        val blob = enc()
        for (i in blob.indices) {
            val bad = blob.copyOf().also { it[i] = (it[i].toInt() xor 0x01).toByte() }
            val r = dec(bad)
            assertFalse("byte $i was accepted", r is BackupDecryptResult.Ok)
            if (i >= 10) assertEquals("byte $i (salt, iv, ciphertext or tag)", BackupDecryptResult.BadPasswordOrTampered, r)
        }
    }

    @Test fun headerFieldChanges_areAuthenticatedOrRejected() {
        val blob = enc()
        fun withIterations(n: Int) = blob.copyOf().also { ByteBuffer.wrap(it).putInt(6, n) }
        assertTrue("absurd iteration count must be refused up front, not computed", dec(withIterations(Int.MAX_VALUE)) is BackupDecryptResult.Unsupported)
        assertTrue(dec(withIterations(1)) is BackupDecryptResult.Unsupported)
        assertTrue(dec(withIterations(-5)) is BackupDecryptResult.Unsupported)
        assertEquals("a plausible but different count changes the key and the AAD", BackupDecryptResult.BadPasswordOrTampered, dec(withIterations(iter + 1)))
        assertTrue(dec(blob.copyOf().also { it[4] = 2 }) is BackupDecryptResult.Unsupported)
        assertTrue(dec(blob.copyOf().also { it[5] = 9 }) is BackupDecryptResult.Unsupported)
    }

    @Test fun truncationAndExtension_areRejected_neverThrow() {
        val blob = enc()
        for (len in listOf(0, 1, 3, 4, 5, 9, 37, 38, 39, 53, blob.size - 1)) assertFalse("len $len", dec(blob.copyOf(len)) is BackupDecryptResult.Ok)
        assertEquals(BackupDecryptResult.BadPasswordOrTampered, dec(blob + byteArrayOf(0)))
    }

    @Test fun plainTextAndGarbage_areNotMistakenForBackups() {
        assertEquals(BackupDecryptResult.NotEncrypted, dec("{\"format\":\"x\"}".toByteArray()))
        assertEquals(BackupDecryptResult.NotEncrypted, dec(ByteArray(0)))
        assertTrue(dec("QSB1".toByteArray()) is BackupDecryptResult.Unsupported)
    }

    @Test fun weakPasswordsAreRefused_andBoundsAreEnforced() {
        assertNotNull(BackupCrypto.passwordProblem("short".toCharArray())); assertNotNull(BackupCrypto.passwordProblem("aaaaaaaaaaaaaa".toCharArray()))
        assertNull(BackupCrypto.passwordProblem("a decent passphrase".toCharArray()))
        assertThrows(IllegalArgumentException::class.java) { BackupCrypto.encrypt(byteArrayOf(1), "short".toCharArray(), iterations = iter) }
        assertThrows(IllegalArgumentException::class.java) { BackupCrypto.encrypt(byteArrayOf(1), pw, iterations = BackupCrypto.MIN_ITERATIONS - 1) }
        assertThrows(IllegalArgumentException::class.java) { BackupCrypto.encrypt(byteArrayOf(1), pw, iterations = BackupCrypto.MAX_ITERATIONS + 1) }
        assertTrue(BackupCrypto.DEFAULT_ITERATIONS >= 600_000)
    }

    @Test fun callersPasswordArrayIsNotModified() {
        val p = "keep this intact please".toCharArray(); val copy = p.copyOf()
        enc(p = p); assertArrayEquals(copy, p)
    }
}
