package com.example.coupontracker.extraction.candidate

import android.graphics.Rect
import com.example.couponprototype.AdmissionBasis
import com.example.couponprototype.CouponRegionDetector
import com.example.couponprototype.FieldAdmission
import com.example.couponprototype.SURFACE_COLOR_TOLERANCE
import com.example.couponprototype.SurfaceClosureVerifier
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.ocr.BoundedOcrLine
import kotlin.math.abs

/** Initial gallery review only. A date locates a strip, never a code, absence or field value. */
internal object ReviewCouponSurfaceProposer {
    // Match the whole row. More instructions after a date are not an isolated band.
    private val expiry = Regex(
        """(?i)^(?:valid\s+(?:till|until|through)|expires?(?:\s+on)?)\s+(?:0?[1-9]|[12]\d|3[01])""" +
            """(?:\s+(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|""" +
            """aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)(?:\s+\d{4})?""" +
            """|[./-](?:0?[1-9]|1[0-2])[./-](?:\d{2}|\d{4}))$"""
    )
    private val excludes = Regex("""(?i)\b(?:terms|conditions|offer details|enter|input|paste|type|share|view all)\b""")
    private val code = Regex("""(?i)\bcode\b""")
    private val navigation = Regex("""(?i)\b(?:menu|view)\b""")
    private val winner = Regex("""(?i)^you(?:['’]ve| have)? won\s+(?:(?:an?|the)\s+)?([a-z]+)!$""")
    private val action = Regex("""(?i)^[a-z]+\s+now$""")
    private val standalone = Regex("""(?i)^(?:redeem|claim|collect|activate|avail)$""")

    private fun BoundedOcrLine.isCelebration(): Boolean {
        val noun = winner.matchEntire(text)?.groupValues?.get(1) ?: return false
        return !CouponOcrRoleClassifier.hasCandidateOffer(noun)
    }

    private fun BoundedOcrLine.isOffer() = CouponOcrRoleClassifier.hasCandidateOffer(text)
    private fun BoundedOcrLine.isAction() = standalone.matches(text) ||
        (action.matches(text) && CouponOcrRoleClassifier.redemptionAction(text) != null)
    private fun PixelBounds.rect() = Rect(left, top, right, bottom)
    private fun PixelBounds.owns(row: BoundedOcrLine) = rect().contains(row.bounds)
    private fun PixelBounds.rows(lines: List<BoundedOcrLine>) =
        lines.filter { rect().contains(it.bounds.centerX(), it.bounds.centerY()) }

    /** Two aligned interior controls locate a search. Re-measure the enclosing flat
     * surface and require a separately closed, immediately adjacent date panel. */
    internal fun redemptionPanel(
        context: ProposalContext, cells: List<PixelBounds>, pixels: IntArray, step: Int
    ): PixelBounds? {
        val rows = ClosedCouponContourProposer.anchorRows(context.globalOcrSpans)
        val width = context.bitmap.width
        val viewport = context.contentViewport
        fun close(a: Int, b: Int) = abs(a - b) <= 2 * step
        val controls = cells.mapNotNull { first ->
            val row = first.rows(rows).singleOrNull() ?: return@mapNotNull null
            if (!first.owns(row) || row.text.trim().equals("copy", true) || !Regex("""(?i)\bcopy\b""").containsMatchIn(row.text)) return@mapNotNull null
            val actionBox = cells.singleOrNull {
                it.top > first.bottom && it.top - first.bottom <= first.height &&
                    close(it.left, first.left) && close(it.right, first.right) &&
                    it.rows(rows).singleOrNull()?.let { line ->
                        it.owns(line) && (line.isAction() || action.matches(line.text))
                    } == true
            } ?: return@mapNotNull null
            first to actionBox
        }
        val (token, button) = controls.singleOrNull() ?: return null
        val footer = cells.singleOrNull {
            it.top > button.bottom && it.top - button.bottom <= button.height &&
                it.left < button.left && it.right > button.right
        } ?: return null
        val footerRows = footer.rows(rows)
        val date = footerRows.firstOrNull() ?: return null
        if (!footer.owns(date) || !Regex("""(?i)\b\d{1,2}\s+\p{L}+\s*[,]?\s+\d{4}\b""").containsMatchIn(date.text) ||
            footerRows.any { it.isAction() || code.containsMatchIn(it.text) || it.isOffer() }) return null

        // Measure both outer rails from a blank line immediately between controls.
        val gap = (token.bottom + button.top) / 2
        val fill = pixels[gap * width + button.left]
        var left = button.left
        var right = button.right
        while (left > viewport.left && pixels[gap * width + left - 1] == fill) left--
        while (right < viewport.right && pixels[gap * width + right] == fill) right++
        if (!close(left, footer.left) || !close(right, footer.right) ||
            left <= viewport.left || right >= viewport.right) return null
        fun rail(y: Int) = pixels[y * width + left] == fill && pixels[y * width + right - 1] == fill &&
            pixels[y * width + left - 1] != fill && pixels[y * width + right] != fill
        fun flat(y: Int) = (left until right).count { pixels[y * width + it] == fill } > (right - left) / 2
        var top = gap
        var bottom = gap
        while (top > viewport.top && rail(top - 1)) top--
        while (bottom < footer.top && rail(bottom)) bottom++
        if (top >= token.top || bottom <= button.bottom) return null
        while (top > viewport.top && flat(top - 1)) top--
        while (bottom < footer.top && flat(bottom)) bottom++
        if (top <= viewport.top || bottom >= footer.top || footer.top - bottom > token.height) return null
        // Weak shadows can disappear after resampling. Require an exact rail run and both
        // horizontal transitions on the original pixels, with a clean gap between panels.
        var start = date.bounds.centerY()
        var end = start
        fun outer(y: Int) = pixels[y * width + left] != pixels[y * width + left - 1] &&
            pixels[y * width + right - 1] != pixels[y * width + right]
        while (start > bottom && outer(start - 1)) start--
        while (end < viewport.bottom && outer(end)) end++
        while (start > bottom && flat(start - 1)) start--
        while (end < viewport.bottom && flat(end)) end++
        if (start <= bottom || end >= viewport.bottom || start >= end ||
            start > date.bounds.top || end < footerRows.last().bounds.bottom) return null
        val box = PixelBounds(left, top, right, end)
        val inside = box.rows(rows)
        if (inside.any { !box.owns(it) || it.bounds.top >= button.bottom && it.bounds.top < footer.top }) return null
        val title = inside.filter { it.bounds.bottom < token.top }
        if (title.isEmpty() || title.any { it.isAction() || excludes.containsMatchIn(it.text) ||
                code.containsMatchIn(it.text) } || title.none { it.isOffer() || it.text.any(Char::isDigit) }) return null
        if (title.zipWithNext().any { (a, b) -> b.bounds.top - a.bounds.bottom > a.bounds.height() + b.bounds.height() })
            return null
        if (rows.any { it !in inside && (it.isAction() || code.containsMatchIn(it.text)) }) return null
        return box.takeUnless { it.isNearFullImage(width, context.bitmap.height) }
    }

    fun propose(context: ProposalContext, previous: FusedCandidateRegion?): FusedCandidateRegion? {
        val bitmap = context.bitmap
        val w = bitmap.width
        val h = bitmap.height
        val viewport = context.contentViewport
        if (minOf(w, h) < 8 || viewport.right > w || viewport.bottom > h ||
            w.toLong() * h > ClosedCouponContourProposer.MAX_PIXELS) return null
        val lines = ClosedCouponContourProposer.anchorRows(context.globalOcrSpans)
        val dates = lines.filter { expiry.matches(it.text) }
        if (dates.isEmpty() || lines.none { it.isOffer() }) return null
        if (previous == null && lines.none { it.isAction() }) return null
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val components = ClosedCouponContourProposer.sourceComponents(pixels, w, h) ?: return null
        val probe = SurfaceClosureVerifier(w, h, CouponRegionDetector.sourceStride(w)) { x, y -> pixels[y * w + x] }
        val radius = probe.radius
        // Verify the internal join too. The outer verifier only checks a majority of each full side.
        fun coverage(edge: Int, start: Int, end: Int, vertical: Boolean): Double {
            if (end <= start || edge <= radius || edge + radius >= (if (vertical) w else h)) return 0.0
            val count = (start until end).count { along ->
                (edge - radius..edge + radius).any { across ->
                    val i = if (vertical) along * w + across else across * w + along
                    SurfaceClosureVerifier.colorDistance(pixels[i], pixels[i - if (vertical) 1 else w]) >
                        SURFACE_COLOR_TOLERANCE
                }
            }
            return count.toDouble() / (end - start)
        }

        fun proof(box: PixelBounds, peers: List<PixelBounds>): Double? {
            if (box.left - radius <= viewport.left || box.top - radius <= viewport.top ||
                box.right + radius >= viewport.right || box.bottom + radius >= viewport.bottom ||
                box.isNearFullImage(w, h)) return null
            val verdict = probe.verify(box.rect(), peers.map { it.rect() })
            if (verdict.closure == null) return null
            if (verdict.admission != FieldAdmission.TRUSTED ||
                verdict.basis != AdmissionBasis.SURFACE_CLOSURE_VERIFIED) return null
            // The independent verifier checks each side. Report mean contact along the four edges.
            return (coverage(box.left, box.top, box.bottom, true) +
                coverage(box.right, box.top, box.bottom, true) +
                coverage(box.top, box.left, box.right, false) +
                coverage(box.bottom, box.left, box.right, false)) / 4
        }

        val candidates = mutableListOf<RegionProposal>()
        for (panel in components) {
            val peers = if (previous == null) components else components.filterNot {
                isNavigationBackdrop(it, panel, viewport, lines)
            }
            val panelSupport = proof(panel, peers) ?: continue
            val rows = panel.rows(lines)
            val offer = rows.singleOrNull { it.isOffer() } ?: continue
            if (!panel.owns(offer) || rows.any { excludes.containsMatchIn(it.text) || it.isAction() || code.containsMatchIn(it.text) ||
                    CouponOcrRoleClassifier.redemptionAction(it.text) != null }) continue
            val bounds: PixelBounds
            val method: String
            val support: Double
            if (previous != null) {
                val prior = previous.bounds
                if (!prior.owns(offer) || abs(prior.left - panel.left) > radius ||
                    abs(prior.right - panel.right) > radius || abs(prior.top - panel.top) > radius ||
                    panel.bottom - prior.bottom <= 2 * radius) continue
                val strip = panel.copy(top = prior.bottom)
                val date = strip.rows(lines).singleOrNull() ?: continue
                if (date !in dates || !strip.owns(date) || rows.count { it in dates } != 1 ||
                    coverage(prior.bottom, panel.left, panel.right, false) <= 0.5 ||
                    coverage(panel.left, strip.top, strip.bottom, true) <= 0.5 ||
                    coverage(panel.right, strip.top, strip.bottom, true) <= 0.5) continue
                bounds = panel
                support = panelSupport
                method = "ATTACHED_EXPIRY_BAND"
            } else {
                if (rows.any { it in dates }) continue
                val actions = components.filter { button ->
                    val gap = button.top - panel.bottom
                    gap > 0 && gap <= minOf(panel.height, 2 * button.height) &&
                        abs(button.left - panel.left) <= 2 * radius && abs(button.right - panel.right) <= 2 * radius &&
                        button.rows(lines).singleOrNull()?.let { it.isAction() && button.owns(it) } == true
                }
                val button = actions.singleOrNull() ?: continue
                bounds = PixelBounds(minOf(panel.left, button.left), panel.top, maxOf(panel.right, button.right), button.bottom)
                val gap = bounds.copy(top = panel.bottom, bottom = button.top)
                val date = gap.rows(lines).singleOrNull() ?: continue
                support = minOf(panelSupport, proof(bounds, peers) ?: continue)
                if (date !in dates || !gap.owns(date) ||
                    coverage(button.top, button.left, button.right, false) <= 0.5 ||
                    coverage(button.bottom, button.left, button.right, false) <= 0.5) continue
                method = "OFFER_AND_ACTION"
            }
            val local = bounds.rows(lines)
            val padded = CropPaddingPolicy.paddedOrNull(bounds, w, h, emptyList(), 8) ?: continue
            if ((lines - local.toSet()).any { Rect.intersects(it.bounds, padded.rect()) }) continue
            if (local.any { it.bounds.left < bounds.left - radius ||
                    it.bounds.right > bounds.right + radius || it.bounds.top < bounds.top || it.bounds.bottom > bounds.bottom
                }) continue
            if (peers.any { it.intersection(bounds) != null && !bounds.contains(it) }) continue
            if (peers.any { it.intersection(bounds) == null && it.rows(lines).any { row ->
                    row.isOffer() || row.isAction() || code.containsMatchIn(row.text)
                } }) continue
            val source = RegionProposalSource.VISUAL_SURFACE
            candidates += RegionProposal(
                method, source, bounds, CandidateRegionType.CARD, CandidateCompleteness.COMPLETE,
                confidence = support,
                ocrSpanIds = local.flatMap { it.spanIndexes }.mapTo(linkedSetOf(), context::ocrEvidenceId),
                boundarySupported = true, surfaceComposition = CouponSurfaceComposition.OUTER_SURFACE,
                directMeasurement = DirectGeometryMeasurement(source, bounds, method, FullSurfaceClosure.FULL_SURFACE)
            )
        }
        val candidate = candidates.singleOrNull() ?: return null
        return CandidateSceneGraphFuser().fuse(listOf(candidate)).singleOrNull()
    }

    // The app behind a pop-up may itself draw a full-height frame. Only disregard
    // it with explicit navigation and sharing controls and no second coupon cues.
    private fun isNavigationBackdrop(
        box: PixelBounds, card: PixelBounds, viewport: PixelBounds, lines: List<BoundedOcrLine>
    ): Boolean {
        if (box.top != viewport.top || box.bottom != viewport.bottom || box == card || !box.contains(card)) return false
        val outside = box.rows(lines) - card.rows(lines).toSet()
        val below = outside.filter { it.bounds.top > card.bottom }
        return below.any { it.text.equals("share", true) } &&
            below.any { navigation.containsMatchIn(it.text) } &&
            outside.none {
                (it.isOffer() && !it.isCelebration()) || it.isAction() || code.containsMatchIn(it.text) ||
                    expiry.matches(it.text) || CouponOcrRoleClassifier.redemptionAction(it.text) != null
            }
    }
}
