package com.patronhubdevs.qrstudio.data

import com.patronhubdevs.qrstudio.data.reputation.SafeBrowsingCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeBrowsingCodecTest {
    @Test fun requestBody_containsTheUrlOnce_andNoKey() {
        val body = SafeBrowsingCodec.requestBody("https://example.com/a?b=\"c\"", "0.1.0")
        assertTrue(body.contains("\"url\":\"https://example.com/a?b=\\\"c\\\"\"")); assertTrue(body.contains("patronhubdevs-qrstudio")); assertTrue(body.contains("\"clientVersion\":\"0.1.0\""))
        assertEquals(1, Regex("example.com").findAll(body).count()); assertTrue(!body.contains("key"))
    }

    @Test fun parse_emptyObjectMeansNoMatch() = assertEquals(emptyList<String>(), SafeBrowsingCodec.parse("{}"))

    @Test fun parse_listsThreatTypes() =
        assertEquals(listOf("MALWARE", "SOCIAL_ENGINEERING"), SafeBrowsingCodec.parse("""{"matches":[{"threatType":"MALWARE","threat":{"url":"x"}},{"threatType":"SOCIAL_ENGINEERING"}]}"""))

    @Test fun parse_rejectsUnexpectedShapes() {
        for (bad in listOf("", "not json", "[]", "\"x\"", "{\"matches\":5}", "{\"matches\":[1]}")) assertNull("'$bad'", SafeBrowsingCodec.parse(bad))
    }
}
