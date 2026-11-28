package com.patronhubdevs.qrstudio.domain

import com.patronhubdevs.qrstudio.domain.crypto.AesGcmContentProtector
import com.patronhubdevs.qrstudio.domain.crypto.ContentTokens
import com.patronhubdevs.qrstudio.domain.crypto.SecretKeyProvider
import com.patronhubdevs.qrstudio.domain.crypto.UnavailableContentProtector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

class ContentProtectorTest {
    private fun keyOf(seed: Int) = object : SecretKeyProvider { override fun key(): SecretKey = SecretKeySpec(ByteArray(32) { (it + seed).toByte() }, "AES") }
    private val protector = AesGcmContentProtector(keyOf(1))
    private val secret = "otpauth://totp/Example:alice@example.com?secret=JBSWY3DPEHPK3PXP&issuer=Example"

    @Test fun roundTrip_andTokenLeaksNothing() {
        val token = protector.protect(secret, "row-1")
        assertTrue(token.startsWith(ContentTokens.PREFIX)); assertEquals(secret, protector.unprotect(token, "row-1"))
        for (needle in listOf("JBSWY3DPEHPK3PXP", "alice", "otpauth", "Example")) assertFalse(needle, token.contains(needle))
        assertEquals("", protector.unprotect(protector.protect("", "r"), "r")); assertEquals("é😀", protector.unprotect(protector.protect("é😀", "r"), "r"))
    }

    @Test fun everyTokenIsDifferent() = assertFalse(protector.protect(secret, "a") == protector.protect(secret, "a"))

    @Test fun tokenIsBoundToItsRow_andToItsKey() {
        val token = protector.protect(secret, "row-1")
        assertNull("moved to another row", protector.unprotect(token, "row-2"))
        assertNull("different key", AesGcmContentProtector(keyOf(2)).unprotect(token, "row-1"))
    }

    @Test fun anyModifiedByte_isRejected() {
        val raw = Base64.getDecoder().decode(protector.protect(secret, "id").removePrefix(ContentTokens.PREFIX))
        for (i in raw.indices) {
            val bad = raw.copyOf().also { it[i] = (it[i].toInt() xor 0x80).toByte() }
            assertNull("byte $i", protector.unprotect(ContentTokens.PREFIX + Base64.getEncoder().encodeToString(bad), "id"))
        }
    }

    @Test fun truncatedMalformedAndForeignTokens_returnNull_neverThrow() {
        val token = protector.protect(secret, "id")
        for (n in listOf(0, 1, 5, 6, 10, 20, token.length - 4)) assertNull("len $n", protector.unprotect(token.take(n), "id"))
        for (bad in listOf("", "enc1:", "enc1:!!!not base64!!!", "enc1:AAAA", "plain text", "ENC1:" + token.removePrefix("enc1:"), "enc2:" + token.removePrefix("enc1:"))) assertNull(bad, protector.unprotect(bad, "id"))
    }

    @Test fun unavailableEncryption_failsClosed() {
        assertFalse(UnavailableContentProtector.available)
        assertThrows(IllegalStateException::class.java) { UnavailableContentProtector.protect("secret", "id") }
        assertNull(UnavailableContentProtector.unprotect("enc1:AAAA", "id"))
    }

    @Test fun brokenKeystore_isHandledDifferentlyOnWriteAndRead() {
        val broken = AesGcmContentProtector(object : SecretKeyProvider { override fun key(): SecretKey = throw IllegalStateException("keystore unavailable") })
        assertThrows(IllegalStateException::class.java) { broken.protect("x", "id") }
        assertNull(broken.unprotect(protector.protect("x", "id"), "id"))
    }
}
