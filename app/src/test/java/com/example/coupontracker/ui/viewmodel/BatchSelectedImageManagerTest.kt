package com.example.coupontracker.ui.viewmodel

import android.content.Context
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import com.example.coupontracker.ui.components.FileChoice
import java.util.concurrent.CancellationException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.robolectric.shadows.ShadowContentResolver
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.coupontracker.domain.processing.SourceType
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

    @Test
    fun `batch item preserves its typed intake source`() {
        val shared = manager.addImages(
            currentImages = emptyList(),
            uris = listOf(Uri.parse("content://share/image")),
            sourceType = SourceType.SHARE_INTENT
        )

        assertEquals(SourceType.SHARE_INTENT, shared.single().sourceType)
        assertEquals(SourceType.BATCH, manager.addPdf(
            emptyList(),
            Uri.parse("content://batch/pdf")
        ).single().sourceType)
    }

    @Test fun mixedMetadataFailuresLeavePreviousSelectionIntactAndAllowFreshSelection() {
        val provider = MetadataProvider()
        ShadowContentResolver.registerProviderInternal("unreadable-batch", provider)
        val first = Uri.parse("content://unreadable-batch/first")
        val next = Uri.parse("content://unreadable-batch/next")
        val denied = Uri.parse("content://unreadable-batch/denied")
        val previous = manager.addImages(emptyList(), listOf(first))
        var selected = previous
        val choice = FileChoice()
        for (failure in listOf(SecurityException("denied"), IllegalArgumentException("invalid"))) {
            provider.failure = failure
            choice.receiveBatch(listOf(next, denied)) { selected = manager.addImages(selected, it) }
            assertTrue(choice.readFailed)
            assertSame(previous, selected)
            provider.failName = true
            choice.receiveBatch(denied) { selected = manager.addPdf(selected, it) }
            assertTrue(choice.readFailed)
            assertSame(previous, selected)
            provider.failName = false
        }
        provider.failure = null
        choice.receiveBatch(listOf(next)) { selected = manager.addImages(selected, it) }
        assertFalse(choice.readFailed)
        assertEquals(listOf(first, next), selected.map { it.uri })
        assertEquals("image/png", selected.last().mimeType)
    }

    @Test fun cancellationDuringDisplayNameLookupIsNotAnAccessFailure() {
        val provider = MetadataProvider().apply {
            failName = true
            failure = CancellationException()
        }
        ShadowContentResolver.registerProviderInternal("cancel-batch", provider)
        val choice = FileChoice()
        try {
            choice.receiveBatch(Uri.parse("content://cancel-batch/denied")) { manager.addPdf(emptyList(), it) }
            fail("Expected cancellation")
        } catch (_: CancellationException) {
            assertFalse(choice.readFailed)
            assertFalse(choice.dismissed)
        }
    }

    private class MetadataProvider : ContentProvider() {
        var failure: RuntimeException? = null
        var failName = false
        override fun onCreate() = true
        override fun getType(uri: Uri): String {
            if (uri.lastPathSegment == "denied") failure?.let { throw it }
            return "image/png"
        }
        override fun query(
            uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?,
        ): Cursor? {
            if (failName && uri.lastPathSegment == "denied") failure?.let { throw it }
            return null
        }
        override fun insert(uri: Uri, values: ContentValues?): Uri? = error("Unexpected write")
        override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = error("Unexpected write")
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) =
            error("Unexpected write")
    }
}
