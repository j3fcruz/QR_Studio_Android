package com.patronhubdevs.qrstudio.domain.export

/** Builds safe file names for exports: no path separators, no control characters, bounded length. */
object FileNames {
    private const val MAX_BASE = 60

    fun sanitize(title: String, fallback: String = "qr-code"): String {
        val cleaned = title.trim()
            .map { c -> if (c.isLetterOrDigit() && c.code < 128 || c == '-' || c == '_' || c == '.') c else '_' }
            .joinToString("")
            .replace(Regex("_+"), "_")
            .trim('_', '.', ' ')
            .take(MAX_BASE)
            .trim('_', '.', ' ')
        return cleaned.ifEmpty { fallback }
    }

    fun withTimestamp(base: String, epochMs: Long, extension: String): String {
        val t = java.time.Instant.ofEpochMilli(epochMs).atZone(java.time.ZoneOffset.UTC)
        val stamp = String.format(java.util.Locale.ROOT, "%04d%02d%02d-%02d%02d%02d", t.year, t.monthValue, t.dayOfMonth, t.hour, t.minute, t.second)
        return "${sanitize(base)}-$stamp.${extension.trimStart('.')}"
    }
}
