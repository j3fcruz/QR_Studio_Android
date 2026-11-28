package com.patronhubdevs.qrstudio.domain.shield

import com.patronhubdevs.qrstudio.domain.crypto.AesGcmContentProtector
import com.patronhubdevs.qrstudio.domain.crypto.SecretKeyProvider
import com.patronhubdevs.qrstudio.domain.crypto.UnavailableContentProtector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

class CredentialCodecTest {
    private fun keyOf(seed: Int) = object : SecretKeyProvider { override fun key(): SecretKey = SecretKeySpec(ByteArray(32) { (it + seed).toByte() }, "AES") }
    private val p = AesGcmContentProtector(keyOf(1))
    private val secret = "AIzaSyFAKE-SECRET-KEY-123456"

    @Test fun roundTrip_andTheStoredFormNeverContainsTheCredential() {
        val stored = CredentialCodec.encode(secret, "webRiskApiKey", p)
        assertTrue(stored.startsWith("enc1:")); assertFalse(stored.contains("AIza")); assertFalse(stored.contains("SECRET")); assertEquals(secret, CredentialCodec.decode(stored, "webRiskApiKey", p))
        assertEquals("", CredentialCodec.encode("", "webRiskApiKey", p)); assertEquals("", CredentialCodec.decode("", "webRiskApiKey", p)); assertEquals("", CredentialCodec.decode(null, "webRiskApiKey", p))
    }

    @Test fun aTokenIsBoundToItsField() {
        val stored = CredentialCodec.encode(secret, "webRiskApiKey", p)
        assertEquals("a key moved into another field must not decrypt", "", CredentialCodec.decode(stored, "proxyToken", p))
    }

    @Test fun anythingThatIsNotAValidTokenReadsAsEmpty_neverAsACredential() {
        for (bad in listOf(secret, "plaintext", "enc1:AAAA", "enc1:!!!", "ENC1:xyz")) assertEquals(bad, "", CredentialCodec.decode(bad, "webRiskApiKey", p))
        assertEquals("a lost or different key", "", CredentialCodec.decode(CredentialCodec.encode(secret, "webRiskApiKey", p), "webRiskApiKey", AesGcmContentProtector(keyOf(2))))
    }

    @Test fun withoutEncryption_savingFailsLoudly_andReadingGivesNothing() {
        assertThrows(IllegalStateException::class.java) { CredentialCodec.encode(secret, "webRiskApiKey", UnavailableContentProtector) }
        assertEquals("", CredentialCodec.decode(CredentialCodec.encode(secret, "k", p), "k", UnavailableContentProtector)); assertEquals("", CredentialCodec.encode("", "k", UnavailableContentProtector))
    }
}
