package com.example.coupontracker.extraction.candidate

import java.security.MessageDigest
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.json.JSONObject

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class ForegroundSurfaceBoundaryDetectorTest {
    @Test
    fun `exact foreground modal fixture resolves outer measured surface`() {
        val fixtureBytes = resourceBytes("fixtures/foreground_modal_over_background_cards.jpg")
        val annotation = JSONObject(
            resourceBytes("fixtures/foreground_modal_over_background_cards.json")
                .toString(Charsets.UTF_8)
        )
        val hash = MessageDigest.getInstance("SHA-256").digest(fixtureBytes)
            .joinToString("") { "%02x".format(it) }
        assertEquals(annotation.getString("sha256"), hash)
        val fixture = requireNotNull(BitmapFactory.decodeByteArray(fixtureBytes, 0, fixtureBytes.size))
        assertEquals(annotation.getInt("width"), fixture.width)
        assertEquals(annotation.getInt("height"), fixture.height)
        val pixels = IntArray(fixture.width * fixture.height)
        fixture.getPixels(pixels, 0, fixture.width, 0, 0, fixture.width, fixture.height)

        val result = ForegroundSurfaceBoundaryDetector.detect(pixels, fixture.width, fixture.height)
        val proposal = ForegroundSurfaceProposalGenerator().propose(
            ProposalContext(
                sessionId = "fixture",
                layoutRevision = 0,
                bitmap = fixture,
                globalOcrSpans = emptyList(),
                hybridRegions = emptyList(),
                heuristicDetection = null
            )
        ).single()

        assertNotNull(result)
        val expectedJson = annotation.getJSONObject("expectedSurface")
        val boundsJson = expectedJson.getJSONObject("pixelBounds")
        val expected = PixelBounds(
            boundsJson.getInt("left"),
            boundsJson.getInt("top"),
            boundsJson.getInt("right"),
            boundsJson.getInt("bottom")
        )
        val minimumIou = expectedJson.getDouble("minimumIoU")
        assertEquals("MODAL", expectedJson.getString("regionType"))
        assertEquals("COMPLETE", expectedJson.getString("completeness"))
        assertTrue(expectedJson.getBoolean("foreground"))
        assertEquals("OUTSIDE_EXPECTED_SURFACE", annotation.getString("excludedFieldSource"))
        assertTrue(!annotation.getBoolean("allowCouponCommit"))
        assertTrue("actual=${result!!.bounds}", result.bounds.iou(expected) >= minimumIou)
        assertTrue("must include modal header", result.bounds.top <= 950)
        assertTrue("production=${proposal.bounds}", proposal.bounds.iou(expected) >= minimumIou)
        assertTrue("production must include modal header", proposal.bounds.top <= 950)

        val changedPixels = pixels.copyOf()
        for (y in 0 until fixture.height) for (x in 0 until fixture.width) {
            if (x !in expected.left until expected.right || y !in expected.top until expected.bottom) {
                changedPixels[y * fixture.width + x] = if ((x / 40 + y / 40) % 2 == 0) {
                    rgb(12, 12, 12)
                } else {
                    rgb(32, 32, 32)
                }
            }
        }
        val changedBitmap = Bitmap.createBitmap(
            changedPixels, fixture.width, fixture.height, Bitmap.Config.ARGB_8888
        )
        val changedProposal = ForegroundSurfaceProposalGenerator().propose(
            ProposalContext(
                sessionId = "fixture-background-changed",
                layoutRevision = 0,
                bitmap = changedBitmap,
                globalOcrSpans = emptyList(),
                hybridRegions = emptyList(),
                heuristicDetection = null
            )
        ).single()
        assertTrue(
            "background changes must not move ownership: ${changedProposal.bounds}",
            proposal.bounds.iou(changedProposal.bounds) >= 0.95
        )
    }
    @Test
    fun `pixel only detector finds centered foreground surface over dimmed scene`() {
        val width = 300
        val height = 500
        val pixels = IntArray(width * height) { rgb(20, 20, 20) }
        for (y in 100 until 350) for (x in 60 until 240) {
            pixels[y * width + x] = rgb(230, 230, 230)
        }

        val result = ForegroundSurfaceBoundaryDetector.detect(pixels, width, height)

        assertNotNull(result)
        val bounds = result!!.bounds
        assertTrue(kotlin.math.abs(bounds.left - 60) <= 3)
        assertTrue(kotlin.math.abs(bounds.right - 240) <= 3)
        assertTrue(kotlin.math.abs(bounds.top - 100) <= 3)
        assertTrue(kotlin.math.abs(bounds.bottom - 350) <= 3)
    }

    @Test
    fun `foreground halo proof is stable across image scale`() {
        fun detect(width: Int, height: Int): NormalizedBounds {
            val pixels = IntArray(width * height) { rgb(20, 20, 20) }
            for (y in height / 5 until height * 7 / 10) {
                for (x in width / 5 until width * 4 / 5) {
                    pixels[y * width + x] = rgb(230, 230, 230)
                }
            }
            return requireNotNull(ForegroundSurfaceBoundaryDetector.detect(pixels, width, height))
                .bounds.normalized(width, height)
        }

        val small = detect(300, 500)
        val large = detect(600, 1000)
        assertTrue(kotlin.math.abs(small.left - large.left) < 0.02)
        assertTrue(kotlin.math.abs(small.top - large.top) < 0.02)
        assertTrue(kotlin.math.abs(small.right - large.right) < 0.02)
        assertTrue(kotlin.math.abs(small.bottom - large.bottom) < 0.02)
    }

    @Test
    fun `flat image produces no foreground surface`() {
        val pixels = IntArray(300 * 500) { rgb(128, 128, 128) }
        assertTrue(ForegroundSurfaceBoundaryDetector.detect(pixels, 300, 500) == null)
    }

    @Test
    fun `thin scale normalized halo tiles are sampled safely`() {
        val width = 48
        val height = 60
        val pixels = IntArray(width * height) { rgb(20, 20, 20) }
        for (y in 12 until 45) for (x in 12 until 36) {
            pixels[y * width + x] = rgb(230, 230, 230)
        }

        val result = ForegroundSurfaceBoundaryDetector.detect(pixels, width, height)

        assertNotNull(result)
        assertTrue(result!!.bounds.left in 10..14)
        assertTrue(result.bounds.right in 34..38)
    }

    @Test
    fun `bright viewport footer without a complete local halo is not a modal`() {
        val width = 540
        val height = 1200
        val pixels = IntArray(width * height) { rgb(30, 30, 30) }
        for (y in 950 until height) for (x in 34 until 500) {
            pixels[y * width + x] = rgb(245, 245, 245)
        }

        assertTrue(ForegroundSurfaceBoundaryDetector.detect(pixels, width, height) == null)
    }

    @Test
    fun `changing background content does not move foreground ownership`() {
        val width = 300
        val height = 500
        fun scene(background: (Int, Int) -> Int): IntArray = IntArray(width * height) { index ->
            val x = index % width
            val y = index / width
            if (x in 60 until 240 && y in 100 until 350) rgb(230, 230, 230) else background(x, y)
        }
        val plain = ForegroundSurfaceBoundaryDetector.detect(
            scene { _, _ -> rgb(20, 20, 20) }, width, height
        )
        val changed = ForegroundSurfaceBoundaryDetector.detect(
            scene { x, y -> if ((x / 20 + y / 20) % 2 == 0) rgb(10, 10, 10) else rgb(35, 35, 35) },
            width,
            height
        )

        assertNotNull(plain)
        assertNotNull(changed)
        assertTrue(plain!!.bounds.iou(changed!!.bounds) > 0.95)
    }

    private fun rgb(red: Int, green: Int, blue: Int): Int =
        (0xff shl 24) or (red shl 16) or (green shl 8) or blue

    private fun resourceBytes(path: String): ByteArray = requireNotNull(
        javaClass.classLoader?.getResourceAsStream(path)
    ) { "Missing tracked fixture resource: $path" }.use { it.readBytes() }
}
