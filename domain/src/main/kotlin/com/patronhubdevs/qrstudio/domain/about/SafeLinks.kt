package com.patronhubdevs.qrstudio.domain.about

import com.patronhubdevs.qrstudio.domain.security.UrlParser

/** Decides which addresses the About screen may open: HTTPS only, on the publisher's own domain, nothing hidden in the address. */
object SafeLinks {
    private val HOST = Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)*$")

    /** @param exactHost when given, the host must equal it (used to pin a product's website to its own host). */
    fun isSafeHttps(url: String, exactHost: String? = null): Boolean {
        if (url.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return false
        val p = UrlParser.parse(url) ?: return false
        if (p.scheme != "https" || !p.hasAuthority) return false
        if (p.userInfo != null || p.portText != null) return false
        val host = p.host
        if (host.isEmpty() || !HOST.matches(host)) return false
        val root = PublisherIdentity.ROOT_DOMAIN
        if (host != root && !host.endsWith(".$root")) return false
        if (exactHost != null && host != exactHost) return false
        return true
    }
}
