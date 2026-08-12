package com.example.coupontracker.extraction.regression

import java.io.File
import java.security.MessageDigest
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateRegressionManifestTest {

    private val assets = File("src/androidTest/assets")
    private val manifestFile = File(assets, "candidate_regression_manifest.json")

    @Test
    fun `registered candidate fixtures exist match hashes and are not placeholders`() {
        val manifest = JSONObject(manifestFile.readText())
        assertEquals(1, manifest.getInt("schemaVersion"))
        val fixtures = manifest.getJSONArray("fixtures")
        assertTrue("Candidate regression manifest must not be empty", fixtures.length() > 0)

        for (index in 0 until fixtures.length()) {
            val fixture = fixtures.getJSONObject(index)
            val id = fixture.getString("id")
            val imageFile = File(assets, fixture.getString("image"))
            assertTrue("Registered candidate fixture is missing: $id:${imageFile.path}", imageFile.isFile)
            val bytes = imageFile.readBytes()
            val hash = MessageDigest.getInstance("SHA-256")
                .digest(bytes)
                .joinToString("") { "%02x".format(it) }
            assertEquals("Fixture hash drift for $id", fixture.getString("sha256"), hash)
            assertTrue("Registered candidate fixture is too small to be evidence: $id", bytes.size >= MIN_FIXTURE_BYTES)
            assertTrue("Registered candidate fixture is not PNG: $id", bytes.take(8).toByteArray().contentEquals(PNG_SIGNATURE))
            assertEquals("Fixture width drift for $id", fixture.getInt("width"), pngDimension(bytes, 16))
            assertEquals("Fixture height drift for $id", fixture.getInt("height"), pngDimension(bytes, 20))
            assertFalse("Known blank placeholder hash must never be registered: $id", hash == BLANK_PLACEHOLDER_SHA256)

            val surfaces = fixture.getJSONArray("expectedSurfaces")
            assertTrue("Fixture must annotate at least one coupon surface: $id", surfaces.length() > 0)
            for (surfaceIndex in 0 until surfaces.length()) {
                val surface = surfaces.getJSONObject(surfaceIndex)
                val bounds = surface.getJSONObject("bounds")
                val left = bounds.getDouble("left")
                val top = bounds.getDouble("top")
                val right = bounds.getDouble("right")
                val bottom = bounds.getDouble("bottom")
                assertTrue("Invalid normalized bounds for $id surface[$surfaceIndex]", left in 0.0..1.0 && top in 0.0..1.0)
                assertTrue("Invalid normalized bounds for $id surface[$surfaceIndex]", right in 0.0..1.0 && bottom in 0.0..1.0)
                assertTrue("Empty normalized bounds for $id surface[$surfaceIndex]", right > left && bottom > top)
                assertTrue("Invalid IoU threshold for $id surface[$surfaceIndex]", surface.getDouble("minimumIoU") in 0.0..1.0)
            }
            assertFalse("Regression fixtures must keep automatic writes closed: $id", fixture.getBoolean("allowCouponCommit"))
        }
    }

    @Test
    fun `legacy blank multi coupon placeholder is not registered as evidence`() {
        val placeholder = File(assets, "multi_coupon_fixture.png")
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(placeholder.readBytes())
            .joinToString("") { "%02x".format(it) }
        assertEquals("Audit assumption changed; inspect the recovered fixture", BLANK_PLACEHOLDER_SHA256, hash)
        val registered = JSONObject(manifestFile.readText()).getJSONArray("fixtures")
        val registeredPaths = (0 until registered.length())
            .map { registered.getJSONObject(it).getString("image") }
        assertFalse("Blank placeholder must never be registered", "multi_coupon_fixture.png" in registeredPaths)
    }

    private fun pngDimension(bytes: ByteArray, offset: Int): Int = ByteBuffer
        .wrap(bytes, offset, Int.SIZE_BYTES)
        .order(ByteOrder.BIG_ENDIAN)
        .int

    private companion object {
        const val MIN_FIXTURE_BYTES = 32_768
        const val BLANK_PLACEHOLDER_SHA256 = "fde2a77191f55921c77096ebbc619fcc431c247d8928736c3638f025f58c4449"
        val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
    }
}
