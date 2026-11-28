package com.patronhubdevs.qrstudio.domain.shield

class JsonException(message: String) : IllegalArgumentException(message)

/**
 * A small, strict JSON reader for the few small API answers QR Shield reads. Bounded size and depth; only throws [JsonException].
 * Results: Map<String, Any?>, List<Any?>, String, Double, Boolean or null.
 */
object MiniJson {
    private const val MAX_CHARS = 256 * 1024
    private const val MAX_DEPTH = 16

    fun parse(text: String): Any? {
        if (text.length > MAX_CHARS) throw JsonException("too large")
        val r = Reader(text); r.ws(); val v = r.value(0); r.ws()
        if (!r.done) throw JsonException("trailing data")
        return v
    }

    private class Reader(val s: String) {
        var i = 0
        val done get() = i >= s.length
        fun ws() { while (i < s.length && (s[i] == ' ' || s[i] == '\n' || s[i] == '\r' || s[i] == '\t')) i++ }
        fun value(depth: Int): Any? {
            if (depth > MAX_DEPTH) throw JsonException("too deep")
            if (done) throw JsonException("unexpected end")
            return when (s[i]) {
                '{' -> obj(depth); '[' -> arr(depth); '"' -> str()
                't' -> lit("true", true); 'f' -> lit("false", false); 'n' -> lit("null", null)
                else -> num()
            }
        }
        fun lit(w: String, v: Any?): Any? { if (!s.startsWith(w, i)) throw JsonException("bad literal"); i += w.length; return v }
        fun num(): Double { val st = i; while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++; return s.substring(st, i).toDoubleOrNull() ?: throw JsonException("bad number") }
        fun str(): String {
            i++; val sb = StringBuilder()
            while (true) {
                if (done) throw JsonException("unterminated string")
                val c = s[i++]
                when {
                    c == '"' -> return sb.toString()
                    c == '\\' -> {
                        if (done) throw JsonException("bad escape")
                        when (val e = s[i++]) {
                            '"', '\\', '/' -> sb.append(e); 'b' -> sb.append('\b'); 'f' -> sb.append('\u000C'); 'n' -> sb.append('\n'); 'r' -> sb.append('\r'); 't' -> sb.append('\t')
                            'u' -> { if (i + 4 > s.length) throw JsonException("bad escape"); sb.append(s.substring(i, i + 4).toIntOrNull(16)?.toChar() ?: throw JsonException("bad escape")); i += 4 }
                            else -> throw JsonException("bad escape")
                        }
                    }
                    c < ' ' -> throw JsonException("control character in string")
                    else -> sb.append(c)
                }
            }
        }
        fun arr(depth: Int): List<Any?> {
            i++; val out = ArrayList<Any?>(); ws()
            if (!done && s[i] == ']') { i++; return out }
            while (true) {
                ws(); out += value(depth + 1); ws()
                if (done) throw JsonException("unterminated array")
                if (s[i] == ',') { i++; continue }
                if (s[i] == ']') { i++; return out }
                throw JsonException("bad array")
            }
        }
        fun obj(depth: Int): Map<String, Any?> {
            i++; val out = LinkedHashMap<String, Any?>(); ws()
            if (!done && s[i] == '}') { i++; return out }
            while (true) {
                ws(); if (done || s[i] != '"') throw JsonException("bad key")
                val k = str(); ws(); if (done || s[i] != ':') throw JsonException("missing colon"); i++; ws()
                out[k] = value(depth + 1); ws()
                if (done) throw JsonException("unterminated object")
                if (s[i] == ',') { i++; continue }
                if (s[i] == '}') { i++; return out }
                throw JsonException("bad object")
            }
        }
    }
}
