package com.example.coupontracker.extraction.candidate

import android.graphics.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LayoutInferenceArtifactTest {
    @Test
    fun `framed artifact maps only screenshot pixels and excludes both label margins`() {
        val window = PixelBounds(30, 20, 230, 120)
        val transform = LayoutInferenceTransform(1000, 500, 260, 140, window)
        val source = PixelBounds(0, 0, 1000, 500)
        assertEquals(window, transform.sourceToInference(source))
        assertEquals(source, transform.inferenceToSource(window))
        assertEquals(PixelBounds(250, 100, 750, 400),
            transform.normalizedInferenceToSource(NormalizedBounds(0.25, 0.2, 0.75, 0.8)))
        kotlin.test.assertFails { transform.inferenceToSource(window.copy(top = 19)) }
        kotlin.test.assertFails { transform.inferenceToSource(window.copy(right = 231)) }
    }

    @Test
    fun `pre-scale preserves aspect and records actual inference dimensions`() {
        val source = Bitmap.createBitmap(1000, 2000, Bitmap.Config.ARGB_8888)
        val artifact = LayoutInferenceArtifact.create(source, 512)

        assertEquals(256, artifact.bitmap.width)
        assertEquals(512, artifact.bitmap.height)
        assertEquals(1000, artifact.transform.sourceWidth)
        assertEquals(2000, artifact.transform.sourceHeight)
        assertEquals(256, artifact.transform.inferenceWidth)
        assertEquals(512, artifact.transform.inferenceHeight)
        assertEquals(512, artifact.maxImageEdge)

        artifact.close()
        assertTrue(artifact.bitmap.isRecycled)
        assertFalse(source.isRecycled)
        source.recycle()
    }

    @Test
    fun `bounded source remains caller owned when artifact closes`() {
        val source = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888)
        val artifact = LayoutInferenceArtifact.create(source, 512)

        assertTrue(source === artifact.bitmap)
        artifact.close()
        assertFalse(source.isRecycled)
        source.recycle()
    }

    @Test
    fun `normalized inference bounds map through recorded transform to source`() {
        val transform = LayoutInferenceTransform(
            sourceWidth = 1000,
            sourceHeight = 2000,
            inferenceWidth = 256,
            inferenceHeight = 512
        )

        assertEquals(
            PixelBounds(250, 500, 750, 1500),
            transform.normalizedInferenceToSource(NormalizedBounds(0.25, 0.25, 0.75, 0.75))
        )
        assertEquals(
            PixelBounds(64, 128, 192, 384),
            transform.sourceToInference(PixelBounds(250, 500, 750, 1500))
        )
    }
}
