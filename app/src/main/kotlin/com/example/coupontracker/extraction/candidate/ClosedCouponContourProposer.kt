package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.extraction.candidate.ClosedSurfaceComponentProposer.ANALYSIS_EDGE
import com.example.coupontracker.extraction.candidate.ClosedSurfaceComponentProposer.MAX_COMPONENTS
import com.example.coupontracker.extraction.candidate.ClosedSurfaceComponentProposer.MIN_HEIGHT
import com.example.coupontracker.extraction.candidate.ClosedSurfaceComponentProposer.MIN_WIDTH
import com.example.coupontracker.ocr.BoundedOcrLine
import com.example.coupontracker.ocr.BoundedOcrTextReconstructor
import com.example.coupontracker.ocr.OcrTextSpan
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Independent last measurement for a bordered ticket. Never proposes fields or model coordinates. */
internal object ClosedCouponContourProposer {
    // Bound both the original copy and the combined work of validating nested frames.
    internal const val MAX_PIXELS = 8 * 1024 * 1024
    private val codeLabel = Regex("""(?i)\bcode\b""")
    private val labeledCode = Regex("""(?i)^\s*(?:use|redeem)\s+code(?:\s*[:#-]\s*|\s+)[a-z0-9][a-z0-9_-]{2,}\s*$""")
    private val form = Regex("""(?i)\b(?:enter|type|input|paste)\b.*\b(?:code|coupon|voucher)\b""")

    fun propose(context: ProposalContext, previous: FusedCandidateRegion?): FusedCandidateRegion? {
        val spans = context.globalOcrSpans
        val viewport = context.contentViewport
        val prior = previous?.let {
            val ids = anchors(spans, it.bounds, replacing = true) ?: return null
            if (!ids.all { index -> context.ocrEvidenceId(index) in it.ocrSpanIds }) return null
            ids
        }
        if (prior == null) {
            // Preflight only. Outside text cannot define the anchor set for an unknown surface.
            val rows = anchorRows(spans.filter { viewport.containsSpan(it) })
            val cue = rows.filter { labeledCode.matches(it.text) || action(it) }
            if (cue.isEmpty()) return null
            val other = rows - cue.toSet()
            if (!hasOffer(other)) return null
        }
        val bitmap = context.bitmap
        val w = bitmap.width
        val h = bitmap.height
        if (minOf(w, h) < 8 || w.toLong() * h > MAX_PIXELS || viewport.right > w || viewport.bottom > h) return null
        val stride = (maxOf(w, h) + ANALYSIS_EDGE - 1) / ANALYSIS_EDGE
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        var anchorIds: Set<Int>? = null
        val surfaces = mutableListOf<MeasuredSurfaceBoundary>()
        val unproven = mutableListOf<PixelBounds>()
        val conflicting = mutableListOf<PixelBounds>()
        var budget = MAX_PIXELS.toLong()
        val complete = components(pixels, w, h, stride) { edges ->
            if (prior != null && !prior.all { edges.box.containsSpan(spans[it]) }) return@components
            val frame = edges.align(stride)
            if (frame != null) budget -= frame.pixelCount
            if (budget < 0) return null
            val surface = frame?.measure(pixels, w, viewport, stride)
            if (surface == null) {
                unproven += edges.box
                return@components
            }
            val bounds = surface.bounds
            if (bounds.isNearFullImage(w, h)) return@components
            val ids = anchors(spans, bounds, previous != null)
            if (ids == null) {
                conflicting += bounds
                return@components
            }
            if (prior != null && prior != ids || anchorIds != null && anchorIds != ids) return null
            anchorIds = ids
            // AABB corners may include text outside a tilted ticket. Do not give that text to crop OCR.
            for (span in spans) {
                val b = span.boundingBox
                if (span.text.isBlank() || b.isEmpty || b.right <= bounds.left || b.left >= bounds.right ||
                    b.top >= bounds.bottom || b.bottom <= bounds.top) continue
                if (!bounds.containsSpan(span) || !frame.contains(b.centerX(), b.centerY())) return null
            }
            surfaces += surface
        }
        if (!complete) return null
        val ids = anchorIds ?: return null
        val outer = surfaces.maxByOrNull { it.bounds.area } ?: return null
        if (outer.bounds == previous?.bounds || surfaces.any { !outer.bounds.contains(it.bounds) }) return null
        // Every measured enclosure of the chosen ticket must have the same anchors.
        if (conflicting.any { it.contains(outer.bounds) }) return null
        // An incomplete enclosing border cannot be silently replaced with its inner panel.
        if (unproven.any { it.contains(outer.bounds) && anchors(spans, it, previous != null) == ids }) return null
        val source = RegionProposalSource.VISUAL_SURFACE
        val proposal = RegionProposal(
            "closed-contour", source, outer.bounds, CandidateRegionType.CARD, CandidateCompleteness.COMPLETE,
            outer.confidence, ids.mapTo(linkedSetOf(), context::ocrEvidenceId),
            boundarySupported = true, surfaceComposition = CouponSurfaceComposition.OUTER_SURFACE,
            directMeasurement = DirectGeometryMeasurement(source, outer.bounds, "ALIGNED_CONTOUR", outer.closure)
        )
        return CandidateSceneGraphFuser().fuse(listOf(proposal)).singleOrNull()
    }

    // The prior remains an exclusion. Never borrow its offer, redemption or boundary.
    fun proposeBeside(
        context: ProposalContext, prior: FusedCandidateRegion, stage: (String) -> Unit = {}
    ): FusedCandidateRegion? {
        val spans = context.globalOcrSpans
        val rows = anchorRows(spans.filter { context.contentViewport.containsSpan(it) })
        if (rows.none { labeledCode.matches(it.text) }) {
            stage("NO_LABEL")
            return null
        }
        // Run the ordinary independent scan, including its competing-contour veto.
        val ticket = propose(context, null) ?: run {
            stage("NO_UNIQUE_CONTOUR")
            return null
        }
        val bounds = ticket.bounds
        if (anchors(spans, bounds, replacing = true) == null) {
            stage("NO_LOCAL_LABEL")
            return null
        }
        val padded = CropPaddingPolicy.padded(bounds, context.bitmap.width, context.bitmap.height, emptyList(), 8)
        val peer = prior.bounds
        if (ticket.candidateId == prior.candidateId || ticket.ocrSpanIds.any { it in prior.ocrSpanIds } ||
            padded.left <= peer.right && padded.right >= peer.left &&
                padded.top <= peer.bottom && padded.bottom >= peer.top) {
            stage("OVERLAP")
            return null
        }
        val outside = spans.filterNot { bounds.containsSpan(it) }
        if (outside.any {
                val b = it.boundingBox
                !b.isEmpty && b.left < padded.right && b.right > padded.left &&
                    b.top < padded.bottom && b.bottom > padded.top
            }) {
            stage("PADDING_TEXT")
            return null
        }
        // Bare navigation actions can occur above and below the ticket. Look for
        // an independent redemption group, not a page-wide combination of hints.
        val otherRows = anchorRows(outside)
        val peerRows = otherRows.filter { peer.containsRow(it) }
        if (otherRows.any { codeLabel.containsMatchIn(it.text) || form.containsMatchIn(it.text) ||
                CouponOcrRoleClassifier.isStandaloneCodeToken(it.text) } ||
            peerRows.any(::action) && hasOffer(peerRows.filterNot(::action)) ||
            CouponBundleSeedGenerator.redemptionSearchSeeds(context.copy(globalOcrSpans = outside)).any { group ->
                // A search seed locates a group but does not establish a competing coupon.
                CouponOcrRoleClassifier.hasOfferWithRedemptionArea(outside.textInside(group.bounds))
            }
        ) {
            stage("COMPETING_REDEMPTION")
            return null
        }
        stage("ISOLATED")
        return ticket
    }

    private fun PixelBounds.containsRow(row: BoundedOcrLine): Boolean =
        row.bounds.let { it.left >= left && it.top >= top && it.right <= right && it.bottom <= bottom }

    private fun hasOffer(rows: List<BoundedOcrLine>) =
        rows.any { CouponOcrRoleClassifier.hasCandidateOffer(it.text) } ||
            rows.zipWithNext().any { (a, b) -> CouponOcrRoleClassifier.hasCandidateOffer(a.text + "\n" + b.text) }

    fun anchorFlags(spans: List<OcrTextSpan>, bounds: PixelBounds): String {
        val rows = anchorRows(spans.filter { bounds.containsSpan(it) })
        return "offer=${hasOffer(rows)},label=${rows.any { labeledCode.matches(it.text) }}"
    }

    private fun PixelBounds.containsSpan(span: OcrTextSpan) = span.boundingBox.let {
        !it.isEmpty && it.left >= left && it.top >= top && it.right <= right && it.bottom <= bottom
    }

    // Tall discount glyphs can make the row tolerance swallow a smaller code below.
    // Split such a row only where adjacent centres leave the shorter text band.
    internal fun anchorRows(words: List<OcrTextSpan>): List<BoundedOcrLine> =
        BoundedOcrTextReconstructor.lines(words).flatMap { row ->
            val ordered = row.spanIndexes.sortedBy { words[it].boundingBox.centerY() }
            val bands = mutableListOf<MutableList<Int>>()
            for (index in ordered) {
                val last = bands.lastOrNull()
                val a = last?.let { words[it.last()].boundingBox }
                val b = words[index].boundingBox
                if (a == null || 2 * (b.centerY() - a.centerY()) > minOf(a.height(), b.height())) {
                    bands += mutableListOf(index)
                } else last.add(index)
            }
            if (bands.size == 1) listOf(row) else bands.flatMap { band ->
                BoundedOcrTextReconstructor.lines(band.map(words::get)).map { line ->
                    line.copy(spanIndexes = line.spanIndexes.map(band::get))
                }
            }
        }

    private fun action(line: BoundedOcrLine) =
        !codeLabel.containsMatchIn(line.text) && CouponOcrRoleClassifier.redemptionAction(line.text) != null

    // A labeled all-letter token locates a redemption area only. No code is returned.
    private fun anchors(spans: List<OcrTextSpan>, box: PixelBounds, replacing: Boolean): Set<Int>? {
        val local = spans.indices.filter { box.containsSpan(spans[it]) }
        val words = local.map(spans::get)
        val rows = anchorRows(words)
        val codes = rows.filter { labeledCode.matches(it.text) }
        val actions = rows.filter(::action)
        if (codes.size > 1 || actions.size > 1 || replacing && codes.isEmpty() ||
            rows.any {
                form.containsMatchIn(it.text) || (it !in codes && codeLabel.containsMatchIn(it.text)) ||
                    CouponOcrRoleClassifier.isStandaloneCodeToken(it.text)
            }) return null
        val cue = (codes.singleOrNull() ?: actions.singleOrNull() ?: return null).bounds
        val offers = rows.filter { it !in codes && it !in actions }
        val single = offers.filter { CouponOcrRoleClassifier.hasCandidateOffer(it.text) }
        val offer = if (single.isEmpty()) {
            offers.zipWithNext().singleOrNull { (a, b) ->
                CouponOcrRoleClassifier.hasCandidateOffer(a.text + "\n" + b.text)
            }?.toList() ?: return null
        } else listOf(single.singleOrNull() ?: return null)
        for (line in offer) {
            val b = line.bounds
            if (cue.contains(b.centerX(), b.centerY()) || b.contains(cue.centerX(), cue.centerY())) return null
        }
        // The reconstructor groups by baseline. Never bridge a gutter to populate a label.
        val selected = offer + codes + actions
        for (line in selected) for ((left, right) in line.spanIndexes.zipWithNext()) {
            val a = words[left].boundingBox
            val b = words[right].boundingBox
            if (b.left - a.right > minOf(a.height(), b.height())) return null
        }
        return selected.flatMapTo(linkedSetOf()) { row -> row.spanIndexes.map(local::get) }
    }

    /** Convert inclusive gradient samples to exclusive pixel bounds without adding a stride. */
    internal fun sourceComponents(pixels: IntArray, width: Int, height: Int): List<PixelBounds>? {
        val step = (maxOf(width, height) + ANALYSIS_EDGE - 1) / ANALYSIS_EDGE
        val boxes = mutableListOf<PixelBounds>()
        val complete = components(pixels, width, height, step) { edges ->
            val b = edges.box
            boxes += b.copy(right = b.right + 1, bottom = b.bottom + 1)
        }
        return boxes.takeIf { complete }
    }

    /** One eight-connected pass. Sampling uses the same source gradient as the four-side detector. */
    private inline fun components(p: IntArray, w: Int, h: Int, step: Int, visit: (Edges) -> Unit): Boolean {
        val cols = w / step
        val rows = h / step
        val mask = BooleanArray(cols * rows)
        val radius = EDGE_GRADIENT_RADIUS_PX
        for (y in 0 until rows) for (x in 0 until cols) {
            if (x * step !in radius until w - radius || y * step !in radius until h - radius) continue
            val i = (y * w + x) * step
            mask[y * cols + x] = VisualSurfaceBoundaryDetector.run {
                colorDistance(p[i - radius], p[i + radius]) >= MIN_EDGE_SCORE ||
                    colorDistance(p[i - w * radius], p[i + w * radius]) >= MIN_EDGE_SCORE
            }
        }
        val queue = IntArray(mask.size)
        var count = 0
        for (start in mask.indices) {
            if (!mask[start]) continue
            queue[0] = start
            mask[start] = false
            var head = 0
            var tail = 1
            var left = cols
            var right = 0
            var top = rows
            var bottom = 0
            while (head < tail) {
                val index = queue[head++]
                val x = index % cols
                val y = index / cols
                left = minOf(left, x)
                right = maxOf(right, x)
                top = minOf(top, y)
                bottom = maxOf(bottom, y)
                for (v in maxOf(0, y - 1)..minOf(rows - 1, y + 1)) {
                    for (u in maxOf(0, x - 1)..minOf(cols - 1, x + 1)) {
                        val n = v * cols + u
                        if (mask[n]) {
                            mask[n] = false
                            queue[tail++] = n
                        }
                    }
                }
            }
            if (right - left < cols * MIN_WIDTH || bottom - top < rows * MIN_HEIGHT) continue
            if (++count > MAX_COMPONENTS) return false
            val edges = Edges(PixelBounds(left * step, top * step, right * step, bottom * step))
            for (k in 0 until tail) edges.add(queue[k] % cols * step, queue[k] / cols * step)
            visit(edges)
        }
        return true
    }

    private class Edges(val box: PixelBounds) {
        private val left = IntArray(box.height + 1) { box.right }
        private val right = IntArray(box.height + 1) { box.left }
        private val top = IntArray(box.width + 1) { box.bottom }
        private val bottom = IntArray(box.width + 1) { box.top }

        fun add(x: Int, y: Int) {
            val i = x - box.left
            val j = y - box.top
            left[j] = minOf(left[j], x)
            right[j] = maxOf(right[j], x)
            top[i] = minOf(top[i], y)
            bottom[i] = maxOf(bottom[i], y)
        }

        // Least-squares slopes of the central half avoid corners and require one common orientation.
        fun align(step: Int): Frame? {
            fun fit(values: IntArray): Pair<Double, Double> {
                val mid = values.lastIndex / 2.0
                val start = (values.lastIndex / 4 / step) * step
                var sum = 0.0
                var xy = 0.0
                var xx = 0.0
                var n = 0
                for (i in start..values.lastIndex - start step step) {
                    sum += values[i]
                    xy += (i - mid) * values[i]
                    xx += (i - mid) * (i - mid)
                    n++
                }
                return sum / n to xy / xx
            }
            val (l, ls) = fit(left)
            val (r, rs) = fit(right)
            val (t, ts) = fit(top)
            val (b, bs) = fit(bottom)
            val angles = listOf(-ls, -rs, ts, bs).sorted()
            val slope = (angles[1] + angles[2]) / 2
            if (angles.any { abs(it - slope) * minOf(box.width, box.height) > 2 * step }) return null
            val cos = 1.0 / sqrt(1.0 + slope * slope)
            return Frame((l + r) / 2, (t + b) / 2, cos, slope * cos,
                ((r - l) * cos).roundToInt(), ((b - t) * cos).roundToInt())
        }
    }

    private class Frame(
        val cx: Double, val cy: Double, val cos: Double, val sin: Double, val width: Int, val height: Int
    ) {
        private val margin = maxOf(12, maxOf(width, height) / 10)
        private val fw = width + 2 * margin
        private val fh = height + 2 * margin
        val pixelCount: Long get() = fw.toLong() * fh

        fun contains(x: Int, y: Int): Boolean =
            abs((x - cx) * cos + (y - cy) * sin) <= width / 2 &&
                abs((y - cy) * cos - (x - cx) * sin) <= height / 2

        private fun x(u: Double, v: Double) = cx + u * cos - v * sin
        private fun y(u: Double, v: Double) = cy + u * sin + v * cos

        fun measure(src: IntArray, w: Int, viewport: PixelBounds, step: Int): MeasuredSurfaceBoundary? {
            if (minOf(width, height) <= 4 * step) return null
            fun map(b: PixelBounds): PixelBounds? {
                val u = (b.left + b.right - fw) / 2.0
                val v = (b.top + b.bottom - fh) / 2.0
                val dx = (b.width * cos + b.height * abs(sin)) / 2
                val dy = (b.height * cos + b.width * abs(sin)) / 2
                val l = floor(x(u, v) - dx).toInt()
                val t = floor(y(u, v) - dy).toInt()
                val r = ceil(x(u, v) + dx).toInt()
                val bottom = ceil(y(u, v) + dy).toInt()
                if (l < viewport.left || t < viewport.top || r > viewport.right || bottom > viewport.bottom) return null
                return PixelBounds(l, t, r, bottom)
            }
            // Every pixel, including the continuation probes, must have real source support.
            val envelope = map(PixelBounds(0, 0, fw, fh)) ?: return null
            if (envelope.right >= viewport.right || envelope.bottom >= viewport.bottom) return null
            val aligned = IntArray(fw * fh)
            for (j in 0 until fh) for (i in 0 until fw) {
                val u = i - fw / 2.0
                val v = j - fh / 2.0
                aligned[j * fw + i] = src[y(u, v).roundToInt() * w + x(u, v).roundToInt()]
            }
            val seed = PixelBounds(margin, margin, margin + width, margin + height)
            val measurement = VisualSurfaceBoundaryDetector.detectWithDiagnostics(
                aligned, fw, fh, seed, approximateOuterBounds = true
            ).measurement ?: return null
            val b = measurement.bounds
            val tolerance = 2 * step + EDGE_GRADIENT_RADIUS_PX
            if (!seed.contains(b, tolerance) || !b.contains(seed, tolerance)) return null
            return measurement.copy(bounds = map(b) ?: return null)
        }
    }
}
