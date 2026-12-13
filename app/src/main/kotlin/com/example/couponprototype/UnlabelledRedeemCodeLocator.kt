package com.example.couponprototype

import android.graphics.Rect

internal enum class UnlabelledRedeemLocatorStatus {
    UNLABELLED_TOKEN_LOCATED,
    UNLABELLED_TOKEN_AMBIGUOUS,
    UNLABELLED_TOKEN_NOT_OBSERVED
}

/**
 * Pure locator for a redeem token that has no "Code:" label.
 *
 * It uses relative OCR geometry only: the bottom-most line is treated as the action row
 * (no CTA vocabulary), and the single line directly above it must hold one uppercase
 * alphanumeric token, optionally followed by one small trailing glyph (a copy icon).
 * It never emits a value; the caller bands the returned cell and reuses the labelled-path
 * agreement in [RedeemCodeOcrProbe.decide]. No brand, text-literal or fixed-coordinate rule.
 */
internal object UnlabelledRedeemCodeLocator {
    const val MIN_TOKEN_LENGTH = 6
    const val MAX_TOKEN_LENGTH = 32
    const val MAX_ACTION_ROW_ELEMENTS = 3
    const val MAX_CANDIDATE_ELEMENTS = 2
    const val ICON_MAX_WIDTH_TO_LINE_HEIGHT = 1.5

    internal data class Location(
        val status: UnlabelledRedeemLocatorStatus,
        val reason: String,
        val actionRow: Rect? = null,
        val line: Rect? = null,
        val token: Rect? = null,
        val icon: Rect? = null,
        val finalCell: Rect? = null
    )

    fun constants(): Map<String, Any> = linkedMapOf(
        "min_token_length" to MIN_TOKEN_LENGTH,
        "max_token_length" to MAX_TOKEN_LENGTH,
        "max_action_row_elements" to MAX_ACTION_ROW_ELEMENTS,
        "max_candidate_elements" to MAX_CANDIDATE_ELEMENTS,
        "icon_max_width_to_line_height" to ICON_MAX_WIDTH_TO_LINE_HEIGHT,
        "token_whitelist" to "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789",
        "requires_digit" to true,
        "requires_ascii_letter" to true,
        "forbids_lowercase" to true,
        "padding" to "max(1,h/2) clamped to neighbour gap/2 (tokenRegion semantics)"
    )

    /** One whitespace-free uppercase ASCII alphanumeric run. */
    fun isTokenShape(text: String): Boolean =
        text.length in MIN_TOKEN_LENGTH..MAX_TOKEN_LENGTH &&
            text.all { it in 'A'..'Z' || it in '0'..'9' } &&
            text.any { it in '0'..'9' } &&
            text.any { it in 'A'..'Z' } &&
            RedeemCodeOcrProbe.parseToken(text) == text

    fun decide(observations: List<RedeemCodeProbeObservation>): RedeemCodeOcrProbe.Decision =
        RedeemCodeOcrProbe.decide(observations)

    fun locate(lines: List<OcrLine>, width: Int, height: Int): Location {
        if (lines.isEmpty() || width <= 0 || height <= 0) return notObserved("NO_LINES")
        if (RedeemCodeOcrProbe.codeLabelStatus(lines) !=
            RedeemCodeProbeStatus.CODE_LABEL_NOT_OBSERVED
        ) return notObserved("CODE_LABEL_PRESENT")
        if (lines.any { RedeemCodeOcrProbe.EXPLICIT_NO_CODE.matches(it.text) }) {
            return notObserved("EXPLICIT_NO_CODE")
        }

        // S1: action row = bottom-most line; must be unique and token-free.
        val maxBottom = lines.maxOf { it.bounds.bottom }
        val bottomLines = lines.filter { it.bounds.bottom == maxBottom }
        if (bottomLines.size != 1) return ambiguous("ACTION_ROW_NOT_UNIQUE")
        val action = bottomLines.single()
        if (action.tokens.isEmpty() || action.tokens.size > MAX_ACTION_ROW_ELEMENTS) {
            return notObserved("ACTION_ROW_SHAPE")
        }
        if (action.tokens.any { isTokenShape(it.text) }) {
            return ambiguous("ACTION_ROW_HAS_TOKEN", action = action.bounds)
        }

        val above = lines.filter { it !== action && it.bounds.bottom <= action.bounds.top }
        if (above.isEmpty()) return notObserved("NO_LINE_ABOVE_ACTION_ROW", action.bounds)
        val candidate = above.maxWith(compareBy { it.bounds.bottom })
        val others = lines.filter { it !== action && it !== candidate }
        // A line reaching into the gap between candidate and action row breaks adjacency.
        if (others.any { it.bounds.bottom > candidate.bounds.bottom &&
                it.bounds.top < action.bounds.top }
        ) return ambiguous("LINE_BETWEEN_CANDIDATE_AND_ACTION_ROW", action.bounds)
        // S4: any other line sharing the candidate's row makes the row ambiguous.
        if (others.any { it.bounds.top < candidate.bounds.bottom &&
                it.bounds.bottom > candidate.bounds.top }
        ) return ambiguous("CANDIDATE_ROW_NOT_UNIQUE", action.bounds, candidate.bounds)

        // S2: first element is the token.
        val elements = candidate.tokens
        if (elements.isEmpty()) return notObserved("CANDIDATE_HAS_NO_ELEMENTS", action.bounds)
        val first = elements.first()
        if (!isTokenShape(first.text)) {
            return notObserved("CANDIDATE_NOT_TOKEN_SHAPE", action.bounds, candidate.bounds)
        }
        if (elements.size > MAX_CANDIDATE_ELEMENTS) {
            return ambiguous("CANDIDATE_EXTRA_ELEMENTS", action.bounds, candidate.bounds)
        }
        val tokenBounds = Rect(first.bounds)
        if (tokenBounds.width() <= 0 || tokenBounds.height() <= 0) {
            return notObserved("TOKEN_BOUNDS_EMPTY", action.bounds, candidate.bounds)
        }

        // S3: optional single trailing glyph, excluded from the band.
        val icon = elements.getOrNull(1)?.let { second ->
            val glyphCount = second.text.codePointCount(0, second.text.length)
            val maxWidth = ICON_MAX_WIDTH_TO_LINE_HEIGHT * candidate.bounds.height()
            val gap = second.bounds.left - tokenBounds.right
            if (glyphCount != 1 || second.bounds.width() > maxWidth || gap <= 0) {
                return ambiguous("CANDIDATE_SECOND_ELEMENT_NOT_ICON", action.bounds, candidate.bounds)
            }
            Rect(second.bounds)
        }
        val cell = paddedCell(tokenBounds, null, icon, width, height)
            ?: return notObserved("CELL_EMPTY", action.bounds, candidate.bounds)
        return Location(
            UnlabelledRedeemLocatorStatus.UNLABELLED_TOKEN_LOCATED,
            "LOCATED",
            Rect(action.bounds),
            Rect(candidate.bounds),
            tokenBounds,
            icon,
            cell
        )
    }

    /** Same padding and clamping semantics as [RedeemCodeOcrProbe.tokenRegion]'s final cell. */
    fun paddedCell(
        token: Rect,
        leftNeighbor: Rect?,
        rightNeighbor: Rect?,
        width: Int,
        height: Int
    ): Rect? {
        val desiredPadding = maxOf(1, token.height() / 2)
        val leftGap = leftNeighbor?.let { token.left - it.right }
        val rightGap = rightNeighbor?.let { it.left - token.right }
        val leftPadding = when {
            leftGap == null -> desiredPadding
            leftGap <= 0 -> 0
            else -> minOf(desiredPadding, leftGap / 2)
        }
        val rightPadding = when {
            rightGap == null -> desiredPadding
            rightGap <= 0 -> 0
            else -> minOf(desiredPadding, rightGap / 2)
        }
        val cell = Rect(
            (token.left - leftPadding).coerceAtLeast(0),
            (token.top - desiredPadding).coerceAtLeast(0),
            (token.right + rightPadding).coerceAtMost(width),
            (token.bottom + desiredPadding).coerceAtMost(height)
        )
        return cell.takeIf { it.width() > 0 && it.height() > 0 }
    }

    private fun notObserved(reason: String, action: Rect? = null, line: Rect? = null) =
        Location(
            UnlabelledRedeemLocatorStatus.UNLABELLED_TOKEN_NOT_OBSERVED, reason,
            action?.let(::Rect), line?.let(::Rect)
        )

    private fun ambiguous(reason: String, action: Rect? = null, line: Rect? = null) =
        Location(
            UnlabelledRedeemLocatorStatus.UNLABELLED_TOKEN_AMBIGUOUS, reason,
            action?.let(::Rect), line?.let(::Rect)
        )
}
