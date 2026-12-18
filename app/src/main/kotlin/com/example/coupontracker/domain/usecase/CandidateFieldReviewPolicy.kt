package com.example.coupontracker.domain.usecase

import com.example.coupontracker.data.local.CouponCandidateFieldEvidence
import com.example.coupontracker.data.model.Coupon

/** User-facing confidence of one reviewed field, derived on read from persisted crop evidence. */
enum class FieldReviewLabel { STRONG_MATCH, CHECK_THIS, COULDNT_READ }

enum class ReviewField { STORE, OFFER, EXPIRY, CODE }

/** One persisted crop-OCR code reading. [value] is the exact persisted string, never normalized. */
data class CandidateCodeAlternative(
    val value: String,
    val readingSources: Set<String>
)

sealed interface CandidateCodeReviewClass {
    data class Value(val code: String) : CandidateCodeReviewClass
    data class Disputed(val alternatives: List<CandidateCodeAlternative>) : CandidateCodeReviewClass
    data object HiddenNotVisible : CandidateCodeReviewClass
    data object ConfirmedNoCode : CandidateCodeReviewClass
    data object Unreadable : CandidateCodeReviewClass
}

data class CandidateFieldReview(
    val field: ReviewField,
    val label: FieldReviewLabel,
    /** STORE/OFFER/CODE text; EXPIRY epoch-ms string. */
    val prefill: String?,
    /** First typed REJECTED reason for the field; diagnostics only. */
    val reviewReason: String?,
    val suggestion: String? = null
)

data class CandidateReviewFields(
    val store: CandidateFieldReview,
    val offer: CandidateFieldReview,
    val expiry: CandidateFieldReview,
    val code: CandidateFieldReview,
    val codeClass: CandidateCodeReviewClass,
    /** Accepted VLM EXPIRY NOT_VISIBLE. */
    val expiryNotVisible: Boolean
)

/** The single unconflicted ACCEPTED crop-OCR value for [field], or null. */
fun List<CouponCandidateFieldEvidence>.unconflictedOcrValue(field: String): String? {
    if (any {
            it.fieldType == field && it.status == "REJECTED" &&
                it.reason == "CONFLICTING_OCR_PROPOSALS"
        }
    ) return null
    return filter {
        it.fieldType == field && it.source == "OCR" && it.status == "ACCEPTED" &&
            !it.proposedValue.isNullOrBlank()
    }.mapNotNull(CouponCandidateFieldEvidence::proposedValue)
        .distinct()
        .singleOrNull()
}

/** NOT_VISIBLE only from accepted VLM visual state; NO_CODE_NEEDED from VLM or OCR. */
fun List<CouponCandidateFieldEvidence>.acceptedAbsence(
    field: String,
    state: String
): Boolean = any {
    it.fieldType == field && it.absenceState == state && it.status == "ACCEPTED" &&
        (it.source == "VLM_VISUAL_STATE" ||
            field == "CODE" && state == Coupon.CodeState.NO_CODE_NEEDED && it.source == "OCR")
}

/**
 * Pure per-field review projection of one candidate's persisted evidence. It never promotes an
 * OCR reading to ACCEPTED and never reads model text into code alternatives.
 */
object CandidateFieldReviewPolicy {
    private val CODE_READING_STRATEGIES = setOf("OCR_PRIMARY", "OCR_ALTERNATE")
    private val NON_REVIEW_REASONS = setOf("NOT_SUPPORTED_BY_CROP", "BLANK_OR_UNSUPPORTED")

    fun derive(candidateEvidence: List<CouponCandidateFieldEvidence>): CandidateReviewFields {
        val rows = candidateEvidence.filter { it.status == "ACCEPTED" || it.status == "REJECTED" }
        val expiryNotVisible = rows.acceptedAbsence("EXPIRY", Coupon.ExpiryState.NOT_VISIBLE)
        val expiryReview = rows.textField(ReviewField.EXPIRY, "EXPIRY").let { review ->
            if (review.prefill == null && expiryNotVisible) {
                review.copy(label = FieldReviewLabel.STRONG_MATCH)
            } else {
                review
            }
        }
        val raw = rows.singleOrNull {
            it.fieldType == "RAW_CROP_OCR" && it.source == "OCR" && it.status == "ACCEPTED" &&
                it.extractionStrategy == "candidate_crop_deterministic" && !it.proposedValue.isNullOrBlank()
        }?.proposedValue
        val offer = rows.textField(ReviewField.OFFER, "OFFER")
        val store = rows.textField(ReviewField.STORE, "STORE")
        val codeClass = rows.codeClass(raw)
        val codeSuggestion = rows.pointer("CODE").takeIf { codeClass == CandidateCodeReviewClass.Unreadable }
        val codeLabel = when (codeClass) {
            is CandidateCodeReviewClass.Value,
            CandidateCodeReviewClass.ConfirmedNoCode,
            CandidateCodeReviewClass.HiddenNotVisible -> FieldReviewLabel.STRONG_MATCH
            is CandidateCodeReviewClass.Disputed -> FieldReviewLabel.CHECK_THIS
            CandidateCodeReviewClass.Unreadable ->
                if (codeSuggestion != null) FieldReviewLabel.CHECK_THIS else FieldReviewLabel.COULDNT_READ
        }
        return CandidateReviewFields(
            store = rows.checkedMerchant(store, raw, offer.prefill),
            offer = if (raw != null && (rows.currencyConflict(offer.prefill) || rows.changedPrice(offer.prefill))) {
                offer.copy(label = FieldReviewLabel.CHECK_THIS, prefill = null,
                    suggestion = rows.focused("OFFER", "VISUAL_AMOUNT_REREAD").singleOrNull())
            } else offer,
            expiry = expiryReview,
            code = CandidateFieldReview(
                field = ReviewField.CODE,
                label = codeLabel,
                prefill = (codeClass as? CandidateCodeReviewClass.Value)?.code,
                reviewReason = rows.firstRejectedReason("CODE"),
                suggestion = codeSuggestion
            ),
            codeClass = codeClass,
            expiryNotVisible = expiryNotVisible
        )
    }

    private fun List<CouponCandidateFieldEvidence>.textField(
        field: ReviewField,
        fieldType: String
    ): CandidateFieldReview {
        val prefill = unconflictedOcrValue(fieldType)
        val rejected = filter { it.fieldType == fieldType && it.status == "REJECTED" }
        val needsCheck = rejected.any { row ->
            row.source == "OCR" && !row.proposedValue.isNullOrBlank() ||
                row.reason == "CONFLICTING_OCR_PROPOSALS" ||
                row.reason != null && row.reason !in NON_REVIEW_REASONS
        }
        val label = when {
            prefill != null -> FieldReviewLabel.STRONG_MATCH
            needsCheck -> FieldReviewLabel.CHECK_THIS
            else -> FieldReviewLabel.COULDNT_READ
        }
        return CandidateFieldReview(field, label, prefill, firstRejectedReason(fieldType),
            pointer(fieldType).takeIf { label == FieldReviewLabel.CHECK_THIS })
    }

    private fun List<CouponCandidateFieldEvidence>.pointer(field: String): String? {
        val local = focused(field, "CROP_OCR_READING")
        if (field == "OFFER" && local.size == 1) sameSpanReread(field, "VISUAL_AMOUNT_REREAD")?.let { return it }
        val model = singleOrNull {
            it.fieldType == field && it.source == "OCR" && it.status == "REJECTED" &&
                it.extractionStrategy in setOf("GEMMA_OCR_POINTER", "MODEL_OCR_POINTER") &&
                it.reason == "CONFIRM_CROP_READING" &&
                !it.proposedValue.isNullOrBlank()
        }?.proposedValue
        return (local + listOfNotNull(model)).distinct().singleOrNull()
    }

    private fun List<CouponCandidateFieldEvidence>.sameSpanReread(field: String, strategy: String): String? {
        val primary = singleOrNull { it.fieldType == field && it.extractionStrategy == "CROP_OCR_READING" } ?: return null
        val reread = singleOrNull { it.fieldType == field && it.extractionStrategy == strategy } ?: return null
        if (primary.spanIds() != reread.spanIds()) return null
        return focused(field, strategy).singleOrNull()
    }

    private fun List<CouponCandidateFieldEvidence>.firstRejectedReason(fieldType: String): String? =
        firstOrNull { it.fieldType == fieldType && it.status == "REJECTED" && it.reason != null }?.reason

    private fun CandidateFieldReview.checkedCaption(raw: String?, offer: String?): CandidateFieldReview {
        if (raw == null || offer == null || prefill == null) return this
        val caption = raw.lineSequence().map(String::trim).zipWithNext()
            .singleOrNull { (line, next) -> next == offer && line.equals(prefill, ignoreCase = true) }
            ?.first ?: return this
        return if (caption == prefill) this else copy(label = FieldReviewLabel.CHECK_THIS, prefill = caption)
    }

    private val pricedRow = Regex("""(?i)\d[^\n]*\b(?:off|back|cashback)\b""")
    private val minimumRow = Regex("""(?i)^(min(?:imum)?)\s+order\b.*\d""")
    private val about = Regex("""(?:\S{1,2}\s+)?About\s+(\p{Lu}\p{Ll}+(?:\s+\p{Lu}\p{Ll}+){1,3})(?:\s+[v⌄▼])?""")
    private val domain = Regex("""(?:[\p{L}][\p{L}-]*\.)+[\p{L}]{2,}""")
    private val captionWord = Regex("""\p{Lu}\p{Ll}{1,}""")
    private val nonMerchant = Regex(
        """(?i)\b(?:use|redeem|claim|collect|now|today|click|here|buy|scan to|activate|""" +
            """view|tap|apply|get|save|flat|coupon|code|offers?|discount|deals?|terms|details|valid|expiry|order|minimum)\b"""
    )

    /** A header can be a typing hint only. Never reassemble a name across separate rows. */
    private fun List<CouponCandidateFieldEvidence>.checkedMerchant(
        store: CandidateFieldReview, text: String?, offer: String?
    ): CandidateFieldReview {
        val current = store.checkedCaption(text, offer)
        val name = current.prefill ?: return current
        val raw = singleOrNull { it.fieldType == "RAW_CROP_OCR" && it.status == "ACCEPTED" } ?: return current
        val row = singleOrNull { it.fieldType == "STORE" && it.status == "ACCEPTED" } ?: return current
        if (text == null || row.source != "OCR" || row.sessionId != raw.sessionId ||
            row.candidateId != raw.candidateId || row.spanIds().let { it.isEmpty() || !raw.spanIds().containsAll(it) }
        ) return current
        val lines = text.lineSequence().map(String::trim).filter(String::isNotBlank).toList()
        val spending = lines.any { minimumRow.find(it)?.groupValues?.get(1)?.equals(name, true) == true }
        val check = current.copy(label = FieldReviewLabel.CHECK_THIS, prefill = null)
        val covered = raw.spanIds().size.let { count ->
            count == lines.size || count == lines.sumOf { it.split(Regex("""\s+""")).size }
        }
        if (!spending && covered && lines.count { it.contains("About ", ignoreCase = true) } == 1) {
            val caption = about.matchEntire(lines.last())?.groupValues?.get(1)
            if (caption != null && caption.startsWith("$name ", ignoreCase = true) &&
                !nonMerchant.containsMatchIn(caption) && caption.split(' ').all { captionWord.matches(it) }
            ) return check.copy(suggestion = caption)
        }
        val unresolved = if (spending) check else current
        val index = lines.indices.singleOrNull { pricedRow.containsMatchIn(lines[it]) } ?: return unresolved
        // A second header, a separate grid caption or intervening text defeats the join.
        if (index != 1) return unresolved
        val header = lines.first()
        if (lines.drop(index + 1).any { other ->
                val first = other.substringBefore(' ')
                other.contains('|') || other.equals(header, true) ||
                    other.substringAfter(' ', "").substringBefore(' ').equals(first, true)
            }) return unresolved
        if (header.contains('|')) {
            val parts = header.split('|').map(String::trim)
            if (parts.size != 2) return unresolved
            val (site, label) = parts
            val words = label.split(' ')
            if (!spending && words.none { it.equals(name, true) }) return current
            if (!domain.matches(site) || nonMerchant.containsMatchIn(label) ||
                words.size !in 1..3 || words.any { !captionWord.matches(it) && it != "&" } ||
                words.first() == "&" || words.last() == "&"
            ) return check
            return check.copy(suggestion = "$site $label")
        }
        val logo = header.substringBefore(' ')
        val caption = header.substringAfter(' ', "")
        val words = caption.split(' ')
        if (!logo.equals(name, true) || words.size !in 2..5 || words.any { !captionWord.matches(it) }) return unresolved
        if (!logo.equals(words.first(), true)) {
            // A stand-alone stylized logo preceding a title is incomplete. Do not guess its spelling.
            return if (logo.count(Char::isUpperCase) > 1 && logo.all(Char::isLetter)) check else unresolved
        }
        return if (nonMerchant.containsMatchIn(caption)) check else check.copy(suggestion = caption)
    }

    // Compare price slots only within one owned crop. Never edit the accepted OCR evidence.
    private val priceSlot = Regex(
        """(?i)(?<!\S)([\p{Sc}\p{L}\p{P}]?\d{1,6})(?:/-)?\s+(?:off|back|cashback)\b""" +
            """|\b(?:min(?:imum)? order(?: value)?|on orders? (?:above|over)):?\s+([\p{Sc}\p{L}\p{P}]?\d{1,6})(?![\d%,.])"""
    )

    private fun List<CouponCandidateFieldEvidence>.changedPrice(offer: String?): Boolean {
        if (offer == null) return false
        val raw = singleOrNull { it.fieldType == "RAW_CROP_OCR" && it.status == "ACCEPTED" } ?: return false
        val owned = raw.spanIds()
        fun CouponCandidateFieldEvidence.belongs() =
            sessionId == raw.sessionId && candidateId == raw.candidateId && source == "OCR" &&
                spanIds().let { it.isNotEmpty() && owned.containsAll(it) }
        val accepted = singleOrNull {
            it.fieldType == "OFFER" && it.proposedValue == offer && it.status == "ACCEPTED" && it.belongs()
        } ?: return false
        fun prices(text: String) = priceSlot.findAll(text.replace(Regex("""(\p{Sc})[ \t]+(?=\d)"""), "$1")).map {
            it.groupValues[1].ifBlank { it.groupValues[2] }
        }.toList()
        val printed = prices(raw.proposedValue.orEmpty())
        val proposed = prices(offer)
        if (proposed.isEmpty() || proposed.size != printed.size) return false
        if (focused("OFFER", "VISUAL_AMOUNT_REREAD").singleOrNull()?.let { it != offer } == true) return true
        if (proposed != printed || proposed.any {
                !it.first().isDigit() && it.first().category != CharCategory.CURRENCY_SYMBOL
            }) return true
        // A longer parser reading may have swallowed the immediately preceding store row.
        if (accepted.extractionStrategy != "PARSER") return false
        val shorter = singleOrNull {
            it.fieldType == "OFFER" && it.extractionStrategy == "ROLE_RESOLVER" && it.belongs() &&
                it.reason == "SUPERSEDED_BY_AGREEMENT"
        }?.proposedValue ?: return false
        val store = unconflictedOcrValue("STORE") ?: return false
        return offer == "$store $shorter" && raw.proposedValue.orEmpty().lineSequence()
            .zipWithNext().count { (a, b) -> a == store && b == shorter } == 1
    }

    private fun List<CouponCandidateFieldEvidence>.currencyConflict(offer: String?): Boolean {
        if (offer == null || offer.any { it.category == CharCategory.CURRENCY_SYMBOL } ||
            !offer.split(' ').any { token -> token.isNotEmpty() && token.all(Char::isDigit) }
        ) return false
        return any { row ->
            row.fieldType == "OFFER" && row.source == "OCR" && row.status == "REJECTED" &&
                row.extractionStrategy == "PARSER" &&
                row.proposedValue?.any { it.category == CharCategory.CURRENCY_SYMBOL } == true
        }
    }

    internal fun hasLookalikes(value: String) =
        value.any(Char::isLetter) && (value.any(Char::isDigit) || '-' in value) && value.any { it in "O0I17Z" }

    internal fun lookalikeAlternative(original: String, reading: String) =
        original != reading && original.length == reading.length && original.indices.all { i ->
            val a = original[i]
            val b = reading[i]
            a == b || (a in "O0" && b in "O0") || (a in "I1" && b in "I1") || (a in "7Z" && b in "7Z")
        }

    private fun List<CouponCandidateFieldEvidence>.focused(field: String, strategy: String): List<String> {
        val raw = singleOrNull { it.fieldType == "RAW_CROP_OCR" && it.status == "ACCEPTED" } ?: return emptyList()
        if (raw.source != "OCR" || raw.proposedValue.isNullOrBlank()) return emptyList()
        val owned = raw.spanIds()
        return filter {
            it.sessionId == raw.sessionId && it.candidateId == raw.candidateId && it.source == "OCR" &&
                it.fieldType == field && it.status == "REJECTED" && it.extractionStrategy == strategy &&
                it.reason == "CONFIRM_CROP_READING" && it.spanIds().let { ids -> ids.isNotEmpty() && owned.containsAll(ids) }
        }.mapNotNull { it.proposedValue?.takeIf(String::isNotBlank) }.distinct()
    }

    private fun CouponCandidateFieldEvidence.spanIds(): Set<String> = try {
        val input = org.json.JSONTokener(ocrSpanIdsJson)
        val ids = input.nextValue() as? org.json.JSONArray
        if (ids == null || input.nextClean() != 0.toChar()) emptySet() else
            (0 until ids.length()).mapNotNull { ids.get(it) as? String }
                .toSet().takeIf { it.size == ids.length() && it.none(String::isBlank) }.orEmpty()
    } catch (_: org.json.JSONException) {
        emptySet()
    }

    private val CODE_LABEL = Regex("""(?i)\bcode\s*:""")
    private val CODE_LINE = Regex("""(?i)code\s*:\s*([a-z0-9]+(?:-[a-z0-9]+)*)(?:\s+copy)?""")

    internal fun labelledCode(lines: List<String>): Pair<Int, String>? {
        val index = lines.indices.singleOrNull { CODE_LABEL.containsMatchIn(lines[it]) } ?: return null
        val value = CODE_LINE.matchEntire(lines[index].trim())?.groupValues?.get(1) ?: return null
        if (value.length !in 6..48 || value.none(Char::isLetter) || value.none(Char::isDigit) && '-' !in value) return null
        return index to value
    }

    private fun List<CouponCandidateFieldEvidence>.boxedCode(): CandidateCodeReviewClass.Disputed? {
        val raw = singleOrNull { it.fieldType == "RAW_CROP_OCR" && it.status == "ACCEPTED" } ?: return null
        val ids = raw.spanIds()
        val lines = raw.proposedValue?.lines() ?: return null
        if (raw.source != "OCR" || raw.extractionStrategy != "candidate_crop_deterministic" ||
            ids.size != lines.size || any { it.fieldType == "CODE" && it.status == "ACCEPTED" }
        ) return null
        if (lines.any { CODE_LABEL.containsMatchIn(it) }) {
            val (index, value) = labelledCode(lines) ?: return null
            val alternatives = filter {
                it.fieldType == "CODE" && it.extractionStrategy == "FOCUSED_CODE_OCR" && it.status == "REJECTED" &&
                    it.source == "OCR" && it.reason == "CONFIRM_CROP_READING" && it.sessionId == raw.sessionId &&
                    it.candidateId == raw.candidateId && it.spanIds().singleOrNull() == ids.elementAt(index) &&
                    lookalikeAlternative(value, it.proposedValue.orEmpty())
            }.map { CandidateCodeAlternative(requireNotNull(it.proposedValue), setOf(it.extractionStrategy)) }.distinct()
            return CandidateCodeReviewClass.Disputed(
                listOf(CandidateCodeAlternative(value, setOf(raw.extractionStrategy))) + alternatives
            )
        }
        val primary = singleOrNull { it.fieldType == "CODE" && it.extractionStrategy == "HYBRID_CODE_TOKEN" }
            ?: return null
        val id = primary.spanIds().singleOrNull() ?: return null
        val value = primary.proposedValue ?: return null
        val words = lines.getOrNull(ids.indexOf(id))?.trim()?.split(Regex("""\s+""")) ?: return null
        if (words.first() != value || words.size > 2 || words.size == 2 && words.last().length != 1 ||
            !value.matches(Regex("[A-Z0-9]{6,32}")) || value.none(Char::isLetter) || value.none(Char::isDigit)
        ) return null
        fun owned(row: CouponCandidateFieldEvidence) = row.fieldType == "CODE" && row.status == "REJECTED" &&
            row.source == "OCR" && row.reason == "CONFIRM_CROP_READING" && row.sessionId == raw.sessionId &&
            row.candidateId == raw.candidateId && row.spanIds().singleOrNull() == id
        if (!owned(primary)) return null
        val others = filter {
            it.extractionStrategy in setOf("HYBRID_CODE_MLKIT", "HYBRID_CODE_TESSERACT") &&
                owned(it) && lookalikeAlternative(value, it.proposedValue.orEmpty())
        }.groupBy { requireNotNull(it.proposedValue) }.map { (reading, rows) ->
            CandidateCodeAlternative(reading, rows.map { it.extractionStrategy }.toSet())
        }
        return CandidateCodeReviewClass.Disputed(listOf(CandidateCodeAlternative(value, setOf(primary.extractionStrategy))) + others)
    }

    private fun List<CouponCandidateFieldEvidence>.codeClass(raw: String?): CandidateCodeReviewClass {
        unconflictedOcrValue("CODE")?.let { value ->
            val sources = filter {
                it.fieldType == "CODE" && it.source == "OCR" && it.status == "ACCEPTED" && it.proposedValue == value
            }.map { it.extractionStrategy }.toSet()
            if (raw != null && sources.singleOrNull() == "candidate_crop_deterministic" &&
                hasLookalikes(value)
            ) {
                val alternatives = focused("CODE", "FOCUSED_CODE_OCR").filter {
                    lookalikeAlternative(value, it)
                }.map { CandidateCodeAlternative(it, setOf("FOCUSED_CODE_OCR")) }
                return CandidateCodeReviewClass.Disputed(listOf(CandidateCodeAlternative(value, sources)) + alternatives)
            }
            return CandidateCodeReviewClass.Value(value)
        }
        val local = focused("CODE", "CROP_OCR_READING").singleOrNull()
        val extra = sameSpanReread("CODE", "FOCUSED_CODE_OCR")
        if (local != null && extra != null && lookalikeAlternative(local, extra)) {
            return CandidateCodeReviewClass.Disputed(listOf(
                CandidateCodeAlternative(local, setOf("CROP_OCR_READING")),
                CandidateCodeAlternative(extra, setOf("FOCUSED_CODE_OCR"))
            ))
        }
        val readings = filter {
            it.fieldType == "CODE" && it.source == "OCR" && it.status == "REJECTED" &&
                it.extractionStrategy in CODE_READING_STRATEGIES &&
                !it.proposedValue.isNullOrBlank() && it.reason != "TRUNCATED_PAGE_READ"
        }
        if (readings.isNotEmpty()) {
            val alternatives = readings
                .groupBy { requireNotNull(it.proposedValue) }
                .map { (value, rows) ->
                    CandidateCodeAlternative(
                        value = value,
                        readingSources = rows.mapTo(linkedSetOf()) { it.extractionStrategy }
                    )
                }
                .sortedBy(CandidateCodeAlternative::value)
            return CandidateCodeReviewClass.Disputed(alternatives)
        }
        return when {
            acceptedAbsence("CODE", Coupon.CodeState.NO_CODE_NEEDED) ->
                CandidateCodeReviewClass.ConfirmedNoCode
            acceptedAbsence("CODE", Coupon.CodeState.NOT_VISIBLE) ->
                CandidateCodeReviewClass.HiddenNotVisible
            else -> boxedCode() ?: CandidateCodeReviewClass.Unreadable
        }
    }
}
