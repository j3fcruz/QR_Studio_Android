package com.patronhubdevs.qrstudio.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.patronhubdevs.qrstudio.data.crypto.AndroidKeystoreKeyProvider
import com.patronhubdevs.qrstudio.domain.crypto.AesGcmContentProtector
import com.patronhubdevs.qrstudio.domain.crypto.ContentTokens
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.security.KeyStore

/** Exercises the real Android Keystore, including its rule that the provider (not the caller) chooses the GCM IV. */
@RunWith(AndroidJUnit4::class)
class AndroidKeystoreKeyProviderTest {
    private val aliases = ArrayList<String>()
    private fun alias() = "qrstudio_test_${System.nanoTime()}".also { aliases += it }

    @After fun cleanUp() {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        aliases.forEach { runCatching { ks.deleteEntry(it) } }
    }

    @Test fun keyIsNonExtractable_andStableAcrossCalls() {
        val p = AndroidKeystoreKeyProvider(alias())
        val k1 = p.key(); val k2 = p.key()
        assertNull("the key material must never be readable by the app", k1.encoded); assertEquals("AES", k1.algorithm)
        val protector = AesGcmContentProtector(p)
        assertEquals("secret", protector.unprotect(AesGcmContentProtector(AndroidKeystoreKeyProvider(aliases.last())).protect("secret", "row"), "row"))
        assertNotNull(k2)
    }

    @Test fun encryptionRoundTripsAndRejectsTamperingAndWrongRowsAndOtherKeys() {
        val a = AesGcmContentProtector(AndroidKeystoreKeyProvider(alias()))
        val b = AesGcmContentProtector(AndroidKeystoreKeyProvider(alias()))
        val token = a.protect("otpauth://totp/x?secret=ABC", "id-1")
        assertEquals("otpauth://totp/x?secret=ABC", a.unprotect(token, "id-1"))
        assertNull(a.unprotect(token, "id-2")); assertNull(b.unprotect(token, "id-1"))
        val bytes = java.util.Base64.getDecoder().decode(token.removePrefix(ContentTokens.PREFIX)).also { it[it.size - 1] = (it.last().toInt() xor 1).toByte() }
        assertNull("a modified tag must be rejected", a.unprotect(ContentTokens.PREFIX + java.util.Base64.getEncoder().encodeToString(bytes), "id-1"))
        assertNotEquals("every token must use a fresh IV", a.protect("same", "id"), a.protect("same", "id"))
    }
}
