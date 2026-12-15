package com.example.coupontracker.llm.gemma

import org.junit.Assert.assertEquals
import org.junit.Test

class GemmaVisionArtifactStoreTest {
    @Test
    fun `target size preserves image when already bounded`() {
        assertEquals(320 to 240, GemmaVisionArtifactStore.targetSize(320, 240, 512))
    }

    @Test
    fun `target size preserves aspect ratio and bounds longest edge`() {
        assertEquals(256 to 512, GemmaVisionArtifactStore.targetSize(1000, 2000, 512))
        assertEquals(512 to 256, GemmaVisionArtifactStore.targetSize(2000, 1000, 512))
    }
}
