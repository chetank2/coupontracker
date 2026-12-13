package com.example.coupontracker.worker

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CandidateCropArtifactPathsTest {
    @Test
    fun losslessCropsStayInsideTheRevisionThatOwnsThem() {
        val files = createTempDir(prefix = "lossless-owner-")
        val path = CandidateCropArtifactPaths.ownerFile(files, "session", 9, "c1", "a", lossless = true)
        assertTrue(path.extension == "png")
        assertTrue(CandidateCropArtifactPaths.resolveOwned(files, "session", 9, path.toURI().toString()) == path.canonicalFile)
        assertTrue(CandidateCropArtifactPaths.resolveOwned(files, "session", 8, path.toURI().toString()) == null)
        assertTrue(CandidateCropArtifactPaths.resolveOwned(files, "other", 9, path.toURI().toString()) == null)
    }

    @Test
    fun `losing owner cleanup cannot delete replacement owner crop or outside file`() {
        val filesDir = createTempDir(prefix = "crop-owner-")
        val losing = CandidateCropArtifactPaths.ownerFile(
            filesDir, "session", 2, "candidate", "owner-a"
        ).apply { parentFile?.mkdirs(); writeBytes(byteArrayOf(1)) }
        val replacement = CandidateCropArtifactPaths.ownerFile(
            filesDir, "session", 2, "candidate", "owner-b"
        ).apply { writeBytes(byteArrayOf(2)) }
        val outside = File(filesDir, "outside.jpg").apply { writeBytes(byteArrayOf(3)) }

        assertNotEquals(losing.canonicalPath, replacement.canonicalPath)
        assertTrue(CandidateCropArtifactPaths.deleteIfContained(filesDir, "session", 2, losing.toURI().toString()))
        assertTrue(replacement.isFile)
        assertFalse(CandidateCropArtifactPaths.deleteIfContained(filesDir, "session", 2, outside.toURI().toString()))
        assertTrue(outside.isFile)
    }

    @Test
    fun `resolver rejects cross session cross revision and outside root suffix`() {
        val filesDir = createTempDir(prefix = "crop-scope-")
        val valid = CandidateCropArtifactPaths.ownerFile(
            filesDir, "session", 2, "candidate", "owner-a"
        ).apply { parentFile?.mkdirs(); writeBytes(byteArrayOf(1)) }
        val otherSession = CandidateCropArtifactPaths.ownerFile(
            filesDir, "other", 2, "candidate", "owner-a"
        ).apply { parentFile?.mkdirs(); writeBytes(byteArrayOf(1)) }
        val otherRevision = CandidateCropArtifactPaths.ownerFile(
            filesDir, "session", 3, "candidate", "owner-a"
        ).apply { parentFile?.mkdirs(); writeBytes(byteArrayOf(1)) }
        val outsideSameSuffix = File(
            createTempDir(prefix = "outside-"),
            "candidate_crops/session/r2/candidate-owner-a.jpg"
        ).apply { parentFile?.mkdirs(); writeBytes(byteArrayOf(1)) }

        assertTrue(CandidateCropArtifactPaths.resolveOwned(filesDir, "session", 2, valid.toURI().toString()) != null)
        assertTrue(CandidateCropArtifactPaths.resolveOwned(filesDir, "session", 2, otherSession.toURI().toString()) == null)
        assertTrue(CandidateCropArtifactPaths.resolveOwned(filesDir, "session", 2, otherRevision.toURI().toString()) == null)
        assertTrue(CandidateCropArtifactPaths.resolveOwned(filesDir, "session", 2, outsideSameSuffix.toURI().toString()) == null)
    }
}
