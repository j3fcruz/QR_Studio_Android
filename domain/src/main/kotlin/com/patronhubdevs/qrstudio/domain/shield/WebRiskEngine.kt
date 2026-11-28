package com.patronhubdevs.qrstudio.domain.shield

import com.patronhubdevs.qrstudio.domain.privacy.SensitivityClassifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.time.Instant
import java.time.format.DateTimeParseException
import javax.net.ssl.SSLException

/** What the engine needs per request. [toString] never prints credentials. */
data class WebRiskConfig(val mode: WebRiskMode, val proxyUrl: String = "", val proxyToken: String = "", val apiKey: String = "") {
    override fun toString() = "WebRiskConfig(mode=$mode, proxy=${if (proxyUrl.isEmpty()) "unset" else "set"}, token=${if (proxyToken.isEmpty()) "unset" else "***"}, key=${if (apiKey.isEmpty()) "unset" else "***"})"
}

/**
 * Google Web Risk Lookup API (uris.search) for phishing (SOCIAL_ENGINEERING), malware and unwanted software.
 *  - DIRECT: the user's own API key is sent in the X-Goog-Api-Key header (never in the URL).
 *  - PROXY: the request goes to a proxy the user operates, which holds the credentials; the app sends at most an optional bearer token.
 * No credential is built into the app. Redirects are refused by the transport. Timeouts, quota and HTTP errors become UNAVAILABLE.
 * Credentials and fragments are removed from the URL before sending; the query is removed when it looks like it holds a secret.
 */
class WebRiskEngine(
    private val transport: HttpTransport,
    private val config: suspend () -> WebRiskConfig,
    private val clock: () -> Long = System::currentTimeMillis,
    private val userAgent: String = "PatronHubDevs-QRStudio",
    private val negativeTtlMs: Long = 30 * 60_000L,
) : ThreatEngine {
    override val id = ID
    override val name = "Google Web Risk"
    override val kind = EngineKind.THREAT_INTELLIGENCE
    override val requiresNetwork = true

    override suspend fun analyze(url: NormalizedUrl): EngineResult {
        val now = clock()
        val cfg = config()
        fun unavailable(r: UnavailableReason, detail: String = "") = EngineResult(id, name, kind, Outcome.UNAVAILABLE, detail = detail.ifEmpty { "Not consulted: ${r.text}." }, checkedAtMs = now, unavailable = r)
        if (!url.isWeb || !url.valid) return unavailable(UnavailableReason.NO_DATA, "Not applicable: not a valid web address.")
        val request = try { buildRequest(cfg, url) } catch (e: IllegalArgumentException) { return unavailable(UnavailableReason.NOT_CONFIGURED, e.message ?: "Web Risk is not configured.") }

        val (result, body) = try {
            withContext(Dispatchers.IO) { transport.fetchBytes(request) }
        } catch (e: SocketTimeoutException) { return unavailable(UnavailableReason.TIMEOUT)
        } catch (e: ResponseTooLargeException) { return unavailable(UnavailableReason.UNEXPECTED_RESPONSE, "The answer was larger than expected and was ignored.")
        } catch (e: SSLException) { return unavailable(UnavailableReason.NETWORK_ERROR, "The secure connection could not be verified (certificate or TLS problem), so the answer was not used.")
        } catch (e: IOException) { return unavailable(UnavailableReason.NETWORK_ERROR)
        } catch (e: SecurityException) { return unavailable(UnavailableReason.NETWORK_ERROR) }

        return when (result.status) {
            200 -> parse(String(body, Charsets.UTF_8), cfg, now) ?: unavailable(UnavailableReason.UNEXPECTED_RESPONSE)
            400, 401, 403 -> unavailable(UnavailableReason.AUTH_ERROR)
            429 -> unavailable(UnavailableReason.RATE_LIMITED)
            in 300..399 -> unavailable(UnavailableReason.UNEXPECTED_RESPONSE, "The service tried to redirect the request; redirects are refused.")
            in 500..599 -> unavailable(UnavailableReason.NETWORK_ERROR, "The service reported a server error.")
            else -> unavailable(UnavailableReason.ERROR, "The service answered with HTTP ${result.status}.")
        }
    }

    internal fun buildRequest(cfg: WebRiskConfig, url: NormalizedUrl): HttpRequest {
        val sent = uriToSend(url)
        val enc = URLEncoder.encode(sent, "UTF-8")
        val headers = LinkedHashMap<String, String>().apply { put("Accept", "application/json"); put("User-Agent", userAgent) }
        return when (cfg.mode) {
            WebRiskMode.OFF -> throw IllegalArgumentException("Google Web Risk is turned off in QR Shield settings.")
            WebRiskMode.DIRECT -> {
                require(cfg.apiKey.isNotBlank()) { "Enter your Web Risk API key in QR Shield settings." }
                headers["X-Goog-Api-Key"] = cfg.apiKey.trim()
                HttpRequest("https://webrisk.googleapis.com/v1/uris:search?threatTypes=MALWARE&threatTypes=SOCIAL_ENGINEERING&threatTypes=UNWANTED_SOFTWARE&uri=$enc", headers)
            }
            WebRiskMode.PROXY -> {
                EndpointValidator.validateProxyUrl(cfg.proxyUrl)?.let { throw IllegalArgumentException(it) }
                if (cfg.proxyToken.isNotBlank()) headers["Authorization"] = "Bearer ${cfg.proxyToken.trim()}"
                HttpRequest("${cfg.proxyUrl.trim().trimEnd('/')}/v1/check?uri=$enc", headers)
            }
        }
    }

    /** Credentials and fragment are always dropped; the query too when it looks like it contains a secret. */
    internal fun uriToSend(url: NormalizedUrl): String =
        if (SensitivityClassifier.classify(url.original).isSensitive) url.canonical.substringBefore('?') else url.canonical

    private fun parse(body: String, cfg: WebRiskConfig, now: Long): EngineResult? {
        val root = try { MiniJson.parse(body) } catch (e: JsonException) { return null } as? Map<*, *> ?: return null
        val source = if (cfg.mode == WebRiskMode.PROXY) "Google Web Risk via your proxy" else "Google Web Risk"
        val threat = root["threat"]
        if (threat == null) return EngineResult(id, name, kind, Outcome.NOTHING_FOUND, detail = "Not on Google's lists for malware, phishing or unwanted software. That is not a guarantee.", source = source, checkedAtMs = now, expiresAtMs = now + negativeTtlMs)
        val t = threat as? Map<*, *> ?: return null
        val types = (t["threatTypes"] as? List<*>)?.filterIsInstance<String>()?.filter { it.matches(Regex("[A-Z_]{3,40}")) }.orEmpty()
        if (types.isEmpty()) return null
        val expires = (t["expireTime"] as? String)?.let { try { Instant.parse(it).toEpochMilli() } catch (e: DateTimeParseException) { null } }
        return EngineResult(id, name, kind, Outcome.THREAT_CONFIRMED, detail = "Google lists this address as: ${types.joinToString().lowercase().replace('_', ' ')}.", source = source, checkedAtMs = now,
            expiresAtMs = expires ?: (now + 3_600_000L), threatTypes = types)
    }

    companion object { const val ID = "google-web-risk" }
}
