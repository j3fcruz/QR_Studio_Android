package com.patronhubdevs.qrstudio.domain.payload

import java.io.ByteArrayOutputStream

/** Small, dependency-free text helpers shared by the encoder, parser and validator. */
internal object TextUtils {
    private const val UNRESERVED = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~@,"

    /** RFC 3986 style percent-encoding of UTF-8 (space becomes %20, never '+'). */
    fun percentEncode(s: String): String {
        val sb = StringBuilder()
        for (b in s.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt() and 0xFF
            if (c < 128 && UNRESERVED.indexOf(c.toChar()) >= 0) sb.append(c.toChar())
            else sb.append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 15])
        }
        return sb.toString()
    }

    /** Tolerant percent-decoder: malformed escapes are kept literally; never throws. */
    fun percentDecode(s: String): String {
        if (s.indexOf('%') < 0) return s
        val sb = StringBuilder()
        val pending = ByteArrayOutputStream()
        fun flush() {
            if (pending.size() > 0) { sb.append(String(pending.toByteArray(), Charsets.UTF_8)); pending.reset() }
        }
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '%' && i + 2 < s.length && hex(s[i + 1]) >= 0 && hex(s[i + 2]) >= 0) {
                pending.write(hex(s[i + 1]) * 16 + hex(s[i + 2])); i += 3
            } else {
                flush(); sb.append(ch); i++
            }
        }
        flush()
        return sb.toString()
    }

    private fun hex(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }

    /** Backslash-escapes every character in [special] (and backslash itself). */
    fun escape(s: String, special: String): String {
        val sb = StringBuilder()
        for (c in s) {
            if (c == '\\' || special.indexOf(c) >= 0) sb.append('\\')
            sb.append(c)
        }
        return sb.toString()
    }

    /** Removes one level of backslash escaping. */
    fun unescape(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            if (s[i] == '\\' && i + 1 < s.length) { sb.append(s[i + 1]); i += 2 } else { sb.append(s[i]); i++ }
        }
        return sb.toString()
    }

    /** Splits on [sep] characters that are not backslash-escaped; escapes are left in the tokens. */
    fun splitUnescaped(s: String, sep: Char): List<String> {
        val parts = ArrayList<String>()
        val cur = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) { cur.append(c).append(s[i + 1]); i += 2; continue }
            if (c == sep) { parts.add(cur.toString()); cur.setLength(0) } else cur.append(c)
            i++
        }
        parts.add(cur.toString())
        return parts
    }

    fun indexOfUnescaped(s: String, ch: Char): Int {
        var i = 0
        while (i < s.length) {
            if (s[i] == '\\') { i += 2; continue }
            if (s[i] == ch) return i
            i++
        }
        return -1
    }

    /** vCard / iCalendar text escaping (RFC 6350 / RFC 5545). */
    fun escapeVText(s: String): String =
        s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\r\n", "\\n").replace("\n", "\\n").replace("\r", "\\n")

    fun unescapeVText(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                val n = s[i + 1]
                sb.append(if (n == 'n' || n == 'N') '\n' else n); i += 2
            } else { sb.append(c); i++ }
        }
        return sb.toString()
    }

    /** True if [s] contains control characters other than (optionally) line breaks and tabs. */
    fun hasControlChars(s: String, allowNewlines: Boolean): Boolean = s.any { c ->
        c.code < 0x20 && !(allowNewlines && (c == '\n' || c == '\r' || c == '\t')) || c.code == 0x7F
    }

    fun singleLine(s: String): String = s.replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ').trim()

    /** Keeps digits and a single leading '+', for `tel:` / `smsto:` URIs. */
    fun normalizePhone(s: String): String {
        val trimmed = s.trim()
        val digits = trimmed.filter { it.isDigit() }
        return if (trimmed.startsWith("+")) "+$digits" else digits
    }
}
