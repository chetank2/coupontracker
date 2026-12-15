package com.example.coupontracker.data.processing

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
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

        val canonicalOriginal = File(requireNotNull(Uri.parse(first.originalUri).path)).canonicalFile
        assertEquals(
            Uri.fromFile(canonicalOriginal).toString(),
            store.readableSourceUri("source-session", first.originalUri)
        )
        assertNull(store.readableSourceUri("other-session", first.originalUri))
        assertNull(store.readableSourceUri("source-session", Uri.fromFile(source).toString()))
        assertTrue(store.canAlignCrop(first.normalizedUri, 17, 23))
        assertFalse(store.canAlignCrop(first.normalizedUri, 23, 17))

        assertTrue(source.delete())
        assertTrue(store.isValid(first))
        store.release("source-session")
        assertNull(store.readableSourceUri("source-session", first.originalUri))
        assertTrue(store.isValid(otherSession))
        val durable = File(requireNotNull(Uri.parse(first.normalizedUri).path))
        assertTrue(!durable.exists())
        val otherDurable = File(requireNotNull(Uri.parse(otherSession.normalizedUri).path))
        assertTrue(otherDurable.parentFile?.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
    }

    @Test
    fun `owned cleanup deletes legacy flat source and current session source`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val root = File(context.filesDir, "candidate_sources").apply { mkdirs() }
        val legacyOriginal = File(root, "$SESSION_ID-original").apply { writeText("legacy") }
        val legacyNormalized = File(root, "$SESSION_ID-normalized").apply { writeText("legacy") }
        val currentOriginal = File(root, "$SESSION_ID/original.source")
            .apply { parentFile?.mkdirs(); writeText("current") }
        val currentNormalized = File(root, "$SESSION_ID/normalized.jpg")
            .apply { writeText("current") }

        val deleted = CandidateSourceArtifactStore(context).releaseOwned(
            SESSION_ID,
            listOf(
                Uri.fromFile(legacyOriginal).toString(),
                Uri.fromFile(legacyNormalized).toString(),
                Uri.fromFile(currentOriginal).toString(),
                Uri.fromFile(currentNormalized).toString()
            )
        )

        assertEquals(4, deleted)
        assertFalse(legacyOriginal.exists())
        assertFalse(legacyNormalized.exists())
        assertFalse(currentOriginal.exists())
        assertFalse(currentNormalized.exists())
        assertFalse(currentOriginal.parentFile?.exists() == true)
    }

    @Test
    fun `owned cleanup refuses malformed identity and paths outside exact layouts`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val root = File(context.filesDir, "candidate_sources").apply { mkdirs() }
        val outside = File(context.filesDir, "outside-source").apply { writeText("outside") }
        val sibling = File(root, "$OTHER_SESSION_ID-original").apply { writeText("sibling") }
        val nearMatch = File(root, "$SESSION_ID-original-extra").apply { writeText("near") }
        val nearDirectory = File(root, "$SESSION_ID-other/original.source")
            .apply { parentFile?.mkdirs(); writeText("near-directory") }
        val store = CandidateSourceArtifactStore(context)

        listOf(".", "..", "../unsafe", "safe-session").forEach { invalidId ->
            assertEquals(
                invalidId,
                0,
                store.releaseOwned(invalidId, listOf(Uri.fromFile(sibling).toString()))
            )
        }
        assertEquals(
            0,
            store.releaseOwned(
                SESSION_ID,
                listOf(
                    Uri.fromFile(outside).toString(),
                    Uri.fromFile(sibling).toString(),
                    Uri.fromFile(nearMatch).toString(),
                    Uri.fromFile(nearDirectory).toString(),
                    "content://candidate/source"
                )
            )
        )
        assertTrue(outside.exists())
        assertTrue(sibling.exists())
        assertTrue(nearMatch.exists())
        assertTrue(nearDirectory.exists())

        outside.delete()
        sibling.delete()
        nearMatch.delete()
        nearDirectory.delete()
        nearDirectory.parentFile?.delete()
    }

    @Test
    fun `owned cleanup refuses canonical session directory symlink escape where supported`() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val root = File(context.filesDir, "candidate_sources").apply { mkdirs() }
            val outsideDirectory = File(context.filesDir, "outside-source-directory")
                .apply { mkdirs() }
            val outside = File(outsideDirectory, "original.source").apply { writeText("outside") }
            val link = File(root, SESSION_ID)
            link.delete()
            val symlinkCreated = runCatching {
                Files.createSymbolicLink(link.toPath(), outsideDirectory.toPath())
            }.isSuccess
            if (!symlinkCreated) {
                outside.delete()
                outsideDirectory.delete()
            }
            assumeTrue("Symbolic links are unavailable", symlinkCreated)

            val deleted = CandidateSourceArtifactStore(context).releaseOwned(
                SESSION_ID,
                listOf(Uri.fromFile(link.resolve("original.source")).toString())
            )

            assertEquals(0, deleted)
            assertTrue(outside.exists())
            link.delete()
            outside.delete()
            outsideDirectory.delete()
        }

    private companion object {
        const val SESSION_ID = "11111111-1111-4111-8111-111111111111"
        const val OTHER_SESSION_ID = "22222222-2222-4222-8222-222222222222"
    }
}
