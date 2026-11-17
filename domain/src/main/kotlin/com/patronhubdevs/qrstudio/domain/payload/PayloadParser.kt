package com.patronhubdevs.qrstudio.domain.payload

import com.patronhubdevs.qrstudio.domain.security.UrlParser
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/**
 * Recognises the text found in a scanned code. Total and side-effect free: it never throws, never opens anything,
 * and returns [QrPayload.Malformed] (not a guess) when content claims a structured format but is invalid.
 */
object PayloadParser {
    private const val MAX_PARSE_LENGTH = 20_000
    private val DANGEROUS_OR_APP_SCHEMES = setOf(
        "javascript", "vbscript", "data", "file", "blob", "intent", "content", "market", "android-app", "ftp", "sftp", "ssh", "ws", "wss",
    )
    private val ICAL_DATE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss", Locale.ROOT)
    private val ICAL_DATE_TIME_SHORT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmm", Locale.ROOT)
    private val ICAL_DATE = DateTimeFormatter.ofPattern("yyyyMMdd", Locale.ROOT)

    fun parse(raw: String): QrPayload {
        if (raw.length > MAX_PARSE_LENGTH) return QrPayload.Text(raw)
        val s = raw.trimStart()
        return try {
            when {
                s.startsWith("WIFI:", true) -> parseWifi(raw, s.substring(5))
                s.startsWith("BEGIN:VCARD", true) -> parseVCard(raw, s)
                s.startsWith("MECARD:", true) -> parseMeCard(raw, s.substring(7))
                s.startsWith("BEGIN:VEVENT", true) || s.startsWith("BEGIN:VCALENDAR", true) -> parseEvent(raw, s)
                s.startsWith("mailto:", true) -> parseMailto(raw, s.substring(7))
                s.startsWith("MATMSG:", true) -> parseMatmsg(raw, s.substring(7))
                s.startsWith("smsto:", true) || s.startsWith("sms:", true) || s.startsWith("mmsto:", true) || s.startsWith("mms:", true) -> parseSms(raw, s)
                s.startsWith("tel:", true) -> parseTel(raw, s.substring(4))
                s.startsWith("geo:", true) -> parseGeo(raw, s.substring(4))
                s.startsWith("PRODUCT\n") || s.startsWith("PRODUCT\r\n") -> parseProduct(raw, s)
                isUrlLike(s) -> QrPayload.Url(raw.trim())
                else -> QrPayload.Text(raw)
            }
        } catch (e: RuntimeException) {
            // Defensive: parsing hostile input must never crash the scanner.
            QrPayload.Malformed(PayloadType.TEXT, raw, "The content could not be interpreted.")
        }
    }

    private fun isUrlLike(s: String): Boolean {
        val t = s.trim()
        if (t.startsWith("www.", true) && !t.contains(' ')) return true
        val parts = UrlParser.parse(t) ?: return false
        return parts.scheme == "http" || parts.scheme == "https" || parts.scheme in DANGEROUS_OR_APP_SCHEMES || (parts.hasAuthority && !t.contains(' '))
    }

    private fun keyValues(body: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        for (token in TextUtils.splitUnescaped(body, ';')) {
            if (token.isEmpty()) continue
            val idx = TextUtils.indexOfUnescaped(token, ':')
            if (idx <= 0) continue
            val key = token.substring(0, idx).uppercase(Locale.ROOT)
            if (key !in map) map[key] = TextUtils.unescape(token.substring(idx + 1))
        }
        return map
    }

    private fun parseWifi(raw: String, body: String): QrPayload {
        val kv = keyValues(body)
        val ssid = kv["S"].orEmpty()
        if (ssid.isEmpty()) return QrPayload.Malformed(PayloadType.WIFI, raw, "The Wi-Fi code has no network name.")
        val password = kv["P"].orEmpty()
        val security = when (kv["T"].orEmpty().uppercase(Locale.ROOT)) {
            "" -> if (password.isEmpty()) WifiSecurity.NONE else WifiSecurity.WPA
            "NOPASS", "NONE" -> WifiSecurity.NONE
            "WEP" -> WifiSecurity.WEP
            "WPA", "WPA2", "WPA/WPA2", "WPA2-PSK", "WPA-PSK" -> WifiSecurity.WPA
            "SAE", "WPA3" -> WifiSecurity.WPA3
            else -> return QrPayload.Malformed(PayloadType.WIFI, raw, "Unsupported Wi-Fi security type '${kv["T"]!!.take(20)}'.")
        }
        return QrPayload.Wifi(ssid, password, security, kv["H"].equals("true", ignoreCase = true))
    }

    /** Unfolds RFC 6350/5545 continuation lines and splits each into (NAME, params, value). */
    private data class Line(val name: String, val params: String, val value: String)

    private fun contentLines(text: String): List<Line> {
        val unfolded = ArrayList<String>()
        for (l in text.split("\r\n", "\n", "\r")) {
            if ((l.startsWith(" ") || l.startsWith("\t")) && unfolded.isNotEmpty()) unfolded[unfolded.size - 1] += l.substring(1) else unfolded += l
        }
        return unfolded.mapNotNull { l ->
            val colon = l.indexOf(':')
            if (colon <= 0) return@mapNotNull null
            val head = l.substring(0, colon)
            val semi = head.indexOf(';')
            var name = (if (semi >= 0) head.substring(0, semi) else head).uppercase(Locale.ROOT)
            name = name.substringAfterLast('.') // drop vCard group prefixes such as item1.TEL
            Line(name, if (semi >= 0) head.substring(semi + 1) else "", l.substring(colon + 1))
        }
    }

    private fun parseVCard(raw: String, s: String): QrPayload {
        val lines = contentLines(s)
        fun first(name: String) = lines.firstOrNull { it.name == name }?.value?.let { TextUtils.unescapeVText(it).trim() }.orEmpty()
        val n = lines.firstOrNull { it.name == "N" }?.value?.let { TextUtils.splitUnescaped(it, ';').map { p -> TextUtils.unescapeVText(p).trim() } }.orEmpty()
        val family = n.getOrNull(0).orEmpty()
        val given = n.getOrNull(1).orEmpty()
        val org = lines.firstOrNull { it.name == "ORG" }?.value
            ?.let { TextUtils.unescapeVText(TextUtils.splitUnescaped(it, ';').first()).trim() }.orEmpty()
        val adr = lines.firstOrNull { it.name == "ADR" }?.value
            ?.let { TextUtils.splitUnescaped(it, ';').map { p -> TextUtils.unescapeVText(p).trim() }.filter { p -> p.isNotEmpty() }.joinToString(", ") }.orEmpty()
        val phone = lines.firstOrNull { it.name == "TEL" }?.value?.trim().orEmpty()
        val email = lines.firstOrNull { it.name == "EMAIL" }?.value?.trim().orEmpty()
        val url = lines.firstOrNull { it.name == "URL" }?.value?.trim().orEmpty()
        val note = first("NOTE")
        val fn = first("FN")
        if (family.isEmpty() && given.isEmpty() && org.isNotEmpty() && (fn.isEmpty() || fn == org)) {
            return QrPayload.Business(org, first("CATEGORIES"), phone, email, url, adr, note.removePrefix("Hours: "))
        }
        val c = QrPayload.Contact(
            firstName = given.ifEmpty { if (family.isEmpty()) fn else "" }, lastName = family, organization = org, jobTitle = first("TITLE"),
            phone = phone, email = email, website = url, address = adr, note = note,
        )
        val empty = listOf(c.firstName, c.lastName, c.organization, c.phone, c.email, c.website, c.address, c.note).all { it.isEmpty() }
        return if (empty) QrPayload.Malformed(PayloadType.CONTACT, raw, "The contact card is empty.") else c
    }

    private fun parseMeCard(raw: String, body: String): QrPayload {
        val kv = keyValues(body)
        val nameParts = TextUtils.splitUnescaped(kv["N"].orEmpty(), ',')
        val c = QrPayload.Contact(
            firstName = TextUtils.unescape(nameParts.getOrNull(1).orEmpty()), lastName = TextUtils.unescape(nameParts.getOrNull(0).orEmpty()),
            phone = kv["TEL"].orEmpty(), email = kv["EMAIL"].orEmpty(), website = kv["URL"].orEmpty(), address = kv["ADR"].orEmpty(), note = kv["NOTE"].orEmpty(),
        )
        val empty = listOf(c.firstName, c.lastName, c.phone, c.email, c.website, c.address, c.note).all { it.isEmpty() }
        return if (empty) QrPayload.Malformed(PayloadType.CONTACT, raw, "The contact card is empty.") else c
    }

    private fun parseEvent(raw: String, s: String): QrPayload {
        val lines = contentLines(s)
        val begin = lines.indexOfFirst { it.name == "BEGIN" && it.value.equals("VEVENT", true) }
        val scope = if (begin >= 0) lines.drop(begin + 1).takeWhile { !(it.name == "END" && it.value.equals("VEVENT", true)) } else lines
        fun find(name: String) = scope.firstOrNull { it.name == name }
        val startLine = find("DTSTART") ?: return QrPayload.Malformed(PayloadType.CALENDAR, raw, "The event has no start time.")
        val allDay = startLine.params.contains("VALUE=DATE", true) && !startLine.params.contains("DATE-TIME", true) || startLine.value.trim().length == 8
        val start = parseIcalTime(startLine.value) ?: return QrPayload.Malformed(PayloadType.CALENDAR, raw, "The event start time is not valid.")
        val endLine = find("DTEND")
        var end = endLine?.let { parseIcalTime(it.value) } ?: start
        if (allDay && endLine != null) end = end.minusDays(1) // iCalendar all-day DTEND is exclusive
        if (end.isBefore(start)) end = start
        fun text(name: String) = find(name)?.value?.let { TextUtils.unescapeVText(it).trim() }.orEmpty()
        return QrPayload.CalendarEvent(text("SUMMARY"), start, end, allDay, text("LOCATION"), text("DESCRIPTION"))
    }

    private fun parseIcalTime(value: String): LocalDateTime? {
        val v = value.trim()
        return try {
            when {
                v.length == 8 -> LocalDate.parse(v, ICAL_DATE).atStartOfDay()
                v.endsWith("Z") -> LocalDateTime.parse(v.dropLast(1), ICAL_DATE_TIME).atOffset(ZoneOffset.UTC).atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime()
                v.length == 13 -> LocalDateTime.parse(v, ICAL_DATE_TIME_SHORT)
                else -> LocalDateTime.parse(v, ICAL_DATE_TIME)
            }
        } catch (e: DateTimeParseException) { null }
    }

    private fun queryParams(query: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        for (pair in query.split('&')) {
            if (pair.isEmpty()) continue
            val eq = pair.indexOf('=')
            val key = (if (eq >= 0) pair.substring(0, eq) else pair).lowercase(Locale.ROOT)
            if (key !in map) map[key] = TextUtils.percentDecode(if (eq >= 0) pair.substring(eq + 1) else "")
        }
        return map
    }

    private fun parseMailto(raw: String, rest: String): QrPayload {
        val q = rest.indexOf('?')
        val to = TextUtils.percentDecode(if (q >= 0) rest.substring(0, q) else rest).trim()
        val params = if (q >= 0) queryParams(rest.substring(q + 1)) else emptyMap()
        if (to.isEmpty()) return QrPayload.Malformed(PayloadType.EMAIL, raw, "The email link has no recipient.")
        return QrPayload.Email(to, params["subject"].orEmpty(), params["body"].orEmpty())
    }

    private fun parseMatmsg(raw: String, body: String): QrPayload {
        val kv = keyValues(body)
        val to = kv["TO"].orEmpty().trim()
        if (to.isEmpty()) return QrPayload.Malformed(PayloadType.EMAIL, raw, "The email code has no recipient.")
        return QrPayload.Email(to, kv["SUB"].orEmpty(), kv["BODY"].orEmpty())
    }

    private fun parseSms(raw: String, s: String): QrPayload {
        val rest = s.substring(s.indexOf(':') + 1)
        val number: String
        var message = ""
        val q = rest.indexOf('?')
        val colon = rest.indexOf(':')
        if (q >= 0 && (colon < 0 || q < colon)) {
            number = TextUtils.percentDecode(rest.substring(0, q))
            message = queryParams(rest.substring(q + 1))["body"].orEmpty()
        } else if (colon >= 0) {
            number = TextUtils.percentDecode(rest.substring(0, colon)); message = rest.substring(colon + 1)
        } else number = TextUtils.percentDecode(rest)
        val n = number.trim()
        if (n.isEmpty()) return QrPayload.Malformed(PayloadType.SMS, raw, "The SMS code has no phone number.")
        return QrPayload.Sms(n, message)
    }

    private fun parseTel(raw: String, rest: String): QrPayload {
        val n = TextUtils.percentDecode(rest).trim()
        if (n.isEmpty() || !Regex("^[+0-9*#().\\-\\s;,pPwW]{1,40}$").matches(n)) return QrPayload.Malformed(PayloadType.PHONE, raw, "The phone number is not valid.")
        return QrPayload.Phone(n)
    }

    private fun parseGeo(raw: String, rest: String): QrPayload {
        val coordEnd = rest.indexOfAny(charArrayOf('?', ';')).let { if (it < 0) rest.length else it }
        val nums = rest.substring(0, coordEnd).split(',')
        val lat = nums.getOrNull(0)?.trim()?.toDoubleOrNull()
        val lon = nums.getOrNull(1)?.trim()?.toDoubleOrNull()
        if (lat == null || lon == null || !lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) {
            return QrPayload.Malformed(PayloadType.GEO, raw, "The coordinates are not valid.")
        }
        var label = ""
        val q = rest.indexOf('?')
        if (q >= 0) {
            val qv = queryParams(rest.substring(q + 1))["q"].orEmpty()
            // Android convention: q=<lat>,<lon>(<label>); otherwise q is a free-text label (or the bare coordinates).
            val coordsWithLabel = Regex("^-?[0-9.]+,-?[0-9.]+\\((.*)\\)$").find(qv)
            label = coordsWithLabel?.groupValues?.get(1)
                ?: qv.takeIf { it.isNotEmpty() && !Regex("^-?[0-9.]+,-?[0-9.]+$").matches(it) }.orEmpty()
        }
        return QrPayload.Geo(lat, lon, label)
    }

    private fun parseProduct(raw: String, s: String): QrPayload {
        val kv = LinkedHashMap<String, String>()
        for (line in s.split("\r\n", "\n").drop(1)) {
            val idx = line.indexOf(':')
            if (idx > 0) kv.putIfAbsent(line.substring(0, idx).trim().lowercase(Locale.ROOT), line.substring(idx + 1).trim())
        }
        val name = kv["name"].orEmpty()
        if (name.isEmpty()) return QrPayload.Malformed(PayloadType.PRODUCT, raw, "The product has no name.")
        return QrPayload.Product(name, kv["brand"].orEmpty(), kv["gtin"].orEmpty(), kv["sku"].orEmpty(), kv["price"].orEmpty(), kv["url"].orEmpty(), kv["description"].orEmpty())
    }
}
