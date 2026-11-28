package com.patronhubdevs.qrstudio.domain

import com.patronhubdevs.qrstudio.domain.payload.PayloadParser
import com.patronhubdevs.qrstudio.domain.privacy.SensitiveReason
import com.patronhubdevs.qrstudio.domain.privacy.SensitivityClassifier
import com.patronhubdevs.qrstudio.domain.scan.BarcodeFormat
import com.patronhubdevs.qrstudio.domain.scan.LogSafe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SensitivityTest {
    private val otp = "otpauth://totp/Example:alice@example.com?secret=JBSWY3DPEHPK3PXP&issuer=Example"
    private val wifi = "WIFI:T:WPA;S:HomeNet;P:SuperSecretPassw0rd;;"

    private fun reasons(raw: String) = SensitivityClassifier.classify(raw).reasons.toSet()

    @Test fun secretsAreSensitive() {
        assertEquals(setOf(SensitiveReason.WIFI_PASSWORD), reasons(wifi))
        assertTrue(SensitiveReason.WIFI_PASSWORD in reasons("WIFI:T:WEP;S:Old;P:abcde;;"))
        assertTrue(SensitiveReason.OTP_SECRET in reasons(otp))
        assertTrue(SensitiveReason.OTP_SECRET in reasons("otpauth-migration://offline?data=CjEKCkhlbGxvId6tvu8SGEV4YW1wbGU6YWxpY2VAZ29vZ2xlLmNvbRgBIAEoATACEAEYASAAKPXvhIQL"))
        assertTrue(SensitiveReason.OTP_SECRET in reasons("OTPAUTH://hotp/x?secret=ABC&counter=1"))
        assertTrue(SensitiveReason.PAYMENT in reasons("bitcoin:bc1qar0srrr7xfkvy5l643lydnw9re59gtzzwf5mdq?amount=0.1"))
        assertTrue(SensitiveReason.PAYMENT in reasons("ethereum:0xAbC123@1?value=1e18"))
        assertTrue(SensitiveReason.PAYMENT in reasons("wc:8a5e5bdc@2?relay-protocol=irn&symKey=abcd"))
        assertTrue(SensitiveReason.CREDENTIAL_IN_URL in reasons("https://admin:hunter2@router.example/"))
        for (q in listOf("token=abc", "access_token=x", "API_KEY=zzz", "password=p", "refresh_token=r&x=1", "x=1&secret=s", "session=abcdef"))
            assertTrue(q, SensitiveReason.SECRET_PARAMETER in reasons("https://api.example.com/cb?$q"))
        assertTrue(SensitiveReason.UNPARSEABLE_WIFI in reasons("WIFI:T:WPA;P:oops;;"))
        assertTrue(SensitiveReason.RESERVED_PREFIX in reasons("enc1:AAAAAAAA")); assertTrue(SensitiveReason.RESERVED_PREFIX in reasons("  ENC1:zzz"))
    }

    @Test fun ordinaryContentIsNot() {
        for (raw in listOf(
            "https://example.com", "https://example.com/menu?table=12&lang=en", "http://example.com:8080/a#b", "tel:+15551234567", "mailto:a@b.com?subject=Hi",
            "geo:48.85,2.29", "just some text", "4006381333931", "WIFI:T:nopass;S:Cafe;;", "https://user@example.com/", "https://example.com/?token=",
            "BEGIN:VCARD\nN:L;F;;;\nEND:VCARD", "https://example.com/?keyboard=1&passenger=2", "smsto:+1555:hello", "javascript:alert(1)",
        )) assertTrue("'$raw' should not be sensitive: ${SensitivityClassifier.classify(raw).reasons}", !SensitivityClassifier.classify(raw).isSensitive)
    }

    @Test fun classificationAgreesWhetherOrNotTheParsedPayloadIsPassedIn() {
        for (raw in listOf(wifi, otp, "https://example.com", "WIFI:T:nopass;S:Cafe;;"))
            assertEquals(raw, SensitivityClassifier.classify(raw).reasons, SensitivityClassifier.classify(raw, PayloadParser.parse(raw)).reasons)
    }

    @Test fun redactionHidesSecretsButKeepsContext() {
        val r1 = SensitivityClassifier.redact(otp)
        assertFalse(r1.contains("JBSWY3DPEHPK3PXP")); assertTrue(r1.contains("alice@example.com")); assertTrue(r1.contains("issuer=Example"))
        val r2 = SensitivityClassifier.redact("https://api.example.com/cb?a=1&token=abc123&b=2")
        assertEquals("https://api.example.com/cb?a=1&token=••••&b=2", r2)
        assertEquals("https://admin:••••@router.example/", SensitivityClassifier.redact("https://admin:hunter2@router.example/"))
        val r3 = SensitivityClassifier.redact(wifi)
        assertFalse(r3.contains("SuperSecretPassw0rd")); assertTrue(r3.contains("S:HomeNet")); assertEquals("WIFI:T:WPA;S:HomeNet;P:••••;;", r3)
        assertEquals("https://example.com/menu?table=12", SensitivityClassifier.redact("https://example.com/menu?table=12"))
        assertEquals("plain", SensitivityClassifier.redact("plain"))
    }

    @Test fun listTitlesNeverContainTheSecret() {
        fun title(raw: String) = SensitivityClassifier.safeTitle(raw, PayloadParser.parse(raw))
        assertEquals("One-time-password code", title(otp))
        assertEquals("Payment request", title("bitcoin:bc1qar0srrr7xfkvy5l643lydnw9re59gtzzwf5mdq"))
        assertEquals("Wi-Fi: HomeNet", title(wifi)); assertEquals("Wi-Fi code", title("WIFI:T:WPA;P:oops;;"))
        assertEquals("Sensitive code", title("https://api.example.com/cb?token=abc123"))
        assertEquals("https://example.com/menu", title("https://example.com/menu"))
        for (raw in listOf(otp, wifi, "https://api.example.com/cb?token=abc123", "https://admin:hunter2@router.example/"))
            for (secret in listOf("JBSWY3DPEHPK3PXP", "SuperSecretPassw0rd", "abc123", "hunter2", "alice")) assertFalse("$raw / $secret", title(raw).contains(secret))
    }

    @Test fun loggingDescriptionNeverContainsPayloadText() {
        for (raw in listOf(otp, wifi, "https://admin:hunter2@router.example/", "enc1:AAAA", "tok_live_abcdefghijklmnop")) {
            val d = LogSafe.describe(raw, BarcodeFormat.QR_CODE)
            assertEquals("format=QR_CODE length=${raw.length}", d)
            for (secret in listOf("JBSWY3DPEHPK3PXP", "SuperSecretPassw0rd", "hunter2", "alice", "tok_live", "otpauth", "WIFI", "enc1")) assertFalse("'$d' leaks '$secret'", d.contains(secret))
        }
    }
}
