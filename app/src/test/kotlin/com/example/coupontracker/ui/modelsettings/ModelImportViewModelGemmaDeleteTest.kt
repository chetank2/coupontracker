package com.example.coupontracker.ui.modelsettings

import com.example.coupontracker.model.ModelManifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelImportViewModelGemmaDeleteTest {
    private val manifest = ModelManifest("Gemma", "v1", "android", "task", files = emptyList())

    @Test fun `failed Gemma delete preserves installed UI and exposes retryable error`() {
        val before = ModelImportUiState(
            isGemmaVisionInstalled = true,
            gemmaVisionInfo = manifest,
            gemmaVisionSizeMB = 3100
        )

        val after = before.afterGemmaDelete(false)

        assertTrue(after.isGemmaVisionInstalled)
        assertSame(manifest, after.gemmaVisionInfo)
        assertEquals(3100, after.gemmaVisionSizeMB)
        assertEquals("Gemma Vision deletion was incomplete. Please retry.", after.importError)
    }

    @Test fun `successful Gemma delete clears installed UI`() {
        val after = ModelImportUiState(
            isGemmaVisionInstalled = true,
            gemmaVisionInfo = manifest,
            gemmaVisionSizeMB = 3100,
            importError = "old"
        ).afterGemmaDelete(true)

        assertFalse(after.isGemmaVisionInstalled)
        assertEquals(null, after.gemmaVisionInfo)
        assertEquals(0, after.gemmaVisionSizeMB)
        assertEquals(null, after.importError)
    }
}
