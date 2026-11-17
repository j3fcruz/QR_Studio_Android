package com.patronhubdevs.qrstudio.reputation

import com.patronhubdevs.qrstudio.BuildConfig
import com.patronhubdevs.qrstudio.data.reputation.SafeBrowsingCodec
import com.patronhubdevs.qrstudio.domain.security.ReputationProvider
import com.patronhubdevs.qrstudio.domain.security.ReputationResult
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Google Safe Browsing Lookup API (v4). UNVERIFIED AND UNTESTED against the live service: the request/response shapes follow
 * the author's recollection of the public documentation, and the codec is unit tested only against that assumption.
 * Never logs the URL or the key. Blocking: callers run it on an IO dispatcher.
 */
class SafeBrowsingProvider : ReputationProvider {
    override val name = "Google Safe Browsing"
    override val isAvailable = true
    override val privacyNotice =
        "The full link, your API key and this app's name will be sent to Google's Safe Browsing service, and Google may log the request. " +
            "Nothing is sent unless you confirm. The answer is third-party advice, not a guarantee."

    override fun check(url: String, apiKey: String): ReputationResult {
        val endpoint = "https://safebrowsing.googleapis.com/v4/threatMatches:find?key=" + URLEncoder.encode(apiKey, "UTF-8")
        val conn = URL(endpoint).openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(SafeBrowsingCodec.requestBody(url, BuildConfig.VERSION_NAME).toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) return ReputationResult.Failed(if (code == 400 || code == 403) "The service rejected the request (check your API key)." else "The service answered with an error ($code).")
            val body = conn.inputStream.bufferedReader().use { it.readText().take(MAX_BODY) }
            val threats = SafeBrowsingCodec.parse(body) ?: return ReputationResult.Failed("The service sent an unexpected answer.")
            ReputationResult.Checked(name, threats.isNotEmpty(), threats.distinct(), System.currentTimeMillis())
        } catch (e: IOException) {
            ReputationResult.Failed("There was a network problem.")
        } finally {
            conn.disconnect()
        }
    }

    private companion object { const val TIMEOUT_MS = 8_000; const val MAX_BODY = 100_000 }
}
