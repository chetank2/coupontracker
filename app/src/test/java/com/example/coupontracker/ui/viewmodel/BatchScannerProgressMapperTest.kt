package com.example.coupontracker.ui.viewmodel

import android.net.Uri
import com.example.coupontracker.extraction.capture.BatchCaptureInput
import com.example.coupontracker.extraction.capture.BatchCaptureItemStatus
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BatchScannerProgressMapperTest {

    @Test
    fun `selected image converts to batch capture input without changing fields`() {
        val image = selectedImage("content://batch/image-1", "receipt.png", "image/png", 2)

        val input = image.toBatchCaptureInput()

        assertEquals(image.uri, input.uri)
        assertEquals("receipt.png", input.displayName)
        assertEquals("image/png", input.mimeType)
    }

    @Test
    fun `capture statuses map back to selected images by uri`() {
        val image = selectedImage("content://batch/image-1", "receipt.png", "image/png", 1)
        val pdf = selectedImage("content://batch/doc-1", "offers.pdf", "application/pdf", 2)
        val selectedByUri = listOf(image, pdf).associateBy { it.uri.toString() }

        val statuses = listOf(
            BatchCaptureItemStatus(
                input = BatchCaptureInput(image.uri, image.displayName, image.mimeType),
                success = true,
                message = null,
                couponsFound = 2
            ),
            BatchCaptureItemStatus(
                input = BatchCaptureInput(pdf.uri, pdf.displayName, pdf.mimeType),
                success = false,
                message = "pdf failed",
                couponsFound = 0
            )
        ).toImageProcessingStatuses(selectedByUri)

        assertEquals(image, statuses[0].image)
        assertEquals(true, statuses[0].success)
        assertEquals(2, statuses[0].couponsFound)
        assertEquals(pdf, statuses[1].image)
        assertEquals(false, statuses[1].success)
        assertEquals("pdf failed", statuses[1].message)
    }

    private fun selectedImage(
        uriValue: String,
        displayName: String,
        mimeType: String,
        selectionOrder: Int
    ): SelectedImage {
        return SelectedImage(
            uri = Uri.parse(uriValue),
            displayName = displayName,
            mimeType = mimeType,
            selectionOrder = selectionOrder
        )
    }
}
