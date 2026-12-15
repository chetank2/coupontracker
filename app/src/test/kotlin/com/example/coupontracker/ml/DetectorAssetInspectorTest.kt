package com.example.coupontracker.ml

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DetectorAssetInspectorTest {
    @Test
    fun `bundled placeholder detector is explicitly unavailable`() {
        val status = DetectorAssetInspector.inspect(ApplicationProvider.getApplicationContext())

        assertEquals(DetectorAssetState.PLACEHOLDER, status.state)
        assertFalse(status.isAvailable)
        assertEquals("MANIFEST_STUB_MODE", status.reasonCode)
    }
}
