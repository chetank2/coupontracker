package com.example.coupontracker.extraction.candidate

import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatterBuilder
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
        timestampConfidence: Double
    ): CandidateExpiryResolution {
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
            CandidateExpirySignalState.ABSOLUTE_DATE -> return parsedDate?.let {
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
    private val SHORT_DATE_FORMAT = DateTimeFormatterBuilder()
        .parseCaseInsensitive().appendPattern("d MMM uuuu").toFormatter(Locale.ENGLISH)
        .withResolverStyle(java.time.format.ResolverStyle.STRICT)
    private val PRINTED_EXPIRY = Regex(
        """(?i)\b(?:expires?|expiry(?: date)?|valid(?:ity)?)\s*(?:on|till|until|through|in|for|:)\s*(\d{1,2}[-/.]\d{1,2}[-/.]\d{2,4}\b|\d{1,2}\s+(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\b(?:,?\s+\d{2,4}\b)?|\d+\s+(?:days?|hours?|hrs?)\b)"""
    )
    private val RELIABLE_TIMESTAMP_SOURCES = setOf("EXIF_HIGH", "MEDIASTORE_MEDIUM")
    private const val MIN_RELIABLE_TIMESTAMP_CONFIDENCE = 0.7
}
