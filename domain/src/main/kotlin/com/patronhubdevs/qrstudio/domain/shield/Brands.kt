package com.patronhubdevs.qrstudio.domain.shield

/** A brand that phishing commonly impersonates, with the registrable domains it really uses. Deliberately small and conservative. */
data class Brand(val token: String, val officialDomains: Set<String>)

object Brands {
    val ALL: List<Brand> = listOf(
        Brand("paypal", setOf("paypal.com", "paypal.me")),
        Brand("google", setOf("google.com", "google.co.jp", "google.co.uk", "google.de", "google.fr", "googleapis.com", "gstatic.com", "goo.gl", "g.co", "youtube.com", "gmail.com")),
        Brand("microsoft", setOf("microsoft.com", "live.com", "office.com", "microsoftonline.com", "outlook.com", "windows.com", "msn.com", "bing.com", "office365.com")),
        Brand("apple", setOf("apple.com", "icloud.com", "me.com")),
        Brand("amazon", setOf("amazon.com", "amazon.co.uk", "amazon.co.jp", "amazon.de", "amazon.fr", "amazon.in", "amazonaws.com", "amzn.to", "a.co")),
        Brand("facebook", setOf("facebook.com", "fb.com", "fb.me", "messenger.com", "meta.com")),
        Brand("instagram", setOf("instagram.com")),
        Brand("whatsapp", setOf("whatsapp.com", "whatsapp.net", "wa.me")),
        Brand("netflix", setOf("netflix.com", "nflxext.com")),
        Brand("linkedin", setOf("linkedin.com", "lnkd.in")),
        Brand("dropbox", setOf("dropbox.com", "dropboxusercontent.com")),
        Brand("docusign", setOf("docusign.com", "docusign.net")),
        Brand("adobe", setOf("adobe.com")),
        Brand("coinbase", setOf("coinbase.com")),
        Brand("binance", setOf("binance.com")),
        Brand("metamask", setOf("metamask.io")),
        Brand("steam", setOf("steampowered.com", "steamcommunity.com")),
        Brand("discord", setOf("discord.com", "discord.gg", "discordapp.com")),
        Brand("github", setOf("github.com", "githubusercontent.com", "github.io")),
        Brand("spotify", setOf("spotify.com")),
        Brand("ebay", setOf("ebay.com", "ebay.co.uk", "ebay.de")),
        Brand("rakuten", setOf("rakuten.co.jp", "rakuten.com")),
        Brand("mercari", setOf("mercari.com", "mercari.jp")),
        Brand("dhl", setOf("dhl.com", "dhl.de")),
        Brand("fedex", setOf("fedex.com")),
        Brand("usps", setOf("usps.com")),
        Brand("wellsfargo", setOf("wellsfargo.com")),
        Brand("bankofamerica", setOf("bankofamerica.com")),
        Brand("chase", setOf("chase.com")),
        Brand("hsbc", setOf("hsbc.com", "hsbc.co.uk")),
    )

    /** Two-label public suffixes handled without a full Public Suffix List (an approximation, documented in README). */
    private val TWO_PART_SUFFIXES = setOf(
        "co.uk", "org.uk", "ac.uk", "gov.uk", "com.au", "net.au", "org.au", "co.nz", "co.jp", "ne.jp", "or.jp", "ac.jp", "go.jp", "com.br", "com.cn", "com.hk", "com.sg",
        "com.ph", "co.in", "co.za", "com.mx", "com.tr", "com.tw", "co.kr", "com.my", "com.vn", "co.id", "com.ar", "com.co",
    )

    /** Approximate registrable domain ("example.co.uk" from "a.b.example.co.uk"). Hosts that are IP addresses are returned unchanged. */
    fun registrableDomain(host: String): String {
        val labels = host.split('.')
        if (labels.size <= 2 || host.startsWith("[") || UrlNormalizer.parseIpv4(host) != null) return host
        val lastTwo = labels.takeLast(2).joinToString(".")
        return if (lastTwo in TWO_PART_SUFFIXES && labels.size >= 3) labels.takeLast(3).joinToString(".") else lastTwo
    }

    /** The leftmost label of the registrable domain, e.g. "example" for "example.co.uk". */
    fun registrableLabel(host: String): String = registrableDomain(host).substringBefore('.')

    fun editDistance(a: String, b: String): Int {
        if (a == b) return 0
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]; dp[0] = i
            for (j in 1..b.length) {
                val tmp = dp[j]
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = tmp
            }
        }
        return dp[b.length]
    }

    private val LEET = mapOf('0' to 'o', '1' to 'l', '3' to 'e', '4' to 'a', '5' to 's', '7' to 't', '$' to 's', '@' to 'a')
    fun unLeet(s: String): String = s.map { LEET[it] ?: it }.joinToString("")

    /** Common look-alike letters (Cyrillic and Greek) mapped to the Latin letters they imitate. A small table, not the full Unicode confusables data. */
    private val CONFUSABLES = mapOf(
        'а' to 'a', 'е' to 'e', 'о' to 'o', 'р' to 'p', 'с' to 'c', 'у' to 'y', 'х' to 'x', 'і' to 'i', 'ј' to 'j', 'ѕ' to 's', 'һ' to 'h', 'ԁ' to 'd', 'ɡ' to 'g', 'ӏ' to 'l',
        'ο' to 'o', 'ν' to 'v', 'α' to 'a', 'ρ' to 'p', 'τ' to 't', 'ι' to 'i', 'κ' to 'k', 'υ' to 'u', 'ɩ' to 'i', 'ʏ' to 'y', 'ꓲ' to 'l', 'ǀ' to 'l', 'ℓ' to 'l', '０' to '0', '１' to '1',
    )
    fun skeleton(s: String): String = s.map { CONFUSABLES[it] ?: it }.joinToString("")
}
