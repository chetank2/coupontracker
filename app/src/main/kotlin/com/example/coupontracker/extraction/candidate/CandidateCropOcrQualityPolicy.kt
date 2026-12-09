package com.example.coupontracker.extraction.candidate

import android.graphics.Rect
import com.example.coupontracker.ocr.BoundedOcrTextReconstructor
import com.example.coupontracker.ocr.BoxedOcrResult
import com.example.coupontracker.ocr.OcrTextSpan
import com.example.coupontracker.util.RedeemCodeSanitizer

data class CandidateCropOcrSnapshot(
    val text: String,
    val spans: List<OcrTextSpan>,
    val excludedNoise: List<OcrTextSpan>,
    val codeCandidates: Set<String>,
    val codeEvidenceLowConfidence: Boolean,
    val codeEvidenceConfusable: Boolean
)

data class CandidateCropOcrRecoveryDecision(
    val exactCode: String?,
    val codeSupported: Boolean,
    val requiresAlternatePass: Boolean,
    val reviewReason: String?,
    val proposals: List<CandidateFieldProposal>
)

/**
 * Candidate-local OCR quality policy. It never changes an OCR character into
 * another character. An alternate pass can support an exact code only when
 * its caller proves the readings are independent and both return the same
 * sanitized exact value.
 */
object CandidateCropOcrQualityPolicy {
    const val AMBIGUOUS_CODE = "CODE_OCR_AMBIGUOUS_AFTER_ALTERNATE"
    const val CONFLICTING_CODE = "CODE_OCR_CONFLICTING_PASSES"
    const val ALTERNATE_MISSING_CODE = "CODE_OCR_ALTERNATE_MISSING"
    const val NON_INDEPENDENT_CONSENSUS = "CODE_OCR_NON_INDEPENDENT_CONSENSUS"

    /** Join independent word boxes without letting one word replace its row neighbor. */
    fun cropSpans(result: BoxedOcrResult): List<OcrTextSpan> {
        val primary = result.sourceSpans["MLKIT"] ?: return deduplicate(result.spans)
        val secondary = result.sourceSpans["TESSERACT"] ?: return deduplicate(result.spans)
        val merged = deduplicate(primary).toMutableList()
        deduplicate(secondary).forEach { span ->
            if (merged.none { sameOcrCell(it, span) }) merged += span
        }
        return merged
    }

    private fun deduplicate(spans: List<OcrTextSpan>): List<OcrTextSpan> {
        val retained = mutableListOf<OcrTextSpan>()
        spans.forEach { span ->
            val duplicate = retained.indexOfFirst {
                it.text == span.text && sameOcrCell(it, span)
            }
            if (duplicate < 0) {
                retained += span
            } else if (span.confidence > retained[duplicate].confidence) {
                retained[duplicate] = span
            }
        }
        return retained
    }

    private fun sameOcrCell(a: OcrTextSpan, b: OcrTextSpan): Boolean {
        val first = a.boundingBox
        val second = b.boundingBox
        val width = minOf(first.right, second.right) - maxOf(first.left, second.left)
        val height = minOf(first.bottom, second.bottom) - maxOf(first.top, second.top)
        if (width <= 0 || height <= 0) return false
        val minArea = minOf(first.width().toLong() * first.height(), second.width().toLong() * second.height())
        return width.toLong() * height * 2 >= minArea
    }

    fun alternateLooksTruncated(
        primary: CandidateCropOcrSnapshot,
        alternate: CandidateCropOcrSnapshot?
    ): Boolean {
        val full = primary.codeCandidates.singleOrNull() ?: return false
        val prefix = alternate?.codeCandidates?.singleOrNull() ?: return false
        if (full.length <= prefix.length || !full.startsWith(prefix)) return false
        val fullWord = primary.spans.singleOrNull { it.text.trim() == full } ?: return false
        val shortWord = alternate.spans.singleOrNull {
            RedeemCodeSanitizer.sanitizePreserve(it.text.trim()) == prefix
        }
        // A page OCR engine can group the label and token in one span. In that
        // case the prefix only admits a focused read of the primary word box.
        return shortWord == null || (sameOcrCell(fullWord, shortWord) &&
            shortWord.boundingBox.right < fullWord.boundingBox.right)
    }

    fun snapshot(
        spans: List<OcrTextSpan>,
        cropWidth: Int,
        cropHeight: Int
    ): CandidateCropOcrSnapshot {
        val excluded = spans.filter { candidate ->
            isGeometricallyIsolatedBorderNoise(candidate, spans, cropWidth, cropHeight)
        }
        val retained = deduplicate(spans.filterNot(excluded::contains))
        val text = BoundedOcrTextReconstructor.reconstruct(retained)
        val candidates = labeledCodeCandidates(text)
        val codeSpans = retained.filter { span ->
            CODE_LABEL_REGEX.containsMatchIn(span.text) ||
                candidates.any { candidate ->
                    RedeemCodeSanitizer.sanitizePreserve(span.text)
                        ?.contains(candidate, ignoreCase = true) == true
                }
        }
        return CandidateCropOcrSnapshot(
            text = text,
            spans = retained,
            excludedNoise = excluded,
            codeCandidates = candidates,
            codeEvidenceLowConfidence = codeSpans.any { it.confidence < MIN_CODE_CONFIDENCE },
            codeEvidenceConfusable = candidates.any(CONFUSABLE_CODE_REGEX::containsMatchIn)
        )
    }

    fun primary(snapshot: CandidateCropOcrSnapshot): CandidateCropOcrRecoveryDecision {
        val code = snapshot.codeCandidates.singleOrNull()
        val needsAlternate = snapshot.codeCandidates.size > 1 ||
            snapshot.codeEvidenceLowConfidence ||
            snapshot.codeEvidenceConfusable
        return CandidateCropOcrRecoveryDecision(
            exactCode = code,
            codeSupported = code != null && !needsAlternate,
            requiresAlternatePass = needsAlternate,
            reviewReason = if (snapshot.codeCandidates.size > 1) CONFLICTING_CODE else null,
            proposals = code?.let {
                listOf(proposal(it, CandidateFieldProposalSource.OCR_PRIMARY, !needsAlternate))
            }.orEmpty()
        )
    }

    fun reconcile(
        primary: CandidateCropOcrSnapshot,
        alternate: CandidateCropOcrSnapshot?,
        independentEvidence: Boolean = false,
        focusedCode: String? = null
    ): CandidateCropOcrRecoveryDecision {
        val primaryCode = primary.codeCandidates.singleOrNull()
        val pageCodes = alternate?.codeCandidates.orEmpty()
        val focused = focusedCode?.takeIf {
            EXACT_CODE_REGEX.matches(it) && (pageCodes.isEmpty() ||
                (it == primaryCode && alternateLooksTruncated(primary, alternate)))
        }
        val alternateCodes = focused?.let(::setOf) ?: pageCodes
        val alternateCode = alternateCodes.singleOrNull()
        val textAgreed = primaryCode != null && primaryCode == alternateCode &&
            primary.codeCandidates.size == 1 && alternateCodes.size == 1
        val agreed = textAgreed && independentEvidence
        val reason = when {
            alternateCodes.isEmpty() -> ALTERNATE_MISSING_CODE
            primary.codeCandidates.size != 1 || alternateCodes.size != 1 -> CONFLICTING_CODE
            primaryCode != alternateCode -> AMBIGUOUS_CODE
            !independentEvidence -> NON_INDEPENDENT_CONSENSUS
            else -> null
        }
        val primaryProposals = primary.codeCandidates.map {
            proposal(it, CandidateFieldProposalSource.OCR_PRIMARY, false,
                reason ?: "EXACT_VALUE_SUPPORTED_BY_TWO_PASS_CONSENSUS")
        }
        val alternateProposals = (pageCodes + alternateCodes).map {
            proposal(it, CandidateFieldProposalSource.OCR_ALTERNATE, false,
                if (agreed && it != alternateCode) "TRUNCATED_PAGE_READ"
                else reason ?: "EXACT_VALUE_SUPPORTED_BY_TWO_PASS_CONSENSUS")
        }
        return CandidateCropOcrRecoveryDecision(
            exactCode = primaryCode.takeIf { agreed },
            codeSupported = agreed,
            requiresAlternatePass = false,
            reviewReason = reason,
            proposals = primaryProposals + alternateProposals
        )
    }

    private fun proposal(
        value: String,
        source: CandidateFieldProposalSource,
        accepted: Boolean,
        reason: String? = null
    ) = CandidateFieldProposal(
        fieldType = "CODE",
        value = value,
        source = source,
        supported = accepted,
        status = if (accepted) "ACCEPTED" else "REJECTED",
        reason = reason ?: if (accepted) null else AMBIGUOUS_CODE
    )

    private fun labeledCodeCandidates(text: String): Set<String> = CODE_LABEL_REGEX.findAll(text)
        .mapNotNull { RedeemCodeSanitizer.sanitizePreserve(it.groupValues[1]) }
        .filter { code -> code.count(Char::isLetterOrDigit) >= 4 }
        .toSet()

    private fun isGeometricallyIsolatedBorderNoise(
        candidate: OcrTextSpan,
        all: List<OcrTextSpan>,
        cropWidth: Int,
        cropHeight: Int
    ): Boolean {
        if (!ISOLATED_BAR_REGEX.matches(candidate.text.trim())) return false
        val box = candidate.boundingBox
        val nearBorder = box.left <= cropWidth * BORDER_FRACTION ||
            box.right >= cropWidth * (1.0 - BORDER_FRACTION) ||
            box.top <= cropHeight * BORDER_FRACTION ||
            box.bottom >= cropHeight * (1.0 - BORDER_FRACTION)
        val glyphSized = box.width() <= cropWidth * MAX_GLYPH_WIDTH_FRACTION &&
            box.height() <= cropHeight * MAX_GLYPH_HEIGHT_FRACTION
        if (!nearBorder || !glyphSized) return false

        val isolationMargin = maxOf(box.width(), box.height()).coerceAtLeast(1)
        val neighborhood = Rect(
            box.left - isolationMargin,
            box.top - isolationMargin,
            box.right + isolationMargin,
            box.bottom + isolationMargin
        )
        return all.none { other ->
            other !== candidate && Rect.intersects(neighborhood, other.boundingBox)
        }
    }

    private const val MIN_CODE_CONFIDENCE = 0.82f
    private const val BORDER_FRACTION = 0.025
    private const val MAX_GLYPH_WIDTH_FRACTION = 0.03
    private const val MAX_GLYPH_HEIGHT_FRACTION = 0.12
    private val ISOLATED_BAR_REGEX = Regex("[|¦]")
    private val CONFUSABLE_CODE_REGEX = Regex("[I1lO0]")
    private val EXACT_CODE_REGEX = Regex("[A-Za-z0-9][A-Za-z0-9_-]{3,31}")
    private val CODE_LABEL_REGEX = Regex(
        """(?i)\b(?:code|coupon\s+code|promo\s+code)\s*[:#-]?\s*([A-Z0-9][A-Z0-9_-]{2,31})"""
    )
}
