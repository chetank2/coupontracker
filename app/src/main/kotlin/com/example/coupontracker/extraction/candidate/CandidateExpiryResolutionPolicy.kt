package com.example.coupontracker.extraction.candidate

import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatterBuilder
import java.time.format.DateTimeParseException
import java.util.Locale
import java.util.Calendar
import java.util.Date

data class CandidateExpiryResolution(
    val date: Date? = null,
    val relative: Boolean = false,
    val reviewReason: String? = null,
    val signalState: CandidateExpirySignalState = CandidateExpirySignalState.NONE
)

enum class CandidateExpirySignalState {
    NONE,
    ABSOLUTE_DATE,
    RELATIVE_DAYS,
    RELATIVE_HOURS,
    CONFLICTING
}

data class CandidateExpirySignals(
    val state: CandidateExpirySignalState,
    val count: Int,
    val relativeAmount: Int? = null
)

/** Exact candidate expiry authority. Values originate only from crop OCR. */
object CandidateExpiryResolutionPolicy {
    fun resolve(
        cropOcr: String,
        parsedDate: Date?,
        captureTimestamp: Date?,
        timestampSource: String,
        timestampConfidence: Double,
        isolatedReviewGrid: Boolean = false
    ): CandidateExpiryResolution {
        if (isolatedReviewGrid && parsedDate == null) {
            dayBadge(cropOcr)?.let { amount ->
                return relative(CandidateExpirySignals(CandidateExpirySignalState.RELATIVE_DAYS, 1, amount),
                    captureTimestamp, timestampSource, timestampConfidence)
            }
        }
        val shortDate = SHORT_DATE.findAll(cropOcr).toList()
        if (shortDate.size == 1 && signals(cropOcr).count == 0) {
            val capture = captureTimestamp?.takeIf {
                timestampSource in RELIABLE_TIMESTAMP_SOURCES &&
                    timestampConfidence >= MIN_RELIABLE_TIMESTAMP_CONFIDENCE
            } ?: return CandidateExpiryResolution(reviewReason = "RELATIVE_EXPIRY_TIMESTAMP_WEAK")
            val zone = ZoneId.systemDefault()
            val capturedDate = capture.toInstant().atZone(zone).toLocalDate()
            val label = shortDate.single().groupValues[1]
            val day = label.takeWhile(Char::isDigit)
            val month = label.drop(day.length).trim().take(3)
            val date = runCatching {
                LocalDate.parse("$day $month ${capturedDate.year}", SHORT_DATE_FORMAT)
            }.getOrNull()?.takeIf { !it.isBefore(capturedDate) }
            return CandidateExpiryResolution(
                date = date?.let { Date.from(it.plusDays(1).atStartOfDay(zone).toInstant().minusMillis(1)) },
                relative = true,
                reviewReason = if (date == null) "ABSOLUTE_EXPIRY_PARSE_FAILED" else null,
                signalState = CandidateExpirySignalState.ABSOLUTE_DATE
            )
        }
        val signals = signals(cropOcr)
        when (signals.state) {
            CandidateExpirySignalState.NONE -> return CandidateExpiryResolution()
            CandidateExpirySignalState.CONFLICTING -> return CandidateExpiryResolution(
                reviewReason = "EXPIRY_SIGNALS_CONFLICT",
                signalState = CandidateExpirySignalState.CONFLICTING
            )
            CandidateExpirySignalState.ABSOLUTE_DATE -> return withPrintedTime(cropOcr, parsedDate)?.let {
                CandidateExpiryResolution(
                    date = it,
                    signalState = CandidateExpirySignalState.ABSOLUTE_DATE
                )
            } ?: CandidateExpiryResolution(
                reviewReason = "ABSOLUTE_EXPIRY_PARSE_FAILED",
                signalState = CandidateExpirySignalState.ABSOLUTE_DATE
            )
            CandidateExpirySignalState.RELATIVE_HOURS,
            CandidateExpirySignalState.RELATIVE_DAYS -> Unit
        }
        return relative(signals, captureTimestamp, timestampSource, timestampConfidence)
    }

    // Keep the date parser's day. Only an attached labelled clock can refine its time.
    private fun withPrintedTime(text: String, parsed: Date?): Date? {
        if (parsed == null) return null
        val row = text.lineSequence().singleOrNull { ABSOLUTE_DATE.containsMatchIn(it) } ?: return parsed
        val suffix = row.substringAfter(ABSOLUTE_DATE.find(row)!!.value)
        if (!CLOCK.containsMatchIn(suffix)) return parsed
        if (!PRINTED_EXPIRY.containsMatchIn(row) || CLOCK.findAll(text).count() != 1) return null
        val time = TIME_SUFFIX.matchEntire(suffix)?.groupValues ?: return null
        val zone = ZoneId.systemDefault()
        val date = parsed.toInstant().atZone(zone).toLocalDate()
        if (date != printedDay(ABSOLUTE_DATE.find(row)!!.value)) return null
        val hour = time[1].toInt() % 12 + if (time[3].equals("PM", true)) 12 else 0
        val local = date.atTime(hour, time[2].toInt())
        val offset = zone.rules.getValidOffsets(local).singleOrNull() ?: return null
        return Date.from(local.toInstant(offset))
    }

    internal fun printedInstant(text: String): Date? {
        if (signals(text).state != CandidateExpirySignalState.ABSOLUTE_DATE || !CLOCK.containsMatchIn(text)) return null
        val line = text.lineSequence().singleOrNull { PRINTED_EXPIRY.containsMatchIn(it) } ?: return null
        val literal = ABSOLUTE_DATE.find(line)?.value ?: return null
        if (!TIME_SUFFIX.matches(line.substringAfter(literal))) return null
        val date = printedDay(literal) ?: return null
        return withPrintedTime(text, Date.from(date.atStartOfDay(ZoneId.systemDefault()).toInstant()))
    }

    // Recheck the exact OCR literal without accepting a rolled date or inferring a century.
    private fun printedDay(literal: String): LocalDate? {
        val text = literal.replace(",", "")
        for (format in PRINTED_DAY_FORMATS) {
            try {
                return LocalDate.parse(text, format).takeIf { it.year > 0 }
            } catch (_: DateTimeParseException) {
                // Try the next supported day-first format.
            }
        }
        return null
    }

    private val CLOCK = Regex("""\d+:\d+""")
    private val TIME_SUFFIX = Regex("""(?i)[,\s]+(?:at\s+)?(0?[1-9]|1[0-2]):([0-5]\d)\s*(AM|PM)\s*""")
    internal fun dayBadge(text: String): Int? {
        val header = DAY_BADGE.matchEntire(text.substringBefore('\n').trim()) ?: return null
        if (signals(text).count != 0 || SHORT_DATE.containsMatchIn(text) || OTHER_EXPIRY.containsMatchIn(text) ||
            COMPACT_DURATION.findAll(text).count() != 1) return null
        return header.groupValues[1].toInt()
    }

    internal val DAY_BADGE = Regex("""(?:\d\s+)?([1-9]\d?)d""")
    private val COMPACT_DURATION = Regex("""(?i)\b\d+[dhm]\b""")
    private val OTHER_EXPIRY = Regex("""(?i)\b(?:expires?|expiry|valid|days?|hours?|months?)\b""")

    private fun relative(
        signals: CandidateExpirySignals, captureTimestamp: Date?, timestampSource: String, timestampConfidence: Double
    ): CandidateExpiryResolution {
        val amount = signals.relativeAmount
        if (amount == null || amount <= 0) {
            return CandidateExpiryResolution(
                reviewReason = "RELATIVE_EXPIRY_INVALID",
                signalState = signals.state
            )
        }
        if (captureTimestamp == null || timestampSource !in RELIABLE_TIMESTAMP_SOURCES ||
            timestampConfidence < MIN_RELIABLE_TIMESTAMP_CONFIDENCE
        ) {
            return CandidateExpiryResolution(
                reviewReason = "RELATIVE_EXPIRY_TIMESTAMP_WEAK",
                signalState = signals.state
            )
        }
        val resolved = Calendar.getInstance().apply {
            time = captureTimestamp
            if (signals.state == CandidateExpirySignalState.RELATIVE_HOURS) {
                add(Calendar.HOUR_OF_DAY, amount)
            } else {
                add(Calendar.DAY_OF_YEAR, amount)
            }
        }.time
        return CandidateExpiryResolution(
            date = resolved,
            relative = true,
            signalState = signals.state
        )
    }

    fun signals(cropOcr: String): CandidateExpirySignals {
        val absoluteCount = ABSOLUTE_DATE.findAll(cropOcr).count()
        val relativeDayMatches = RELATIVE_DAYS.findAll(cropOcr).toList()
        val relativeHourMatches = RELATIVE_HOURS.findAll(cropOcr).toList()
        val count = absoluteCount + relativeDayMatches.size + relativeHourMatches.size
        if (count == 0) return CandidateExpirySignals(CandidateExpirySignalState.NONE, 0)
        if (count != 1) {
            return CandidateExpirySignals(CandidateExpirySignalState.CONFLICTING, count)
        }
        return when {
            absoluteCount == 1 -> CandidateExpirySignals(
                CandidateExpirySignalState.ABSOLUTE_DATE,
                count
            )
            relativeHourMatches.size == 1 -> CandidateExpirySignals(
                CandidateExpirySignalState.RELATIVE_HOURS,
                count,
                relativeHourMatches.single().groupValues[1].toIntOrNull()
            )
            else -> CandidateExpirySignals(
                CandidateExpirySignalState.RELATIVE_DAYS,
                count,
                relativeDayMatches.single().groupValues.getOrNull(1)?.toIntOrNull()
            )
        }
    }

    /** Printed expiry evidence can lack enough information to resolve an actual date. */
    fun printedEvidence(cropOcr: String): Set<String> =
        PRINTED_EXPIRY.findAll(cropOcr)
            .map { setOf(it.value.trim(), it.groupValues[1].trim()) }
            .distinct().toList().singleOrNull().orEmpty()

    internal val ABSOLUTE_DATE = Regex(
        """(?i)\b(?:\d{1,2}[-/.]\d{1,2}[-/.]\d{2,4}|\d{1,2}\s+(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*,?\s+\d{2,4})\b"""
    )
    internal val RELATIVE_DAYS = Regex(
        """(?i)\b(?:expires?|valid)\s+(?:in|for)\s+(\d+)\s+days?\b"""
    )
    internal val RELATIVE_HOURS = Regex(
        """(?i)\b(?:expires?|valid)\s+(?:in|for)\s+(\d+)\s+(?:hours?|hrs?)\b"""
    )
    internal val SHORT_DATE = Regex(
        """(?i)\b(?:valid\s+(?:till|until|through)|expires?\s+on|expiry:)\s+(\d{1,2}\s+(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*)\b(?![, ]+\d)"""
    )
    private fun strictDayFormat(pattern: String) = DateTimeFormatterBuilder()
        .parseCaseInsensitive().appendPattern(pattern).toFormatter(Locale.ENGLISH)
        .withResolverStyle(java.time.format.ResolverStyle.STRICT)
    private val SHORT_DATE_FORMAT = strictDayFormat("d MMM uuuu")
    private val PRINTED_DAY_FORMATS = listOf(
        SHORT_DATE_FORMAT, strictDayFormat("d MMMM uuuu"), strictDayFormat("d/M/uuuu"), strictDayFormat("d-M-uuuu")
    )
    private val PRINTED_EXPIRY = Regex(
        """(?i)\b(?:expires?|expiry(?: date)?|valid(?:ity)?)\s*(?:on|till|until|through|in|for|:)\s*(\d{1,2}[-/.]\d{1,2}[-/.]\d{2,4}\b|\d{1,2}\s+(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\b(?:,?\s+\d{2,4}\b)?|\d+\s+(?:days?|hours?|hrs?)\b)"""
    )
    private val RELIABLE_TIMESTAMP_SOURCES = setOf("EXIF_HIGH", "MEDIASTORE_MEDIUM")
    private const val MIN_RELIABLE_TIMESTAMP_CONFIDENCE = 0.7
}
