package com.patronhubdevs.qrstudio.reputation

import com.patronhubdevs.qrstudio.domain.shield.HttpRequest
import com.patronhubdevs.qrstudio.domain.shield.HttpResult
import com.patronhubdevs.qrstudio.domain.shield.HttpTransport
import com.patronhubdevs.qrstudio.domain.shield.ResponseTooLargeException
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL

/**
 * The only class in the app that opens network connections (online flavor only).
 *
 *  - HTTPS only, using the platform's DEFAULT certificate chain and host-name validation: no custom TrustManager or HostnameVerifier exists anywhere.
 *  - Redirects are never followed (a 3xx is returned to the caller, who treats it as an error).
 *  - Refuses addresses that resolve to loopback, private, link-local or otherwise reserved ranges (so a configured proxy name cannot be pointed at the
 *    device's own network). Resolution and connection are separate steps, so this reduces, but cannot fully remove, DNS-rebinding risk.
 *  - Hard response-size limit and a total time limit (twice the per-request timeout), so a slow or endless response cannot hold the app.
 *  - Never logs URLs, headers or bodies (request URLs can contain an application key).
 * [requireHttps] and [blockPrivateAddresses] exist so unit tests can talk to a local server; production code uses the defaults.
 */
class HttpsTransport(private val requireHttps: Boolean = true, private val blockPrivateAddresses: Boolean = true) : HttpTransport {

    override fun fetch(request: HttpRequest, sink: OutputStream): HttpResult {
        val url = try { URL(request.url) } catch (e: java.net.MalformedURLException) { throw IOException("invalid address") }
        if (requireHttps && url.protocol != "https") throw IOException("HTTPS is required")
        if (url.protocol != "https" && url.protocol != "http") throw IOException("unsupported protocol")
        if (url.userInfo != null) throw IOException("credentials in the address are not allowed")
        if (blockPrivateAddresses) for (a in InetAddress.getAllByName(url.host)) if (isPrivateOrReserved(a)) throw IOException("address is not public")

        val deadline = System.nanoTime() + request.timeoutMs.toLong() * 2 * 1_000_000L
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.connectTimeout = request.timeoutMs; conn.readTimeout = request.timeoutMs
            conn.requestMethod = "GET"; conn.useCaches = false; conn.doInput = true
            request.headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            val status = conn.responseCode
            val declared = conn.getHeaderFieldLong("Content-Length", -1L)
            if (declared > request.maxBytes) throw ResponseTooLargeException()
            val headers = java.util.TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER) // header names are case-insensitive
            conn.headerFields.forEach { (k, v) -> if (k != null && v.isNotEmpty()) headers[k] = v.first() }
            val stream = (if (status < 400) conn.inputStream else conn.errorStream) ?: return HttpResult(status, headers)
            stream.use { input ->
                val buf = ByteArray(16 * 1024); var total = 0L
                while (true) {
                    if (System.nanoTime() > deadline) throw SocketTimeoutException("total time limit")
                    val n = input.read(buf); if (n < 0) break
                    total += n; if (total > request.maxBytes) throw ResponseTooLargeException()
                    sink.write(buf, 0, n)
                }
            }
            return HttpResult(status, headers)
        } finally { conn.disconnect() }
    }

    companion object {
        fun isPrivateOrReserved(a: InetAddress): Boolean {
            if (a.isLoopbackAddress || a.isAnyLocalAddress || a.isLinkLocalAddress || a.isSiteLocalAddress || a.isMulticastAddress) return true
            val b = a.address
            if (a is Inet4Address) {
                val x = b[0].toInt() and 255; val y = b[1].toInt() and 255
                return x == 0 || x >= 240 || (x == 100 && y in 64..127) || (x == 192 && y == 0 && (b[2].toInt() and 255) == 0) || (x == 198 && (y == 18 || y == 19))
            }
            if (a is Inet6Address) return (b[0].toInt() and 0xFE) == 0xFC // unique local fc00::/7
            return false
        }
    }
}
