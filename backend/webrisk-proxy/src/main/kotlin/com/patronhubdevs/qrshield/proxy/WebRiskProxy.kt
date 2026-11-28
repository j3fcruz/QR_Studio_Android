package com.patronhubdevs.qrshield.proxy

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Reference QR Shield backend: a tiny proxy that holds the Google Web Risk API key so it never ships inside an app.
 *
 *   GET /v1/check?uri=<url-encoded address>   ->   {}  or  {"threat":{"threatTypes":[...],"expireTime":"..."}}
 *
 * Security properties (each is covered by a test):
 *  - SSRF: the scanned address is only ever a QUERY PARAMETER VALUE sent to Google; this server never connects to it. The only outbound
 *    host is the fixed upstream (webrisk.googleapis.com). Redirects from the upstream are not followed.
 *  - Open-relay: only GET /v1/check is served; the address must be a plain http(s) URL (length-limited, no credentials, no control characters).
 *  - The API key comes from the environment, is sent in a header, and is never written to a response or a log.
 *  - Optional shared bearer token (constant-time comparison) and a per-client rate limit.
 *  - Only a strictly validated, re-serialised subset of Google's answer is returned; upstream errors are mapped to a generic 502/503.
 *  - No request URL, query or header is ever logged: [log] receives fixed event names only.
 * TLS is NOT terminated here: run it behind an HTTPS reverse proxy (see README) and bind to loopback.
 */
class WebRiskProxy(
    apiKey: String,
    private val token: String? = null,
    private val upstreamBase: String = "https://webrisk.googleapis.com",
    private val perClientPerMinute: Int = 30,
    private val allowInsecureUpstream: Boolean = false, // tests only
    private val log: (String) -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val key: String = apiKey.also { require(it.isNotBlank()) { "WEBRISK_API_KEY is required" } }
    private val windows = HashMap<String, ArrayDeque<Long>>()

    init {
        val u = URI(upstreamBase)
        require(u.scheme == "https" || (allowInsecureUpstream && u.scheme == "http")) { "upstream must be https" }
    }

    fun start(port: Int, bind: String = "127.0.0.1"): HttpServer {
        val s = HttpServer.create(InetSocketAddress(bind, port), 0)
        s.createContext("/") { ex -> try { handle(ex) } catch (e: Exception) { log("internal_error"); send(ex, 500, error("internal")) } finally { ex.close() } }
        s.executor = Executors.newFixedThreadPool(8); s.start(); return s
    }

    private fun handle(ex: HttpExchange) {
        if (ex.requestURI.path != "/v1/check") return send(ex, 404, error("not found"))
        if (ex.requestMethod != "GET") return send(ex, 405, error("method not allowed"), mapOf("Allow" to "GET"))
        if (token != null && !tokenOk(ex.requestHeaders.getFirst("Authorization"))) { log("unauthorized"); return send(ex, 401, error("unauthorized")) }
        if (!allow(ex.remoteAddress.address.hostAddress)) { log("rate_limited"); return send(ex, 429, error("rate limited"), mapOf("Retry-After" to "60")) }

        val raw = ex.requestURI.rawQuery ?: return send(ex, 400, error("bad request"))
        val values = raw.split('&').filter { it.startsWith("uri=") }
        if (values.size != 1 || raw.split('&').size != 1) return send(ex, 400, error("bad request"))
        val uri = try { URLDecoder.decode(values[0].removePrefix("uri="), "UTF-8") } catch (e: IllegalArgumentException) { return send(ex, 400, error("bad request")) }
        if (!validUri(uri)) return send(ex, 400, error("bad request"))

        val upstream = "$upstreamBase/v1/uris:search?threatTypes=MALWARE&threatTypes=SOCIAL_ENGINEERING&threatTypes=UNWANTED_SOFTWARE&uri=" + URLEncoder.encode(uri, "UTF-8")
        val (status, body) = try { callUpstream(upstream) } catch (e: IOException) { log("upstream_unreachable"); return send(ex, 502, error("upstream unavailable")) }
        if (status != 200) { log("upstream_status_$status"); return send(ex, 502, error("upstream unavailable")) }
        val clean = sanitize(body) ?: run { log("upstream_unexpected"); return send(ex, 502, error("upstream unavailable")) }
        send(ex, 200, clean)
    }

    private fun callUpstream(url: String): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects = false; c.connectTimeout = 4_000; c.readTimeout = 4_000; c.requestMethod = "GET"; c.useCaches = false
            c.setRequestProperty("X-Goog-Api-Key", key); c.setRequestProperty("Accept", "application/json")
            val status = c.responseCode
            val stream = (if (status < 400) c.inputStream else c.errorStream) ?: return status to ""
            val out = ByteArrayOutputStream(); val buf = ByteArray(4096); var total = 0
            stream.use { while (true) { val n = it.read(buf); if (n < 0) break; total += n; if (total > 64 * 1024) throw IOException("too large"); out.write(buf, 0, n) } }
            return status to out.toString(Charsets.UTF_8)
        } finally { c.disconnect() }
    }

    /** Returns `{}` or a re-built `{"threat":{...}}` containing only validated values; null if the upstream answer is not what Web Risk documents. */
    fun sanitize(body: String): String? {
        val b = body.trim()
        if (b == "{}") return "{}"
        if (!b.contains("\"threat\"")) return null
        val types = Regex("\"threatTypes\"\\s*:\\s*\\[([^\\]]*)]").find(b)?.groupValues?.get(1)?.let { Regex("\"([A-Z_]{3,40})\"").findAll(it).map { m -> m.groupValues[1] }.toList() }.orEmpty()
        if (types.isEmpty() || types.size > 8) return null
        val expire = Regex("\"expireTime\"\\s*:\\s*\"([0-9T:.\\-]{10,40}Z)\"").find(b)?.groupValues?.get(1)
        return "{\"threat\":{\"threatTypes\":[" + types.joinToString(",") { "\"$it\"" } + "]" + (expire?.let { ",\"expireTime\":\"$it\"" } ?: "") + "}}"
    }

    fun validUri(u: String): Boolean {
        if (u.isEmpty() || u.length > 2048 || u.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return false
        val uri = try { URI(u) } catch (e: java.net.URISyntaxException) { return false }
        return (uri.scheme == "http" || uri.scheme == "https") && !uri.host.isNullOrEmpty() && uri.userInfo == null
    }

    private fun tokenOk(header: String?): Boolean =
        header != null && header.startsWith("Bearer ") && MessageDigest.isEqual(header.removePrefix("Bearer ").toByteArray(), token!!.toByteArray())

    @Synchronized private fun allow(client: String): Boolean {
        val now = clock(); val q = windows.getOrPut(client) { ArrayDeque() }
        while (q.isNotEmpty() && now - q.first() >= 60_000) q.removeFirst()
        if (q.size >= perClientPerMinute) return false
        q.addLast(now); if (windows.size > 10_000) windows.keys.removeIf { windows[it]?.isEmpty() == true }; return true
    }

    private fun error(m: String) = "{\"error\":\"$m\"}"

    private fun send(ex: HttpExchange, status: Int, body: String, extra: Map<String, String> = emptyMap()) {
        val bytes = body.toByteArray()
        ex.responseHeaders.apply { add("Content-Type", "application/json"); add("Cache-Control", "no-store"); add("X-Content-Type-Options", "nosniff"); extra.forEach { (k, v) -> add(k, v) } }
        ex.sendResponseHeaders(status, bytes.size.toLong()); ex.responseBody.write(bytes)
    }
}

fun main() {
    val key = System.getenv("WEBRISK_API_KEY").orEmpty()
    require(key.isNotBlank()) { "Set WEBRISK_API_KEY (the Google Web Risk key) in the environment." }
    val port = System.getenv("PORT")?.toIntOrNull() ?: 8080
    val bind = System.getenv("BIND") ?: "127.0.0.1"
    WebRiskProxy(key, System.getenv("PROXY_TOKEN")?.takeIf { it.isNotBlank() }, log = { System.err.println("event=$it") }).start(port, bind)
    System.err.println("event=started port=$port bind=$bind")
}
