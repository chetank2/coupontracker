package com.example.coupontracker.ui.viewmodel

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BatchSelectedImageManagerTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val manager = BatchSelectedImageManager(context)

    @Test
    fun `add images skips duplicates and preserves selection order`() {
        val first = Uri.parse("content://batch/image-1")
        val second = Uri.parse("content://batch/image-2")

        val images = manager.addImages(
            currentImages = emptyList(),
            uris = listOf(first, second, first)
        )

        assertEquals(2, images.size)
        assertEquals(first, images[0].uri)
        assertEquals(second, images[1].uri)
        assertEquals(1, images[0].selectionOrder)
        assertEquals(2, images[1].selectionOrder)
        assertEquals("Image 1", images[0].displayName)
        assertEquals("image/*", images[0].mimeType)
    }

    @Test
    fun `add pdf applies pdf mime type and ignores duplicate uri`() {
        val pdf = Uri.parse("content://batch/offer-packet")

        val images = manager.addPdf(emptyList(), pdf)
        val duplicateResult = manager.addPdf(images, pdf)

        assertEquals(1, images.size)
        assertEquals(pdf, images.single().uri)
        assertEquals("application/pdf", images.single().mimeType)
        assertEquals(1, images.single().selectionOrder)
        assertSame(images, duplicateResult)
    }
}
