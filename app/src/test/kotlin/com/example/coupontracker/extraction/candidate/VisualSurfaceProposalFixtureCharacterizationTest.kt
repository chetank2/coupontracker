package com.example.coupontracker.extraction.candidate

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.ocr.OcrTextSpan
import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class VisualSurfaceProposalFixtureCharacterizationTest {
    @Test
    fun `exact dark reward grid yields four complete surfaces and no false modal`() {
        val file = fixture(
            "coupon-training/web_ui/static/uploads/dd29f192-47a0-4c2a-91ff-3ebfe388a0db.jpeg"
        )
        val bytes = file.readBytes()
        assertEquals("f6ef69381616d65a41c0d8bcc54ce0d88f95d10bbc36fab7da34093e36370c1e", sha256(bytes))
        val bitmap = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
        val spans = buildList {
            addBodyWithAction(40, 354, 240, 536)
            addBodyWithAction(300, 354, 500, 536)
            addBodyWithAction(40, 686, 240, 868)
            addBodyWithAction(300, 686, 500, 868)
        }
        val structuralSeeds = StructuralOcrSurfaceSeedGenerator.generate(
            spans = spans,
            sourceWidth = bitmap.width,
            sourceHeight = bitmap.height,
            evidenceId = { OcrEvidenceId.global("dark-grid", 0, it) }
        )
        val result = VisualSurfaceProposalGenerator().proposeWithDiagnostics(
            context(bitmap, structuralSeeds, spans),
            originalResolution = true
        )
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)

        assertEquals(structuralSeeds.toString(), 4, structuralSeeds.size)
        assertEquals(result.toString(), 4, result.proposals.size)
        assertTrue(result.proposals.all { it.completeness == CandidateCompleteness.COMPLETE })
        assertTrue(result.proposals.all { it.regionType == CandidateRegionType.CARD })
        assertTrue(result.proposals.all {
            it.directMeasurement?.closure == FullSurfaceClosure.FULL_SURFACE
        })
        val actualBounds = result.proposals.map { it.bounds }
            .sortedWith(compareBy<PixelBounds> { it.top }.thenBy { it.left })
        val expectedBounds = listOf(
            PixelBounds(25, 275, 257, 581),
            PixelBounds(282, 275, 515, 581),
            PixelBounds(25, 606, 257, 915),
            PixelBounds(282, 606, 515, 915)
        )
        assertTrue(
            "seeds=$structuralSeeds expected=$expectedBounds actual=$actualBounds",
            expectedBounds.zip(actualBounds).all { (expected, actual) ->
                approximately(expected, actual, tolerance = 6)
            }
        )
        actualBounds.forEachIndexed { index, first ->
            actualBounds.drop(index + 1).forEach { second ->
                assertTrue("$first intersects $second", first.intersection(second) == null)
                val horizontalGutter = maxOf(first.left, second.left) -
                    minOf(first.right, second.right)
                val verticalGutter = maxOf(first.top, second.top) -
                    minOf(first.bottom, second.bottom)
                assertTrue("$first has no positive gutter from $second",
                    horizontalGutter > 0 || verticalGutter > 0)
            }
        }
        assertTrue(actualBounds.take(2).all { kotlin.math.abs(it.bottom - 563) > 6 })
        assertTrue(actualBounds.drop(2).all { kotlin.math.abs(it.bottom - 896) > 6 })
        assertTrue(ForegroundSurfaceBoundaryDetector.detect(pixels, bitmap.width, bitmap.height) == null)
    }

    @Test
    fun `exact Amazon grid retains six complete measured surfaces`() {
        val file = fixture(
            "coupon-training/web_ui/static/uploads/9280a622-e2e1-42f6-a298-74861c5b5337.jpeg"
        )
        val bytes = file.readBytes()
        assertEquals("6ae606f9832e32d681f3bb19e06dbfdb9d995286f6e611174f0bb67931d53356", sha256(bytes))
        val bitmap = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
        val seeds = listOf(
            seed(45, 245, 245, 420), seed(290, 245, 490, 420),
            seed(45, 575, 245, 750), seed(290, 575, 490, 750),
            seed(45, 905, 245, 1080), seed(290, 905, 490, 1080)
        )
        val result = VisualSurfaceProposalGenerator().proposeWithDiagnostics(
            context(bitmap, seeds),
            originalResolution = true
        )

        assertEquals(result.toString(), 6, result.proposals.size)
        assertTrue(result.proposals.all { it.completeness == CandidateCompleteness.COMPLETE })
        assertTrue(result.proposals.all {
            it.directMeasurement?.closure == FullSurfaceClosure.FULL_SURFACE
        })
    }

    @Test
    fun `dark two by two peers are independent surfaces rather than row-wide owners`() {
        val bitmap = peerGrid(
            background = 0xff777777.toInt(),
            surface = 0xff181818.toInt(),
            columns = 2,
            rows = 2
        )
        val spans = listOf(
            OcrTextSpan("top left", Rect(60, 90, 210, 130), 0.95f),
            OcrTextSpan("top right", Rect(340, 90, 490, 130), 0.95f),
            OcrTextSpan("bottom left", Rect(60, 310, 210, 350), 0.95f),
            OcrTextSpan("bottom right", Rect(340, 310, 490, 350), 0.95f)
        )
        val evidenceIds = spans.indices.map { OcrEvidenceId.global("fixture", 0, it) }
        val result = VisualSurfaceProposalGenerator().proposeWithDiagnostics(
            context(
                bitmap,
                listOf(
                    SurfaceSearchSeed(
                        PixelBounds(35, 80, 525, 180),
                        setOf(evidenceIds[0], evidenceIds[1])
                    ),
                    SurfaceSearchSeed(
                        PixelBounds(35, 300, 525, 400),
                        setOf(evidenceIds[2], evidenceIds[3])
                    )
                ),
                spans
            ),
            originalResolution = true
        )

        assertEquals(result.toString(), 4, result.proposals.size)
        assertTrue(result.proposals.all { it.bounds.width < bitmap.width / 2 })
        assertEquals(4, result.proposals.map { it.bounds }.distinct().size)
        assertEquals(evidenceIds.toSet(), result.proposals.flatMap { it.ocrSpanIds }.toSet())
        assertTrue(result.proposals.all { it.ocrSpanIds.size == 1 })
        val composed = CouponSurfaceCompositionPolicy.compose(
            proposals = result.proposals,
            spans = spans,
            sourceWidth = bitmap.width,
            sourceHeight = bitmap.height,
            bundleSeeds = emptyList()
        )
        assertEquals(4, CandidateSceneGraphFuser().fuse(composed).size)
        assertEquals(
            2,
            result.rejections.count {
                it.reason == SurfaceProposalRejectionReason.COMPOSITE_INTERIOR_SPLIT
            }
        )

        val reversed = VisualSurfaceProposalGenerator().proposeWithDiagnostics(
            context(
                bitmap,
                listOf(
                    SurfaceSearchSeed(
                        PixelBounds(35, 300, 525, 400),
                        setOf(evidenceIds[2], evidenceIds[3])
                    ),
                    SurfaceSearchSeed(
                        PixelBounds(35, 80, 525, 180),
                        setOf(evidenceIds[0], evidenceIds[1])
                    )
                ),
                spans
            ),
            originalResolution = true
        )
        assertEquals(result.proposals.map { it.bounds }, reversed.proposals.map { it.bounds })
    }

    @Test
    fun `six independently bordered peers remain six surfaces`() {
        val bitmap = peerGrid(
            background = 0xff202020.toInt(),
            surface = 0xfff5f5f5.toInt(),
            columns = 2,
            rows = 3
        )
        val seeds = buildList {
            repeat(3) { row ->
                add(seed(55, 80 + row * 220, 225, 180 + row * 220))
                add(seed(335, 80 + row * 220, 505, 180 + row * 220))
            }
        }

        val result = VisualSurfaceProposalGenerator().proposeWithDiagnostics(
            context(bitmap, seeds),
            originalResolution = true
        )

        assertEquals(result.toString(), 6, result.proposals.size)
        assertTrue(result.proposals.none { it.completeness != CandidateCompleteness.COMPLETE })
    }

    @Test
    fun `three direct sides at viewport edge create only a non owning partial exclusion`() {
        val bitmap = Bitmap.createBitmap(320, 760, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xff777777.toInt())
        fill(bitmap, 30, 500, 290, 760, 0xff181818.toInt())

        val result = VisualSurfaceProposalGenerator().proposeWithDiagnostics(
            context(bitmap, listOf(seed(75, 590, 245, 730))),
            originalResolution = true
        )

        val partial = result.proposals.single()
        assertEquals(CandidateRegionType.PARTIAL_CARD, partial.regionType)
        assertEquals(CandidateCompleteness.PARTIAL_BOTTOM, partial.completeness)
        assertEquals(bitmap.height, partial.bounds.bottom)
        assertTrue(!partial.boundarySupported)
        assertTrue(partial.directMeasurement == null)
        val fused = CandidateSceneGraphFuser().fuse(result.proposals).single()
        assertTrue(fused.ownershipAmbiguous)
        assertTrue(listOf(fused).toGemmaAdjudicationProposals(bitmap.width, bitmap.height).isEmpty())
    }

    @Test
    fun `three direct sides away from viewport edge do not create geometry`() {
        val bitmap = Bitmap.createBitmap(320, 760, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xff777777.toInt())
        fill(bitmap, 30, 120, 290, 760, 0xff181818.toInt())

        val result = VisualSurfaceProposalGenerator().proposeWithDiagnostics(
            context(bitmap, listOf(seed(75, 220, 245, 350))),
            originalResolution = true
        )

        assertTrue(result.proposals.isEmpty())
    }

    @Test
    fun `seed footer closes at card edge before a stronger distant viewport boundary`() {
        val bitmap = Bitmap.createBitmap(320, 760, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xff777777.toInt())
        fill(bitmap, 30, 180, 290, 600, 0xff181818.toInt())
        fill(bitmap, 45, 500, 275, 535, 0xffeeeeee.toInt())
        fill(bitmap, 0, 700, 320, 760, 0xff050505.toInt())

        val result = VisualSurfaceProposalGenerator().proposeWithDiagnostics(
            context(bitmap, listOf(seed(75, 260, 245, 590))),
            originalResolution = true
        )

        val bounds = result.proposals.single().bounds
        assertTrue("$bounds", kotlin.math.abs(bounds.bottom - 600) <= 4)
        assertTrue("$bounds", bounds.bottom < 700)
    }

    @Test
    fun `bounded inward fallback recovers card edge when OCR padding overshoots`() {
        val bitmap = Bitmap.createBitmap(320, 760, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xff777777.toInt())
        fill(bitmap, 30, 180, 290, 600, 0xff181818.toInt())

        val result = VisualSurfaceProposalGenerator().proposeWithDiagnostics(
            context(bitmap, listOf(seed(25, 175, 295, 605))),
            originalResolution = true
        )

        val bounds = result.proposals.single().bounds
        assertTrue("$bounds", kotlin.math.abs(bounds.left - 30) <= 4)
        assertTrue("$bounds", kotlin.math.abs(bounds.top - 180) <= 4)
        assertTrue("$bounds", kotlin.math.abs(bounds.right - 290) <= 4)
        assertTrue("$bounds", kotlin.math.abs(bounds.bottom - 600) <= 4)
    }

    @Test
    fun `viewport touching OCR seed cannot escape the pixel gradient envelope`() {
        val bitmap = Bitmap.createBitmap(540, 1200, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xff202020.toInt())
        val viewportTouchingSeeds = listOf(
            seed(371, 0, 540, 110),
            seed(0, 180, 170, 300),
            seed(370, 400, 540, 520),
            seed(180, 1090, 360, 1200)
        )

        viewportTouchingSeeds.forEach { touchingSeed ->
            val result = VisualSurfaceProposalGenerator().proposeWithDiagnostics(
                context(bitmap, listOf(touchingSeed)),
                originalResolution = true
            )
            assertTrue(result.proposals.isEmpty())
            assertEquals(1, result.rejections.size)
        }
    }

    @Test
    fun `tiny viewport window returns a typed rejection instead of scanning outside pixels`() {
        val width = 20
        val height = 20
        val result = VisualSurfaceBoundaryDetector.detectWithDiagnostics(
            pixels = IntArray(width * height),
            width = width,
            height = height,
            seed = PixelBounds(0, 0, 1, 1),
            searchWindow = PixelBounds(0, 0, 1, 1)
        )

        assertTrue(result.measurement == null)
        assertTrue(result.rejectionReason != null)
    }

    @Test
    fun `one internal divider does not split a single directly bordered surface`() {
        val bitmap = Bitmap.createBitmap(560, 420, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xff777777.toInt())
        fill(bitmap, 30, 50, 530, 370, 0xff181818.toInt())
        fill(bitmap, 280, 50, 530, 370, 0xff242424.toInt())

        val result = VisualSurfaceProposalGenerator().proposeWithDiagnostics(
            context(bitmap, listOf(seed(75, 100, 485, 320))),
            originalResolution = true
        )

        assertEquals(result.toString(), 1, result.proposals.size)
        assertTrue(result.proposals.single().bounds.width > 490)
    }

    @Test
    fun `paired internal panel edges do not split an ordinary card-shaped surface`() {
        val bitmap = Bitmap.createBitmap(320, 400, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xff202020.toInt())
        fill(bitmap, 40, 50, 280, 350, 0xfff5f5f5.toInt())
        fill(bitmap, 40, 185, 280, 215, 0xff303030.toInt())

        val result = VisualSurfaceProposalGenerator().proposeWithDiagnostics(
            context(bitmap, listOf(seed(75, 90, 245, 310))),
            originalResolution = true
        )

        assertEquals(result.toString(), 1, result.proposals.size)
        assertTrue(result.rejections.none {
            it.reason == SurfaceProposalRejectionReason.COMPOSITE_INTERIOR_SPLIT
        })
    }

    @Test
    fun `incomplete peer evidence fails boundary validation without inventing a child`() {
        val bitmap = Bitmap.createBitmap(560, 420, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xff777777.toInt())
        fill(bitmap, 20, 40, 260, 220, 0xff181818.toInt())
        fill(bitmap, 300, 40, 540, 420, 0xff181818.toInt())

        val result = VisualSurfaceProposalGenerator().proposeWithDiagnostics(
            context(bitmap, listOf(seed(35, 80, 525, 180))),
            originalResolution = true
        )

        assertTrue(result.proposals.isEmpty())
        assertTrue(result.toString(), result.rejections.any {
            it.reason == SurfaceProposalRejectionReason.INVALID_MEASURED_BOUNDS
        })
    }

    @Test
    fun `exact unseen fixtures reject geometry without four directly supported sides`() {
        cases().forEach { case ->
            val bytes = case.file.readBytes()
            assertEquals(case.sha256, sha256(bytes))
            val bitmap = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
            val result = VisualSurfaceProposalGenerator().proposeWithDiagnostics(
                context(bitmap, case.seeds),
                originalResolution = true
            )

            assertTrue("${case.file}: ${result.proposals}", result.proposals.isEmpty())
            assertEquals(case.seeds.size, result.rejections.size)
            assertTrue(result.rejections.all {
                it.reason == SurfaceProposalRejectionReason.INSUFFICIENT_DIRECT_SIDE_SUPPORT
            })
            assertTrue(result.rejections.all { it.supportedSides.size < SurfaceSide.entries.size })
        }
    }

    @Test
    fun `directly bordered surface is accepted with stable deduplicated identity`() {
        val bitmap = Bitmap.createBitmap(240, 220, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xff151515.toInt())
        for (y in 35 until 185) for (x in 25 until 215) {
            bitmap.setPixel(x, y, 0xffeeeeee.toInt())
        }
        val seed = SurfaceSearchSeed(PixelBounds(80, 80, 165, 140), setOf("ocr-1"))
        val duplicate = seed.copy(ocrSpanIds = setOf("ocr-2"))
        val generator = VisualSurfaceProposalGenerator()

        val forward = generator.proposeWithDiagnostics(context(bitmap, listOf(seed, duplicate)))
        val reversed = generator.proposeWithDiagnostics(context(bitmap, listOf(duplicate, seed)))

        assertEquals(1, forward.proposals.size)
        assertEquals(forward.proposals.map { it.proposalId }, reversed.proposals.map { it.proposalId })
        assertEquals(setOf("ocr-1", "ocr-2"), forward.proposals.single().ocrSpanIds)
        assertTrue(forward.proposals.single().boundarySupported)
        assertEquals(
            forward.proposals.single().bounds,
            forward.proposals.single().directMeasurement?.bounds
        )
    }

    private fun context(
        bitmap: Bitmap,
        seeds: List<SurfaceSearchSeed>,
        spans: List<OcrTextSpan> = emptyList()
    ) = ProposalContext(
        sessionId = "fixture",
        layoutRevision = 0,
        bitmap = bitmap,
        globalOcrSpans = spans,
        hybridRegions = emptyList(),
        heuristicDetection = null,
        ocrOwnershipSeeds = seeds
    )

    private fun cases(): List<Case> = listOf(
        Case(
            fixture("benchmark/goldenset/images/ajio_flat50_clean.png"),
            "86216d2b3e1ac6d91cb379c7d5aa1d8d67b6a94c7b5bc32e163a0df4f671487a",
            listOf(seed(24, 30, 180, 185))
        ),
        Case(
            fixture("benchmark/goldenset/images/myntra_no_code.png"),
            "9d74e482a332c7ad8dfd7a39483da3b566456a1a3201489d37b1ced7a09a2168",
            listOf(seed(24, 30, 180, 185))
        ),
        Case(
            fixture("benchmark/goldenset/multi/images/four_coupon_diverse.png"),
            "33774149ca38f50d0c8224be3411b12a70ffa72cbf247f9fb22538526947e1b6",
            listOf(
                seed(20, 15, 190, 110),
                seed(20, 135, 190, 230),
                seed(20, 255, 190, 350),
                seed(20, 375, 190, 475)
            )
        )
    )

    private fun fixture(relativePath: String): File = File("../$relativePath").canonicalFile
        .also { require(it.isFile) { "Missing fixture: $it" } }

    private fun seed(left: Int, top: Int, right: Int, bottom: Int) =
        SurfaceSearchSeed(PixelBounds(left, top, right, bottom), emptySet())

    private fun MutableList<OcrTextSpan>.addBodyWithAction(
        left: Int,
        top: Int,
        right: Int,
        actionTop: Int
    ) {
        add(OcrTextSpan("alpha", Rect(left, top, right, top + 16), 0.95f))
        add(OcrTextSpan("beta", Rect(left, top + 28, right, top + 44), 0.95f))
        add(OcrTextSpan("gamma", Rect(left, top + 56, right, top + 72), 0.95f))
        add(OcrTextSpan("action", Rect(left + 55, actionTop, right - 45, actionTop + 18), 0.95f))
    }

    private fun peerGrid(
        background: Int,
        surface: Int,
        columns: Int,
        rows: Int
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(560, 760, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(background)
        repeat(rows) { row ->
            repeat(columns) { column ->
                val left = 20 + column * 280
                val top = 40 + row * 220
                fill(bitmap, left, top, left + 240, top + 180, surface)
            }
        }
        return bitmap
    }

    private fun fill(
        bitmap: Bitmap,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        color: Int
    ) {
        for (y in top until bottom) for (x in left until right) bitmap.setPixel(x, y, color)
    }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it) }

    private fun approximately(
        expected: PixelBounds,
        actual: PixelBounds,
        tolerance: Int
    ): Boolean = kotlin.math.abs(expected.left - actual.left) <= tolerance &&
        kotlin.math.abs(expected.top - actual.top) <= tolerance &&
        kotlin.math.abs(expected.right - actual.right) <= tolerance &&
        kotlin.math.abs(expected.bottom - actual.bottom) <= tolerance

    private data class Case(
        val file: File,
        val sha256: String,
        val seeds: List<SurfaceSearchSeed>
    )
}
