package com.patronhubdevs.qrstudio.domain.shield

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream

data class HttpRequest(val url: String, val headers: Map<String, String> = emptyMap(), val timeoutMs: Int = 8_000, val maxBytes: Long = 64 * 1024)
data class HttpResult(val status: Int, val headers: Map<String, String>)

class ResponseTooLargeException(message: String = "response too large") : IOException(message)

/**
 * Blocking HTTPS transport. Contract for every implementation: HTTPS only, the platform's normal certificate and host-name validation
 * (no custom trust managers), redirects NOT followed (a 3xx is returned as-is), hard response-size limit, never logs URLs or headers.
 */
interface HttpTransport {
    @Throws(IOException::class)
    fun fetch(request: HttpRequest, sink: OutputStream): HttpResult
}

fun HttpTransport.fetchBytes(request: HttpRequest): Pair<HttpResult, ByteArray> {
    val out = ByteArrayOutputStream()
    val r = fetch(request, out)
    return r to out.toByteArray()
}
