package com.example.couponprototype

import org.json.JSONObject

/** Strict JSON validation before org.json can collapse duplicate object keys. */
internal object StrictGemmaJson {
    private const val MAX_DEPTH = 32

    fun parseObject(raw: String, maxChars: Int): JSONObject? {
        if (maxChars <= 0 || raw.isEmpty() || raw.length > maxChars) return null
        if (raw.first() != '{' || raw.last() != '}') return null
        return runCatching {
            Parser(raw).parseRootObject()
            JSONObject(raw)
        }.getOrNull()
    }

    private class Parser(private val text: String) {
        private var index = 0

        fun parseRootObject() {
            parseObject(depth = 1)
            if (index != text.length) fail()
        }

        private fun parseValue(depth: Int) {
            if (depth > MAX_DEPTH || index >= text.length) fail()
            when (text[index]) {
                '{' -> parseObject(depth)
                '[' -> parseArray(depth)
                '"' -> parseString()
                't' -> parseLiteral("true")
                'f' -> parseLiteral("false")
                'n' -> parseLiteral("null")
                '-', in '0'..'9' -> parseNumber()
                else -> fail()
            }
        }

        private fun parseObject(depth: Int) {
            expect('{')
            skipWhitespace()
            if (takeIf('}')) return
            val keys = mutableSetOf<String>()
            while (true) {
                if (index >= text.length || text[index] != '"') fail()
                val key = parseString()
                if (!keys.add(key)) fail()
                skipWhitespace()
                expect(':')
                skipWhitespace()
                parseValue(depth + 1)
                skipWhitespace()
                when {
                    takeIf('}') -> return
                    takeIf(',') -> {
                        skipWhitespace()
                        if (index >= text.length || text[index] == '}') fail()
                    }
                    else -> fail()
                }
            }
        }

        private fun parseArray(depth: Int) {
            expect('[')
            skipWhitespace()
            if (takeIf(']')) return
            while (true) {
                parseValue(depth + 1)
                skipWhitespace()
                when {
                    takeIf(']') -> return
                    takeIf(',') -> {
                        skipWhitespace()
                        if (index >= text.length || text[index] == ']') fail()
                    }
                    else -> fail()
                }
            }
        }

        private fun parseString(): String {
            expect('"')
            val decoded = StringBuilder()
            while (index < text.length) {
                val char = text[index++]
                when {
                    char == '"' -> return decoded.toString()
                    char == '\\' -> parseEscape(decoded)
                    char.code < 0x20 -> fail()
                    Character.isHighSurrogate(char) -> {
                        if (index >= text.length) fail()
                        val low = text[index++]
                        if (!Character.isLowSurrogate(low)) fail()
                        decoded.append(char).append(low)
                    }
                    Character.isLowSurrogate(char) -> fail()
                    else -> decoded.append(char)
                }
            }
            fail()
        }

        private fun parseEscape(decoded: StringBuilder) {
            if (index >= text.length) fail()
            when (val escaped = text[index++]) {
                '"', '\\', '/' -> decoded.append(escaped)
                'b' -> decoded.append('\b')
                'f' -> decoded.append('\u000c')
                'n' -> decoded.append('\n')
                'r' -> decoded.append('\r')
                't' -> decoded.append('\t')
                'u' -> {
                    val first = parseHexCodeUnit()
                    when {
                        Character.isHighSurrogate(first) -> {
                            if (index + 2 > text.length || text[index] != '\\' || text[index + 1] != 'u') fail()
                            index += 2
                            val low = parseHexCodeUnit()
                            if (!Character.isLowSurrogate(low)) fail()
                            decoded.append(first).append(low)
                        }
                        Character.isLowSurrogate(first) -> fail()
                        else -> decoded.append(first)
                    }
                }
                else -> fail()
            }
        }

        private fun parseHexCodeUnit(): Char {
            if (index + 4 > text.length) fail()
            var value = 0
            repeat(4) {
                val digit = text[index++].digitToIntOrNull(16) ?: fail()
                value = value * 16 + digit
            }
            return value.toChar()
        }

        private fun parseNumber() {
            takeIf('-')
            if (index >= text.length) fail()
            if (text[index] == '0') {
                index++
                if (index < text.length && text[index] in '0'..'9') fail()
            } else {
                if (text[index] !in '1'..'9') fail()
                while (index < text.length && text[index] in '0'..'9') index++
            }
            if (takeIf('.')) {
                if (index >= text.length || text[index] !in '0'..'9') fail()
                while (index < text.length && text[index] in '0'..'9') index++
            }
            if (index < text.length && (text[index] == 'e' || text[index] == 'E')) {
                index++
                if (index < text.length && (text[index] == '+' || text[index] == '-')) index++
                if (index >= text.length || text[index] !in '0'..'9') fail()
                while (index < text.length && text[index] in '0'..'9') index++
            }
        }

        private fun parseLiteral(literal: String) {
            if (!text.startsWith(literal, index)) fail()
            index += literal.length
        }

        private fun skipWhitespace() {
            while (index < text.length && text[index] in JSON_WHITESPACE) index++
        }

        private fun expect(expected: Char) {
            if (index >= text.length || text[index] != expected) fail()
            index++
        }

        private fun takeIf(expected: Char): Boolean {
            if (index >= text.length || text[index] != expected) return false
            index++
            return true
        }

        private fun fail(): Nothing = throw IllegalArgumentException("Invalid strict JSON")
    }

    private val JSON_WHITESPACE = charArrayOf(' ', '\t', '\n', '\r')
}
