package com.example.coupontracker.llm.gemma

enum class StrictJsonEnvelopeFraming {
    DIRECT,
    JSON_FENCE,
    PLAIN_FENCE
}

enum class StrictJsonEnvelopeFailure {
    FRAMING_INVALID,
    SYNTAX_INVALID
}

sealed interface StrictJsonEnvelopeResult {
    data class Complete(
        val canonicalJson: String,
        val framing: StrictJsonEnvelopeFraming
    ) : StrictJsonEnvelopeResult

    data object Incomplete : StrictJsonEnvelopeResult
    data class Rejected(val failure: StrictJsonEnvelopeFailure) : StrictJsonEnvelopeResult
}

/** One content-free framing contract shared by native completion and strict parsing. */
object StrictJsonEnvelopeNormalizer {
    internal const val MAX_JSON_CHARS = 16 * 1024
    internal const val MAX_NESTING_DEPTH = 64
    private const val MAX_ENVELOPE_OVERHEAD_CHARS = 32

    fun inspect(raw: String): StrictJsonEnvelopeResult {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return StrictJsonEnvelopeResult.Incomplete
        if (trimmed.length > MAX_JSON_CHARS + MAX_ENVELOPE_OVERHEAD_CHARS) {
            return StrictJsonEnvelopeResult.Rejected(
                StrictJsonEnvelopeFailure.SYNTAX_INVALID
            )
        }
        return when {
            trimmed.startsWith('{') -> inspectDirect(trimmed, StrictJsonEnvelopeFraming.DIRECT)
            trimmed.startsWith("```") -> inspectFence(trimmed)
            else -> StrictJsonEnvelopeResult.Rejected(
                StrictJsonEnvelopeFailure.FRAMING_INVALID
            )
        }
    }

    private fun inspectFence(value: String): StrictJsonEnvelopeResult {
        val headerEnd = value.indexOf('\n')
        if (headerEnd < 0) return StrictJsonEnvelopeResult.Incomplete
        val header = value.substring(0, headerEnd).trimEnd('\r')
        val framing = when (header) {
            "```json" -> StrictJsonEnvelopeFraming.JSON_FENCE
            "```" -> StrictJsonEnvelopeFraming.PLAIN_FENCE
            else -> return StrictJsonEnvelopeResult.Rejected(
                StrictJsonEnvelopeFailure.FRAMING_INVALID
            )
        }
        val afterHeader = value.substring(headerEnd + 1)
        val closing = afterHeader.lastIndexOf("```")
        if (closing < 0) return StrictJsonEnvelopeResult.Incomplete
        if (afterHeader.substring(closing + 3).isNotBlank()) {
            return StrictJsonEnvelopeResult.Rejected(
                StrictJsonEnvelopeFailure.FRAMING_INVALID
            )
        }
        val body = afterHeader.substring(0, closing).trim()
        return inspectDirect(body, framing)
    }

    private fun inspectDirect(
        value: String,
        framing: StrictJsonEnvelopeFraming
    ): StrictJsonEnvelopeResult {
        if (!value.startsWith('{')) {
            return StrictJsonEnvelopeResult.Rejected(
                StrictJsonEnvelopeFailure.FRAMING_INVALID
            )
        }
        return when (val structure = scanObject(value)) {
            ObjectStructure.Incomplete -> StrictJsonEnvelopeResult.Incomplete
            ObjectStructure.Invalid -> StrictJsonEnvelopeResult.Rejected(
                StrictJsonEnvelopeFailure.SYNTAX_INVALID
            )
            is ObjectStructure.Complete -> {
                if (value.substring(structure.endExclusive).isNotBlank()) {
                    StrictJsonEnvelopeResult.Rejected(
                        StrictJsonEnvelopeFailure.FRAMING_INVALID
                    )
                } else {
                    val canonical = value.substring(0, structure.endExclusive)
                    if (StrictJsonSyntaxValidator.isValidRootObject(canonical)) {
                        StrictJsonEnvelopeResult.Complete(canonical, framing)
                    } else {
                        StrictJsonEnvelopeResult.Rejected(
                            StrictJsonEnvelopeFailure.SYNTAX_INVALID
                        )
                    }
                }
            }
        }
    }

    private fun scanObject(value: String): ObjectStructure {
        var depth = 0
        var inString = false
        var escaped = false
        value.forEachIndexed { index, char ->
            when {
                escaped -> escaped = false
                char == '\\' && inString -> escaped = true
                char == '"' -> inString = !inString
                inString -> Unit
                char == '{' -> depth++
                char == '}' -> {
                    depth--
                    if (depth < 0) return ObjectStructure.Invalid
                    if (depth == 0) return ObjectStructure.Complete(index + 1)
                }
            }
        }
        return if (depth > 0 || inString || escaped) {
            ObjectStructure.Incomplete
        } else {
            ObjectStructure.Invalid
        }
    }

    private sealed interface ObjectStructure {
        data class Complete(val endExclusive: Int) : ObjectStructure
        data object Incomplete : ObjectStructure
        data object Invalid : ObjectStructure
    }
}

/** Strict RFC-style JSON syntax; deliberately does not inherit org.json leniency. */
private class StrictJsonSyntaxValidator(private val source: String) {
    private var index = 0

    fun parseRootObject(): Boolean {
        if (source.length > StrictJsonEnvelopeNormalizer.MAX_JSON_CHARS) return false
        skipWhitespace()
        if (!parseObject(depth = 1)) return false
        skipWhitespace()
        return index == source.length
    }

    private fun parseValue(depth: Int): Boolean {
        skipWhitespace()
        if (index >= source.length) return false
        return when (source[index]) {
            '{' -> parseObject(depth + 1)
            '[' -> parseArray(depth + 1)
            '"' -> parseString() != null
            't' -> consumeLiteral("true")
            'f' -> consumeLiteral("false")
            'n' -> consumeLiteral("null")
            '-', in '0'..'9' -> parseNumber()
            else -> false
        }
    }

    private fun parseObject(depth: Int): Boolean {
        if (depth > StrictJsonEnvelopeNormalizer.MAX_NESTING_DEPTH) return false
        if (!consume('{')) return false
        skipWhitespace()
        if (consume('}')) return true
        val keys = mutableSetOf<String>()
        while (true) {
            skipWhitespace()
            val key = parseString() ?: return false
            if (!keys.add(key)) return false
            skipWhitespace()
            if (!consume(':') || !parseValue(depth)) return false
            skipWhitespace()
            when {
                consume('}') -> return true
                consume(',') -> {
                    skipWhitespace()
                    if (peek('}')) return false
                }
                else -> return false
            }
        }
    }

    private fun parseArray(depth: Int): Boolean {
        if (depth > StrictJsonEnvelopeNormalizer.MAX_NESTING_DEPTH) return false
        if (!consume('[')) return false
        skipWhitespace()
        if (consume(']')) return true
        while (true) {
            if (!parseValue(depth)) return false
            skipWhitespace()
            when {
                consume(']') -> return true
                consume(',') -> {
                    skipWhitespace()
                    if (peek(']')) return false
                }
                else -> return false
            }
        }
    }

    private fun parseString(): String? {
        if (!consume('"')) return null
        val value = StringBuilder()
        while (index < source.length) {
            val char = source[index++]
            when {
                char == '"' -> return value.toString()
                char == '\\' -> {
                    if (index >= source.length) return null
                    when (val escaped = source[index++]) {
                        '"', '\\', '/' -> value.append(escaped)
                        'b' -> value.append('\b')
                        'f' -> value.append('\u000C')
                        'n' -> value.append('\n')
                        'r' -> value.append('\r')
                        't' -> value.append('\t')
                        'u' -> {
                            val first = parseUnicodeEscape() ?: return null
                            when {
                                first.isHighSurrogate() -> {
                                    if (index + 2 > source.length ||
                                        source[index] != '\\' || source[index + 1] != 'u'
                                    ) return null
                                    index += 2
                                    val second = parseUnicodeEscape() ?: return null
                                    if (!second.isLowSurrogate()) return null
                                    value.append(first).append(second)
                                }
                                first.isLowSurrogate() -> return null
                                else -> value.append(first)
                            }
                        }
                        else -> return null
                    }
                }
                char.code < 0x20 -> return null
                char.isHighSurrogate() -> {
                    if (index >= source.length || !source[index].isLowSurrogate()) return null
                    value.append(char).append(source[index++])
                }
                char.isLowSurrogate() -> return null
                else -> value.append(char)
            }
        }
        return null
    }

    private fun parseUnicodeEscape(): Char? {
        if (index + 4 > source.length) return null
        var value = 0
        repeat(4) {
            val digit = source[index++].asciiHexValue() ?: return null
            value = value * 16 + digit
        }
        return value.toChar()
    }

    private fun parseNumber(): Boolean {
        consume('-')
        if (index >= source.length) return false
        when (source[index]) {
            '0' -> {
                index++
                if (index < source.length && source[index].isAsciiDigit()) return false
            }
            in '1'..'9' -> while (index < source.length && source[index].isAsciiDigit()) index++
            else -> return false
        }
        if (consume('.')) {
            val fractionStart = index
            while (index < source.length && source[index].isAsciiDigit()) index++
            if (index == fractionStart) return false
        }
        if (index < source.length && source[index] in setOf('e', 'E')) {
            index++
            if (index < source.length && source[index] in setOf('+', '-')) index++
            val exponentStart = index
            while (index < source.length && source[index].isAsciiDigit()) index++
            if (index == exponentStart) return false
        }
        return true
    }

    private fun consumeLiteral(value: String): Boolean {
        if (!source.startsWith(value, index)) return false
        index += value.length
        return true
    }

    private fun consume(expected: Char): Boolean {
        if (!peek(expected)) return false
        index++
        return true
    }

    private fun peek(expected: Char): Boolean =
        index < source.length && source[index] == expected

    private fun skipWhitespace() {
        while (index < source.length && source[index] in JSON_WHITESPACE) index++
    }

    private fun Char.isAsciiDigit(): Boolean = this in '0'..'9'

    private fun Char.asciiHexValue(): Int? = when (this) {
        in '0'..'9' -> code - '0'.code
        in 'a'..'f' -> code - 'a'.code + 10
        in 'A'..'F' -> code - 'A'.code + 10
        else -> null
    }

    companion object {
        private val JSON_WHITESPACE = setOf(' ', '\t', '\n', '\r')

        fun isValidRootObject(source: String): Boolean =
            StrictJsonSyntaxValidator(source).parseRootObject()
    }
}
