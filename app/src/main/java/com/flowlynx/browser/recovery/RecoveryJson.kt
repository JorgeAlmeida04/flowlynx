package com.flowlynx.browser.recovery

/**
 * Minimal JSON parser/stringifier for checkpoint envelopes.
 *
 * Pure-JVM with no Android/Gecko dependencies so sanitizer/storage
 * round-trips stay unit-testable. Supports the subset we produce and expect
 * from engine snapshots: objects, arrays, strings (with standard escapes),
 * numbers, booleans, and null.
 */
object RecoveryJson {

    fun parse(text: String): Any? {
        val parser = Parser(text)
        parser.skipWs()
        val value = parser.parseValue()
        parser.skipWs()
        if (parser.pos != text.length) throw IllegalArgumentException("trailing data after JSON value")
        return value
    }

    fun parseObject(text: String): Map<String, Any?>? {
        val value = try {
            parse(text)
        } catch (_: Exception) {
            return null
        }
        @Suppress("UNCHECKED_CAST")
        return value as? Map<String, Any?>
    }

    fun stringify(value: Any?): String = buildString {
        appendValue(value)
    }

    private fun StringBuilder.appendValue(value: Any?) {
        when (value) {
            null -> append("null")
            is String -> appendQuoted(value)
            is Boolean -> append(if (value) "true" else "false")
            is Number -> append(numberText(value))
            is Map<*, *> -> {
                append('{')
                // Canonical key order for stable round-trips.
                val entries = value.entries
                    .filter { it.key is String }
                    .sortedBy { it.key as String }
                entries.forEachIndexed { index, entry ->
                    if (index > 0) append(',')
                    appendQuoted(entry.key as String)
                    append(':')
                    appendValue(entry.value)
                }
                append('}')
            }
            is List<*> -> {
                append('[')
                value.forEachIndexed { index, item ->
                    if (index > 0) append(',')
                    appendValue(item)
                }
                append(']')
            }
            else -> appendQuoted(value.toString())
        }
    }

    private fun numberText(value: Number): String = when (value) {
        is Long, is Int, is Short, is Byte -> value.toLong().toString()
        is Double -> {
            val d = value.toDouble()
            if (d.isNaN() || d.isInfinite()) "null"
            else if (d == kotlin.math.floor(d) && !d.isInfinite()) d.toLong().toString()
            else d.toString()
        }
        is Float -> {
            val d = value.toDouble()
            if (d.isNaN() || d.isInfinite()) "null"
            else d.toString()
        }
        else -> value.toLong().toString()
    }

    private fun StringBuilder.appendQuoted(raw: String) {
        append('"')
        for (ch in raw) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) {
                    append("\\u%04x".format(ch.code))
                } else {
                    append(ch)
                }
            }
        }
        append('"')
    }

    private class Parser(val text: String) {
        var pos: Int = 0

        fun skipWs() {
            while (pos < text.length && text[pos].isWhitespace()) pos++
        }

        fun parseValue(): Any? {
            skipWs()
            if (pos >= text.length) throw IllegalArgumentException("unexpected end of JSON")
            return when (text[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> parseLiteral("true", true)
                'f' -> parseLiteral("false", false)
                'n' -> parseLiteral("null", null)
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("unexpected char at $pos: ${text[pos]}")
            }
        }

        private fun parseLiteral(literal: String, value: Any?): Any? {
            if (!text.startsWith(literal, pos)) throw IllegalArgumentException("bad literal at $pos")
            pos += literal.length
            return value
        }

        private fun parseObject(): Map<String, Any?> {
            pos++ // {
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (pos < text.length && text[pos] == '}') {
                pos++
                return map
            }
            while (true) {
                skipWs()
                if (pos >= text.length || text[pos] != '"') {
                    throw IllegalArgumentException("expected string key at $pos")
                }
                val key = parseString()
                skipWs()
                if (pos >= text.length || text[pos] != ':') {
                    throw IllegalArgumentException("expected ':' at $pos")
                }
                pos++
                val value = parseValue()
                map[key] = value
                skipWs()
                if (pos >= text.length) throw IllegalArgumentException("unterminated object")
                when (text[pos]) {
                    ',' -> { pos++; continue }
                    '}' -> { pos++; return map }
                    else -> throw IllegalArgumentException("unexpected char in object at $pos")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            pos++ // [
            val list = ArrayList<Any?>()
            skipWs()
            if (pos < text.length && text[pos] == ']') {
                pos++
                return list
            }
            while (true) {
                val value = parseValue()
                list.add(value)
                skipWs()
                if (pos >= text.length) throw IllegalArgumentException("unterminated array")
                when (text[pos]) {
                    ',' -> { pos++; continue }
                    ']' -> { pos++; return list }
                    else -> throw IllegalArgumentException("unexpected char in array at $pos")
                }
            }
        }

        private fun parseString(): String {
            pos++ // opening quote
            val out = StringBuilder()
            while (pos < text.length) {
                val ch = text[pos++]
                when (ch) {
                    '"' -> return out.toString()
                    '\\' -> {
                        if (pos >= text.length) throw IllegalArgumentException("bad escape")
                        when (val esc = text[pos++]) {
                            '"', '\\', '/' -> out.append(esc)
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (pos + 4 > text.length) throw IllegalArgumentException("bad unicode escape")
                                val hex = text.substring(pos, pos + 4)
                                pos += 4
                                out.append(hex.toInt(16).toChar())
                            }
                            else -> throw IllegalArgumentException("bad escape: $esc")
                        }
                    }
                    else -> out.append(ch)
                }
            }
            throw IllegalArgumentException("unterminated string")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (pos < text.length && text[pos] == '-') pos++
            while (pos < text.length && text[pos].isDigit()) pos++
            var isDouble = false
            if (pos < text.length && text[pos] == '.') {
                isDouble = true
                pos++
                while (pos < text.length && text[pos].isDigit()) pos++
            }
            if (pos < text.length && (text[pos] == 'e' || text[pos] == 'E')) {
                isDouble = true
                pos++
                if (pos < text.length && (text[pos] == '+' || text[pos] == '-')) pos++
                while (pos < text.length && text[pos].isDigit()) pos++
            }
            val raw = text.substring(start, pos)
            return if (isDouble) {
                raw.toDoubleOrNull() ?: throw IllegalArgumentException("bad number: $raw")
            } else {
                raw.toLongOrNull() ?: throw IllegalArgumentException("bad number: $raw")
            }
        }
    }
}
