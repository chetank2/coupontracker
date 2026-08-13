package com.example.coupontracker.data.processing

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CandidateSourceArtifactStoreTest {
    @Test
    fun `staged source survives caller removal and duplicate bytes reuse artifact`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val source = File(context.cacheDir, "temporary-provider-image.png")
        val bitmap = Bitmap.createBitmap(17, 23, Bitmap.Config.ARGB_8888)
        FileOutputStream(source).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        val store = CandidateSourceArtifactStore(context)

        val first = store.stage("source-session", Uri.fromFile(source), importTime = 123L)
        val second = store.stage("source-session", Uri.fromFile(source), importTime = 456L)
        val otherSession = store.stage("other-session", Uri.fromFile(source), importTime = 456L)
        assertEquals(first.originalUri, second.originalUri)
        assertEquals(first.normalizedUri, second.normalizedUri)
        assertTrue(first.originalUri != otherSession.originalUri)
        assertEquals(first.contentHash, second.contentHash)
        assertEquals(17, first.width)
        assertEquals(23, first.height)

        assertTrue(source.delete())
        assertTrue(store.isValid(first))
        store.release("source-session")
        assertTrue(store.isValid(otherSession))
        val durable = File(requireNotNull(Uri.parse(first.normalizedUri).path))
        assertTrue(!durable.exists())
        val otherDurable = File(requireNotNull(Uri.parse(otherSession.normalizedUri).path))
        assertTrue(otherDurable.parentFile?.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
    }
}
