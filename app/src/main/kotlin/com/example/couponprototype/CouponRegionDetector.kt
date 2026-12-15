package com.example.couponprototype

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import kotlin.math.abs

internal class CouponRegionDetector(bitmap: Bitmap) {
    private val pixels = PixelComponents(bitmap)
    private val imageWidth = bitmap.width
    private val imageHeight = bitmap.height
    private val repeatedGrid = RepeatedGridSurfaceDetector(bitmap)
    private val sourcePixels by lazy {
        IntArray(imageWidth * imageHeight).also { bitmap.getPixels(it, 0, imageWidth, 0, 0, imageWidth, imageHeight) }
    }
    private val closure by lazy {
        SurfaceClosureVerifier(imageWidth, imageHeight, pixels.stride) { x, y ->
            sourcePixels[y * imageWidth + x]
        }
    }

    fun measured(lines: List<OcrLine>): List<RegionProposal> {
        val repeated = repeatedGrid.detect(lines)
        val anchors = lines.filter { ACTION.matches(it.text.trim()) }
        val candidates = anchors.mapIndexedNotNull { index, anchor ->
            val uniform = pixels.closedCard(anchor.bounds, lines, isDetail(anchor, lines))
            val box = uniform ?: pixels.actionAnchoredMultibandCard(anchor.bounds)
            box?.let {
                RegionProposal(
                    "m${index + 1}",
                    it,
                    "measured",
                    anchor.text
                )
            }
        }.distinctBy { it.bounds }
        val peers = (candidates + repeated).map { it.bounds }
        val action = demoteMultipleActionAnchors(
            demoteRepeatedGridCoincident(candidates.map { admit(it, peers) }, repeated),
            anchors
        )
        val foreground = action.singleOrNull { pixels.isForeground(it.bounds) }
        // Revision 64: the anchor-less seed never displaces an action-anchored proposal.
        val seeded = if (action.isEmpty()) foregroundSeed(peers, repeated, anchors) else null
        val selected = foreground?.let(::listOf) ?: seeded?.let(::listOf) ?: action
        val merged = fuseProposals(selected + repeated, closure.radius)
        return merged.takeIf { it.size <= 24 }.orEmpty()
    }

    /**
     * Revision 73: the closure verdict a user-selected rectangle would get, for the record only. It is never
     * read by a gate; the user's rectangle replaces the closure proof for the field stage only.
     */
    fun closureDiagnostic(bounds: Rect): SurfaceClosureVerdict =
        closure.verify(bounds, listOf(bounds), pixels::isForeground)

    fun refineGemmaSeeds(seeds: List<RegionProposal>): List<RegionProposal> {
        val refined = seeds.mapIndexedNotNull { index, seed ->
            val box = pixels.refine(seed.bounds) ?: return@mapIndexedNotNull null
            RegionProposal("g${index + 1}", box, "gemma_refined")
        }.distinctBy { it.bounds }
        val peers = refined.map { it.bounds }
        return refined.map { admit(it, peers) }
            .sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
    }

    /**
     * Revision 63: a CTA-free foreground seed. Revision 64: it is asked only when the action path
     * produced no candidate proposal at all, whatever its admission; anchors with no measured card do
     * not block it, and it never replaces an action proposal. The single centre-seeded component that
     * passes the unchanged `isForeground` becomes `f1` (source `foreground_measured`, no anchor). It is
     * admitted by the same verifier, so it may be TRUSTED on either trusted basis, and passes the same
     * demotions; it is then the only selected proposal.
     */
    private fun foregroundSeed(
        peers: List<Rect>,
        repeated: List<RegionProposal>,
        anchors: List<OcrLine>
    ): RegionProposal? {
        val box = pixels.foregroundSurface() ?: return null
        val proposal = admit(RegionProposal("f1", box, "foreground_measured"), peers + box)
        return demoteMultipleActionAnchors(demoteRepeatedGridCoincident(listOf(proposal), repeated), anchors).single()
    }

    /** Admission depends only on the final geometry's measured pixel closure, never on how it was derived. */
    private fun admit(proposal: RegionProposal, peers: List<Rect>): RegionProposal {
        val verdict = closure.verify(proposal.bounds, peers, pixels::isForeground)
        return proposal.copy(
            fieldAdmission = verdict.admission,
            closure = verdict.closure,
            admissionBasis = verdict.basis
        )
    }

    private fun overlap(first: Rect, second: Rect): Float {
        val intersection = Rect()
        if (!intersection.setIntersect(first, second)) return 0f
        val union = first.width().toLong() * first.height() + second.width().toLong() * second.height() -
            intersection.width().toLong() * intersection.height()
        return if (union <= 0L) 0f else intersection.width().toFloat() * intersection.height() / union
    }

    private fun isDetail(anchor: OcrLine, lines: List<OcrLine>): Boolean =
        DETAIL_ACTION.matches(anchor.text.trim()) &&
            lines.any { it.text.startsWith("Code:", ignoreCase = true) } &&
            lines.any { it.text.equals("Offer Details", ignoreCase = true) } &&
            lines.any { it.text.startsWith("About ", ignoreCase = true) }

    companion object {
        internal fun sourceStride(width: Int): Int = if (width > 950) 2 else 1

        /**
         * Surface closure cannot make an action proposal field-authoritative when it describes
         * the same measured surface as a repeated-grid tile. Demotion preserves the proposal's
         * identity and geometry while keeping repeated-grid admission closed before fusion.
         */
        internal fun demoteRepeatedGridCoincident(
            proposals: List<RegionProposal>,
            repeated: List<RegionProposal>
        ): List<RegionProposal> {
            val grid = repeated.filter { it.admissionBasis == AdmissionBasis.REPEATED_GRID_DIAGNOSTIC }
            return proposals.map { proposal ->
                if (proposal.fieldAdmission != FieldAdmission.TRUSTED ||
                    grid.none { mutuallyCoincident(proposal.bounds, it.bounds) }
                ) proposal
                else proposal.copy(
                    fieldAdmission = FieldAdmission.MEASURE_ONLY,
                    closure = null,
                    admissionBasis = AdmissionBasis.REPEATED_GRID_COINCIDENT
                )
            }
        }

        /**
         * Closure proves a surface's edges, not that it is one coupon. A trusted proposal holding
         * two or more action-role anchors spans several coupons and keeps only measurement
         * authority. Demotion preserves the proposal's identity and geometry and runs before fusion.
         */
        internal fun demoteMultipleActionAnchors(
            proposals: List<RegionProposal>,
            anchors: List<OcrLine>
        ): List<RegionProposal> {
            val anchorBounds = anchors.map { it.bounds }.distinct()
            return proposals.map { proposal ->
                if (proposal.fieldAdmission != FieldAdmission.TRUSTED ||
                    anchorBounds.count { proposal.bounds.contains(it.centerX(), it.centerY()) } < 2
                ) proposal
                else proposal.copy(
                    fieldAdmission = FieldAdmission.MEASURE_ONLY,
                    closure = null,
                    admissionBasis = AdmissionBasis.MULTIPLE_ACTION_ANCHORS
                )
            }
        }

        private fun mutuallyCoincident(first: Rect, second: Rect): Boolean {
            val intersection = Rect()
            if (!intersection.setIntersect(first, second)) return false
            val shared = intersection.width().toLong() * intersection.height()
            return shared * 2 > first.width().toLong() * first.height() &&
                shared * 2 > second.width().toLong() * second.height()
        }

        /**
         * Keeps one proposal per geometric duplicate. An inner fragment never replaces the
         * proposal that encloses it, whatever either admission; otherwise TRUSTED beats
         * non-TRUSTED; otherwise the first proposal stays.
         */
        internal fun fuseProposals(proposals: List<RegionProposal>, fragmentMargin: Int): List<RegionProposal> =
            proposals.fold(mutableListOf<RegionProposal>()) { result, proposal ->
                val duplicate = result.indexOfFirst { geometricallySame(it.bounds, proposal.bounds) }
                if (duplicate < 0) result += proposal
                else result[duplicate] = preferred(result[duplicate], proposal, fragmentMargin)
                result
            }.sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))

        internal fun uniqueMaximalEnclosure(candidates: List<Rect>, margin: Int): Rect? =
            candidates.filter { candidate ->
                candidates.none { other ->
                    SurfaceClosureVerifier.isInnerFragment(candidate, other, margin)
                }
            }.singleOrNull()

        private fun preferred(existing: RegionProposal, incoming: RegionProposal, margin: Int): RegionProposal {
            if (SurfaceClosureVerifier.isInnerFragment(incoming.bounds, existing.bounds, margin)) return existing
            if (SurfaceClosureVerifier.isInnerFragment(existing.bounds, incoming.bounds, margin)) return incoming
            val existingTrusted = existing.fieldAdmission == FieldAdmission.TRUSTED
            val incomingTrusted = incoming.fieldAdmission == FieldAdmission.TRUSTED
            return if (incomingTrusted && !existingTrusted) incoming else existing
        }

        private fun geometricallySame(first: Rect, second: Rect): Boolean {
            val intersection = Rect()
            if (!intersection.setIntersect(first, second)) return false
            val intersectionArea = intersection.width().toLong() * intersection.height()
            val smallerArea = minOf(
                first.width().toLong() * first.height(),
                second.width().toLong() * second.height()
            )
            return intersection == first || intersection == second || intersectionArea * 2 >= smallerArea
        }

        internal val ACTION = Regex(
            """^(?:(?:claim|redeem|join|buy|shop|book|use|order) now|view products|choose|already expired)\s*[-→›>»❯⟩]?$""",
            RegexOption.IGNORE_CASE
        )
        /** Revision 63 centre-seed grid offsets, in sixteenths of the scaled image size. */
        private val FOREGROUND_SEED_OFFSETS = listOf(-3, -1, 0, 1, 3)

        /** Foreground inset divisor and luminance thresholds of [PixelComponents.isForeground], shared by
         * the verifier's Revision 63 dimmed-surround side test. */
        internal const val FOREGROUND_INSET_DIVISOR = 12
        internal const val FOREGROUND_INSIDE_MIN_LUMINANCE = 215
        internal const val FOREGROUND_OUTSIDE_MAX_LUMINANCE = 155

        /** Revision 63 minimum foreground side in source px (the group-4 simulation floor). */
        internal const val FOREGROUND_MIN_SIDE = 160
        private val DETAIL_ACTION = Regex("""^(?:buy|shop|book|order|use) now$""", RegexOption.IGNORE_CASE)
        internal val EXPIRY = Regex(
            """\b(?:expires?(?:\s+(?:on|in|at))?\s+\S.*|valid\s+(?:until|till|through)\s+\S.*|already expired)$""",
            RegexOption.IGNORE_CASE
        )
    }

    private inner class PixelComponents(bitmap: Bitmap) {
        val stride = sourceStride(bitmap.width)
        private val width = bitmap.width / stride
        private val height = bitmap.height / stride
        private val colors = IntArray(width * height)
        private val seen = IntArray(colors.size)
        private val queue = IntArray(colors.size)
        private var pass = 0

        init {
            val scaled = Bitmap.createScaledBitmap(bitmap, width, height, false)
            scaled.getPixels(colors, 0, width, 0, 0, width, height)
            if (scaled !== bitmap) scaled.recycle()
        }

        fun closedCard(anchor: Rect, lines: List<OcrLine>, detail: Boolean): Rect? {
            val x = anchor.centerX() / stride
            val y = anchor.centerY() / stride
            val h = maxOf(3, anchor.height() / stride)
            val samples = listOf(
                x to y - h * 2,
                x to y - h * 3,
                x to y - h * 4,
                x to y - h * 5,
                x to y + h * 2,
                x - anchor.width() / stride to y - h * 2
            )
            val local = samples.mapNotNull { (sx, sy) -> component(sx, sy) }
                .distinct()
                .filter { region ->
                    x in region.left until region.right && y in region.top until region.bottom &&
                        y - region.top >= h * 3 && region.height() >= h * 5 &&
                        region.width() >= anchor.width() / stride + h * 2 &&
                        region.left > 0 && region.right < width && region.top > 0 && region.bottom < height
                }
                .maxByOrNull { it.width().toLong() * it.height() } ?: return null
            if (local.width() * 2 > width) extendAcrossArtwork(local)
            val original = Rect(
                local.left * stride,
                local.top * stride,
                local.right * stride,
                local.bottom * stride
            )
            val badge = lines.singleOrNull {
                EXPIRY.find(it.text) != null && it.bounds.left >= original.left &&
                    it.bounds.right <= original.right && it.bounds.top < original.top &&
                    original.top - it.bounds.bottom <= it.bounds.height() / 2 &&
                    original.top - it.bounds.top <= it.bounds.height() * 2
            }
            if (badge != null) original.top = maxOf(0, badge.bounds.top - badge.bounds.height() / 3)
            if (detail) {
                val footer = lines.singleOrNull {
                    it.text.startsWith("About ", ignoreCase = true) &&
                        it.bounds.top > anchor.bottom &&
                        it.bounds.left >= original.left && it.bounds.right <= original.right
                }
                if (footer != null) {
                    original.bottom = minOf(imageHeight, footer.bounds.bottom + footer.bounds.height())
                }
            }
            return original.takeIf { it.isUsable(imageWidth, imageHeight) }
        }

        /**
         * Finds an enclosing coupon whose action row belongs to a different visual band than
         * its artwork and offer body. The action row supplies only a structural seed: every
         * returned boundary is measured from source-pixel steps and admitted by the unchanged
         * four-side closure verifier.
         */
        fun actionAnchoredMultibandCard(anchor: Rect): Rect? {
            val scaled = Rect(
                anchor.left / stride,
                anchor.top / stride,
                anchor.right / stride,
                anchor.bottom / stride
            )
            if (scaled.isEmpty) return null
            val lineHeight = maxOf(3, scaled.height())
            val railTop = maxOf(1, scaled.top - lineHeight * 2)
            val railBottom = minOf(height - 1, scaled.bottom + lineHeight * 2)
            val leftRails = clusteredEdges(1 until scaled.left) { x ->
                verticalSupport(x, railTop, railBottom)
            }
            val rightRails = clusteredEdges((scaled.right + 1) until width) { x ->
                verticalSupport(x, railTop, railBottom)
            }
            if (leftRails.isEmpty() || rightRails.isEmpty()) return null

            val candidates = leftRails.flatMap { left ->
                rightRails.flatMap rightRail@{ right ->
                    if (right - left < scaled.width() + lineHeight * 2) return@rightRail emptyList()
                    val topEdges = clusteredEdges(1 until maxOf(1, scaled.top - lineHeight * 3)) { y ->
                        horizontalSupport(y, left, right)
                    }
                    val bottomEdges = clusteredEdges((scaled.bottom + 1) until height) { y ->
                        horizontalSupport(y, left, right)
                    }
                    topEdges.flatMap { top ->
                        bottomEdges.mapNotNull { bottom ->
                            if (bottom - top < lineHeight * 5 || (bottom - top) * 2 < right - left) {
                                return@mapNotNull null
                            }
                            refineOriginalBoundary(
                                Rect(left * stride, top * stride, right * stride, bottom * stride)
                            )
                                .takeIf { bounds ->
                                    bounds.left > 0 && bounds.top > 0 &&
                                        bounds.right < imageWidth && bounds.bottom < imageHeight &&
                                        bounds.contains(anchor.centerX(), anchor.centerY()) &&
                                        bounds.isUsable(imageWidth, imageHeight)
                                }
                        }
                    }
                }
            }.distinct()
            if (candidates.isEmpty()) return null
            val closed = candidates.filter { candidate ->
                insideDistinctFromSurround(candidate) &&
                    closure.verify(candidate, listOf(candidate)).admission == FieldAdmission.TRUSTED
            }
            return uniqueMaximalEnclosure(closed, closure.radius)
        }

        private fun refineOriginalBoundary(bounds: Rect): Rect {
            fun verticalScore(x: Int): Int {
                if (x !in 1 until imageWidth) return -1
                return (bounds.top until bounds.bottom).count { y ->
                    colorDistance(
                        sourcePixels[y * imageWidth + x - 1],
                        sourcePixels[y * imageWidth + x]
                    ) > SURFACE_COLOR_TOLERANCE
                }
            }
            fun horizontalScore(y: Int): Int {
                if (y !in 1 until imageHeight) return -1
                return (bounds.left until bounds.right).count { x ->
                    colorDistance(
                        sourcePixels[(y - 1) * imageWidth + x],
                        sourcePixels[y * imageWidth + x]
                    ) > SURFACE_COLOR_TOLERANCE
                }
            }
            fun strongest(center: Int, limit: Int, score: (Int) -> Int): Int =
                (maxOf(1, center - stride)..minOf(limit - 1, center + stride))
                    .maxByOrNull(score) ?: center
            return Rect(
                strongest(bounds.left, imageWidth, ::verticalScore),
                strongest(bounds.top, imageHeight, ::horizontalScore),
                strongest(bounds.right, imageWidth, ::verticalScore),
                strongest(bounds.bottom, imageHeight, ::horizontalScore)
            )
        }

        private fun insideDistinctFromSurround(bounds: Rect): Boolean {
            val rect = Rect(
                bounds.left / stride,
                bounds.top / stride,
                bounds.right / stride,
                bounds.bottom / stride
            )
            val inset = 3
            if (rect.left <= inset || rect.top <= inset ||
                rect.right + inset >= width || rect.bottom + inset >= height
            ) return false
            val outside = mutableListOf<Int>()
            for (x in rect.left until rect.right) {
                outside += colors[(rect.top - inset) * width + x]
                outside += colors[(rect.bottom - 1 + inset) * width + x]
            }
            for (y in rect.top until rect.bottom) {
                outside += colors[y * width + rect.left - inset]
                outside += colors[y * width + rect.right - 1 + inset]
            }
            fun median(shift: Int): Int = outside.map { (it shr shift) and 0xFF }.sorted()[outside.size / 2]
            val surround = (median(16) shl 16) or (median(8) shl 8) or median(0)
            fun distinct(samples: List<Int>): Boolean =
                samples.count { colorDistance(it, surround) > SURROUND_COLOR_TOLERANCE } * 2 > samples.size
            val top = (rect.left until rect.right).map { x -> colors[(rect.top + inset) * width + x] }
            val bottom = (rect.left until rect.right).map { x -> colors[(rect.bottom - 1 - inset) * width + x] }
            val left = (rect.top until rect.bottom).map { y -> colors[y * width + rect.left + inset] }
            val right = (rect.top until rect.bottom).map { y -> colors[y * width + rect.right - 1 - inset] }
            return distinct(top) && distinct(bottom) && distinct(left) && distinct(right)
        }

        private fun clusteredEdges(range: IntRange, support: (Int) -> Boolean): List<Int> {
            if (range.isEmpty()) return emptyList()
            val positions = range.filter(support)
            if (positions.isEmpty()) return emptyList()
            val clusters = mutableListOf<MutableList<Int>>()
            positions.forEach { position ->
                val cluster = clusters.lastOrNull()
                if (cluster == null || position > cluster.last() + 1) clusters += mutableListOf(position)
                else cluster += position
            }
            return clusters.map { cluster -> cluster[cluster.size / 2] }
        }

        private fun verticalSupport(x: Int, top: Int, bottom: Int): Boolean {
            if (x !in 1 until width || bottom <= top) return false
            var supported = 0
            for (y in top until bottom) {
                if (colorDistance(colors[y * width + x - 1], colors[y * width + x]) >
                    SURFACE_COLOR_TOLERANCE
                ) supported++
            }
            return supported * 2 > bottom - top
        }

        private fun horizontalSupport(y: Int, left: Int, right: Int): Boolean {
            if (y !in 1 until height || right <= left) return false
            var supported = 0
            for (x in left until right) {
                if (colorDistance(colors[(y - 1) * width + x], colors[y * width + x]) >
                    SURFACE_COLOR_TOLERANCE
                ) supported++
            }
            return supported * 2 > right - left
        }

        private fun extendAcrossArtwork(region: Rect) {
            if (region.left < 3 || region.right + 3 >= width) return
            val surround = colors[region.centerY() * width + region.left - 3]
            if (colorDistance(surround, colors[region.centerY() * width + region.right + 3]) >
                SURROUND_COLOR_TOLERANCE
            ) return
            var edge = region.top
            while (edge > 1) {
                val base = (edge - 1) * width
                if (colorDistance(surround, colors[base + region.left - 3]) > SURROUND_COLOR_TOLERANCE ||
                    colorDistance(surround, colors[base + region.right + 3]) > SURROUND_COLOR_TOLERANCE
                ) break
                val isGap = (1..7).all { part ->
                    colorDistance(
                        surround,
                        colors[base + region.left + region.width() * part / 8]
                    ) <= SURROUND_COLOR_TOLERANCE
                }
                if (isGap) break
                edge--
            }
            region.top = edge
        }

        /**
         * Revision 63: the one connected surface found from a 5 x 5 grid of seeds around the image
         * centre (offsets -3, -1, 0, 1, 3 sixteenths of each dimension; a seed inside an already found
         * component is skipped) that is at least [FOREGROUND_MIN_SIDE] px on each side, touches no
         * image edge, and passes [isForeground]. None, or two or more, gives null. Pixels only.
         */
        fun foregroundSurface(): Rect? {
            val found = mutableListOf<Rect>()
            for (a in FOREGROUND_SEED_OFFSETS) for (c in FOREGROUND_SEED_OFFSETS) {
                val sx = width / 2 + a * width / 16
                val sy = height / 2 + c * height / 16
                if (found.any { it.contains(sx, sy) }) continue
                component(sx, sy)?.let { if (it !in found) found += it }
            }
            return found.map { Rect(it.left * stride, it.top * stride, it.right * stride, it.bottom * stride) }
                .filter {
                    it.width() >= FOREGROUND_MIN_SIDE && it.height() >= FOREGROUND_MIN_SIDE &&
                        it.left > 0 && it.top > 0 && it.right < imageWidth && it.bottom < imageHeight &&
                        isForeground(it)
                }
                .distinct()
                .singleOrNull()
        }

        fun isForeground(box: Rect): Boolean {
            val rect = Rect(box.left / stride, box.top / stride, box.right / stride, box.bottom / stride)
            if (!rect.contains(width / 2, height / 2) || rect.width() * 8 !in width * 2..width * 5) return false
            val dx = maxOf(1, rect.width() / FOREGROUND_INSET_DIVISOR)
            val dy = maxOf(1, rect.height() / FOREGROUND_INSET_DIVISOR)
            val inside = listOf(
                rect.left + dx to rect.top + dy,
                rect.right - dx to rect.top + dy,
                rect.left + dx to rect.bottom - dy,
                rect.right - dx to rect.bottom - dy
            ).map { luminance(it.first, it.second) }
            val outside = listOf(
                rect.left - dx to rect.top + dy,
                rect.right + dx to rect.top + dy,
                rect.left - dx to rect.bottom - dy,
                rect.right + dx to rect.bottom - dy
            ).map { luminance(it.first, it.second) }
            return inside.min() > FOREGROUND_INSIDE_MIN_LUMINANCE &&
                outside.max() < FOREGROUND_OUTSIDE_MAX_LUMINANCE
        }

        fun refine(seed: Rect): Rect? {
            val scaled = Rect(
                seed.left / stride,
                seed.top / stride,
                seed.right / stride,
                seed.bottom / stride
            )
            if (scaled.isEmpty) return null
            val offsets = listOf(1, 2, 3)
            val enclosing = offsets.flatMap { xOffset ->
                offsets.mapNotNull { yOffset ->
                    component(
                        scaled.left + scaled.width() * xOffset / 4,
                        scaled.top + scaled.height() * yOffset / 4
                    )
                }
            }.distinct().filter { overlap(it, scaled) >= 0.5f }.singleOrNull() ?: return null
            return Rect(
                enclosing.left * stride,
                enclosing.top * stride,
                enclosing.right * stride,
                enclosing.bottom * stride
            ).takeIf { it.isUsable(imageWidth, imageHeight) }
        }

        private fun luminance(x: Int, y: Int): Int {
            val color = colors[y.coerceIn(0, height - 1) * width + x.coerceIn(0, width - 1)]
            return (Color.red(color) * 3 + Color.green(color) * 6 + Color.blue(color)) / 10
        }

        private fun component(x: Int, y: Int): Rect? {
            if (x !in 1 until width - 1 || y !in 1 until height - 1) return null
            val seed = y * width + x
            val seedColor = colors[seed]
            val stamp = ++pass
            queue[0] = seed
            seen[seed] = stamp
            var size = 1
            var current = 0
            var left = x
            var right = x
            var top = y
            var bottom = y
            fun visit(index: Int) {
                if (seen[index] == stamp || colorDistance(seedColor, colors[index]) > SURFACE_COLOR_TOLERANCE) return
                seen[index] = stamp
                queue[size++] = index
            }
            while (current < size) {
                val index = queue[current++]
                val row = index / width
                val column = index % width
                if (column == 0 || column == width - 1 || row == 0 || row == height - 1) return null
                left = minOf(left, column)
                right = maxOf(right, column)
                top = minOf(top, row)
                bottom = maxOf(bottom, row)
                visit(index - 1)
                visit(index + 1)
                visit(index - width)
                visit(index + width)
            }
            val area = (right - left + 1).toLong() * (bottom - top + 1)
            if (size * 3L < area) return null
            return Rect(left, top, right + 1, bottom + 1)
        }

        private fun colorDistance(first: Int, second: Int): Int = maxOf(
            abs(Color.red(first) - Color.red(second)),
            abs(Color.green(first) - Color.green(second)),
            abs(Color.blue(first) - Color.blue(second))
        )
    }
}
