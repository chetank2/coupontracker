package com.example.coupontracker.data.processing

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.data.local.CouponProcessingCandidate
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CandidateCropArtifactReconcilerTest {
    private lateinit var context: Context
    private lateinit var database: CouponDatabase
    private val sessionId = "orphan-reconcile"

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, CouponDatabase::class.java)
            .allowMainThreadQueries().build()
    }

    @After fun tearDown() {
        database.close()
        File(context.filesDir, "candidate_crops/$sessionId").deleteRecursively()
        File(context.filesDir, "candidate_crops/other-session").deleteRecursively()
    }

    @Test fun `reconciliation deletes only old unreferenced files inside exact revision`() = runTest {
        val now = System.currentTimeMillis()
        val root = CandidateCropArtifactReconciler.revisionRoot(context.filesDir, sessionId, 4)
            .apply { mkdirs() }
        val referenced = File(root, "referenced-owner.jpg").apply { writeText("kept") }
        val processDeathOrphan = File(root, "orphan-owner.jpg").apply {
            writeText("abandoned-before-db")
            setLastModified(now - 10_000)
        }
        val insideGrace = File(root, "young-owner.jpg").apply { writeText("young") }
        val otherRevision = CandidateCropArtifactReconciler.revisionRoot(
            context.filesDir, sessionId, 5
        ).apply { mkdirs() }.resolve("other-revision-owner.jpg").apply {
            writeText("other")
            setLastModified(now - 10_000)
        }
        val otherSession = CandidateCropArtifactReconciler.revisionRoot(
            context.filesDir, "other-session", 4
        ).apply { mkdirs() }.resolve("other-session-owner.jpg").apply {
            writeText("other")
            setLastModified(now - 10_000)
        }
        database.couponProcessingCandidateDao().insertAll(
            listOf(
                CouponProcessingCandidate(
                    sessionId,
                    "referenced",
                    "SELECTED",
                    cropArtifactUri = Uri.fromFile(referenced).toString(),
                    layoutRevision = 4
                )
            )
        )

        val deleted = CandidateCropArtifactReconciler(
            context,
            database.couponProcessingCandidateDao()
        ).reconcile(sessionId, 4, now = now, graceMs = 5_000)

        assertEquals(1, deleted)
        assertFalse(processDeathOrphan.exists())
        assertTrue(referenced.exists())
        assertTrue(insideGrace.exists())
        assertTrue(otherRevision.exists())
        assertTrue(otherSession.exists())
    }
}
