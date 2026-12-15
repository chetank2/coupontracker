package com.example.coupontracker.domain.usecase

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.coupontracker.data.local.CouponCandidateBoundaryEvidence
import com.example.coupontracker.data.local.CouponCandidateFieldEvidence
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.local.CouponProcessingStageLease
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.processing.CandidateSourceArtifactStore
import com.example.coupontracker.domain.processing.CANDIDATE_PIPELINE_VERSION
import io.mockk.coEvery
import io.mockk.mockk
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class UnresolvedGalleryAreaTest {
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), CouponDatabase::class.java)
        .allowMainThreadQueries().build()
    private val candidates = db.couponProcessingCandidateDao()
    private val sessions = db.couponProcessingSessionDao()
    private val store = mockk<CandidateSourceArtifactStore>()
    private val areas = UnresolvedGalleryArea(db, store, ResolveCandidateReviewUseCase(
        db, sessions, candidates, db.couponCandidateFieldEvidenceDao(), db.couponCandidateBoundaryEvidenceDao(), mockk()
    ))
    private val mode = "AUTHORITATIVE_REVIEW_ONLY"
    private val session = CouponProcessingSession(
        "s", sourceType = "GALLERY", status = "REVIEW_REQUIRED", configuredMode = mode,
        effectiveMode = mode, rolloutMode = mode, pipelineVersion = CANDIDATE_PIPELINE_VERSION,
        sourceUri = "source", originalSourceUri = "original", normalizedSourceUri = "source",
        sourceWidth = 100, sourceHeight = 300, sourceContentHash = "hash", sourceOrientation = 0,
        captureTimestamp = 100, totalItems = 1, processedItems = 1, detectedCandidateCount = 2,
        persistedCouponCount = 1, readyCandidateCount = 1, reviewCandidateCount = 1, lastCompletedStage = "USER_REVIEW"
    )
    private val panel = CouponProcessingCandidate(
        "s", "panel", "REVIEW_REQUIRED", "CARD", "COMPLETE", pixelLeft = 10, pixelTop = 20,
        pixelRight = 90, pixelBottom = 95, ownershipSource = "FUSED", rejectionReason = "BOUNDARY_OR_OWNERSHIP_AMBIGUOUS"
    )
    private val saved = panel.copy(
        candidateId = "ticket", status = "COMMITTED", pixelTop = 110, pixelBottom = 190,
        cropArtifactUri = "crop", cropPixelLeft = 5, cropPixelRight = 95, cropPixelTop = 100, cropPixelBottom = 200,
        ownershipAmbiguous = false, boundaryValidated = true, selectedCouponId = 42, rejectionReason = null
    )

    @Before fun seed() = runBlocking {
        coEvery { store.matchesReviewSource("s", any()) } returns true
        coEvery { store.canAlignCrop("source", 100, 300) } returns true
        coEvery { store.isValid(any()) } returns true
        db.couponDao().insertCoupon(Coupon(42, "Edited store", "Edited offer", redeemCode = null, imageUri = "crop", isPriority = true))
        sessions.insert(session)
        candidates.insertAll(listOf(panel, saved))
        for (row in listOf(panel, saved)) {
            db.couponCandidateBoundaryEvidenceDao().insert(CouponCandidateBoundaryEvidence(
                row.candidateId, "s", row.candidateId, 0, "VISUAL_SURFACE", 0.1, 0.1, 0.9, 0.9,
                10, row.pixelTop!!, 90, row.pixelBottom!!, 0.9, if (row == panel) "OBSERVED" else "ACCEPTED"
            ))
        }
    }

    @After fun close() = db.close()

    @Test fun directRootKeepsConfirmedSource() = runBlocking { exerciseSource(alias = false) }

    @Test fun aliasedFilesRootKeepsConfirmedSource() = runBlocking { exerciseSource(alias = true) }

    private suspend fun exerciseSource(alias: Boolean) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val root = Files.createTempDirectory(context.cacheDir.toPath(), "area").toFile().canonicalFile
        val direct = root.resolve("files").apply { check(mkdir()) }
        val files = if (alias) Files.createSymbolicLink(root.resolve("alias").toPath(), direct.toPath()).toFile() else direct
        val sourceStore = CandidateSourceArtifactStore(object : ContextWrapper(context) {
            override fun getFilesDir(): File = files
        })
        val fixture = System.getenv("CT_REMAINING_AREA_FIXTURE")?.let { JSONObject(File(it).readText()) }
        val image = if (fixture != null) File(fixture.getString("file")) else root.resolve("test.png").apply {
            val bitmap = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
            outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
        }
        val id = "remaining"
        val staged = sourceStore.stage(id, Uri.fromFile(image), 123L)
        if (fixture != null) check(staged.contentHash == fixture.getString("digest"))
        assertEquals(1080, staged.width)
        assertEquals(2400, staged.height)
        val readable = requireNotNull(sourceStore.readableSourceUri(id, staged.normalizedUri))
        assertEquals(alias, readable != staged.normalizedUri)
        assertEquals(File(requireNotNull(Uri.parse(staged.normalizedUri).path)).canonicalFile,
            File(requireNotNull(Uri.parse(readable).path)))
        assertTrue(sourceStore.canAlignCrop(staged.normalizedUri, staged.width, staged.height))
        assertTrue(sourceStore.isValid(staged))

        fun box(key: String, fallback: List<Int>): List<Int> =
            fixture?.getJSONArray(key)?.let { bounds -> List(4) { bounds.getInt(it) } } ?: fallback
        val upper = box("panel", listOf(180, 300, 900, 1260))
        val lower = box("owned", listOf(170, 1320, 900, 1810))
        val padded = box("crop", listOf(162, 1312, 908, 1818))
        val current = session.copy(
            sessionId = id, sourceUri = staged.normalizedUri, normalizedSourceUri = staged.normalizedUri,
            originalSourceUri = staged.originalUri, sourceWidth = staged.width, sourceHeight = staged.height,
            sourceContentHash = staged.contentHash, sourceOrientation = staged.orientationDegrees,
            captureTimestamp = staged.captureTimestamp, timestampSource = staged.timestampSource,
            timestampConfidence = staged.timestampConfidence
        )
        val edited = Coupon(43, "Corrected store", "Edited", redeemCode = null, imageUri = "owned", isPriority = true)
        db.couponDao().insertCoupon(edited)
        sessions.insert(current)
        val pending = panel.copy(sessionId = id, pixelLeft = upper[0], pixelTop = upper[1],
            pixelRight = upper[2], pixelBottom = upper[3])
        val committed = saved.copy(sessionId = id, selectedCouponId = edited.id, cropArtifactUri = edited.imageUri,
            pixelLeft = lower[0], pixelTop = lower[1], pixelRight = lower[2], pixelBottom = lower[3],
            cropPixelLeft = padded[0], cropPixelTop = padded[1], cropPixelRight = padded[2], cropPixelBottom = padded[3])
        candidates.insertAll(listOf(pending, committed))
        for (row in listOf(pending, committed)) {
            db.couponCandidateBoundaryEvidenceDao().insert(CouponCandidateBoundaryEvidence(
                "$id-${row.candidateId}", id, row.candidateId, 0, "VISUAL_SURFACE",
                row.pixelLeft!! / 1080.0, row.pixelTop!! / 2400.0, row.pixelRight!! / 1080.0, row.pixelBottom!! / 2400.0,
                row.pixelLeft!!, row.pixelTop!!, row.pixelRight!!, row.pixelBottom!!, 0.9,
                if (row == pending) "OBSERVED" else "ACCEPTED"
            ))
        }
        val useCase = UnresolvedGalleryArea(db, sourceStore, ResolveCandidateReviewUseCase(
            db, sessions, candidates, db.couponCandidateFieldEvidenceDao(), db.couponCandidateBoundaryEvidenceDao(), mockk()
        ))
        val displayed = checkNotNull(useCase.find(id, 0)) { "Valid aligned source hidden (alias=$alias)" }
        assertEquals(staged, displayed.source)
        sessions.update(current.copy(sourceContentHash = "wrong"))
        assertNull(useCase.find(id, 0))
        sessions.update(current.copy(sourceWidth = staged.width - 1))
        assertNull(useCase.find(id, 0))
        sessions.update(current.copy(sourceUri = readable, originalSourceUri = readable, normalizedSourceUri = readable))
        assertEquals(readable, useCase.find(id, 0)?.source?.normalizedUri)
        if (alias) assertFalse(useCase.confirm(displayed))
        sessions.update(current)
        assertTrue(useCase.confirm(displayed))
        assertFalse(useCase.confirm(displayed))
        assertEquals("USER_REJECTED", candidates.get(id, pending.candidateId)?.rejectionReason)
        assertEquals("COMPLETED", sessions.getById(id)?.status)
        assertEquals(committed, candidates.get(id, committed.candidateId))
        assertEquals(edited, db.couponDao().getCouponById(edited.id))
    }

    @Test fun privateRootIdentityRejectsTraversalSwapsAndLinksBelowFilesDir() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val root = Files.createTempDirectory(context.cacheDir.toPath(), "source").toFile().canonicalFile
        val sourceStore = CandidateSourceArtifactStore(object : ContextWrapper(context) {
            override fun getFilesDir(): File = root
        })
        val image = root.resolve("test.png")
        val bitmap = Bitmap.createBitmap(30, 50, Bitmap.Config.ARGB_8888)
        image.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
        val staged = sourceStore.stage("target", Uri.fromFile(image), 123L)
        val foreign = sourceStore.stage("foreign", Uri.fromFile(image), 123L)
        val original = File(requireNotNull(Uri.parse(staged.originalUri).path))
        val normalized = original.resolveSibling("normalized.jpg")
        original.copyTo(normalized)
        val alternate = Uri.fromFile(normalized).toString()
        for (uri in listOf(
            foreign.originalUri, alternate, staged.originalUri + "?source=1", staged.originalUri + "#part",
            staged.originalUri.replace("/target/", "/foreign/../target/"),
            staged.originalUri.replace("file:", "content:")
        )) {
            assertFalse(sourceStore.matchesReviewSource("target", staged.copy(originalUri = uri)))
            assertFalse(sourceStore.matchesReviewSource("target", staged.copy(normalizedUri = uri)))
        }
        val rotated = staged.copy(orientationDegrees = 90, normalizedUri = alternate)
        assertTrue(sourceStore.matchesReviewSource("target", rotated))
        assertFalse(sourceStore.matchesReviewSource("target", rotated.copy(originalUri = alternate,
            normalizedUri = staged.originalUri)))
        val linkedSession = original.parentFile!!.resolveSibling("linked")
        Files.createSymbolicLink(linkedSession.toPath(), original.parentFile!!.toPath())
        val linked = Uri.fromFile(linkedSession.resolve(original.name)).toString()
        assertFalse(sourceStore.matchesReviewSource("linked", staged.copy(originalUri = linked, normalizedUri = linked)))
        check(normalized.delete())
        Files.createSymbolicLink(normalized.toPath(), original.toPath())
        assertFalse(sourceStore.matchesReviewSource("target", rotated))
    }

    @Test fun previewDoesNothingAndOnlyCurrentConfirmationSettlesOnce() = runBlocking {
        val before = db.couponDao().getCouponById(42)
        val area = requireNotNull(areas.find("s", 0))
        assertEquals(panel, candidates.get("s", "panel"))
        assertEquals(session, sessions.getById("s"))
        assertTrue(areas.confirm(area))
        assertFalse(areas.confirm(area))
        assertNull(areas.find("s", 0))
        assertEquals("USER_REJECTED", candidates.get("s", "panel")?.rejectionReason)
        assertEquals("COMPLETED", sessions.getById("s")?.status)
        assertEquals(saved, candidates.get("s", "ticket"))
        assertEquals(before, db.couponDao().getCouponById(42))
    }

    @Test fun refusesStaleSourceRevisionGeometryAndLiveWork() = runBlocking {
        val area = requireNotNull(areas.find("s", 0))
        for (changed in listOf(
            session.copy(sourceType = "CAMERA"), session.copy(sourceContentHash = "changed"),
            session.copy(layoutRevision = 1), session.copy(reviewCandidateCount = 2),
            session.copy(readyCandidateCount = 0), session.copy(effectiveMode = "SHADOW")
        )) {
            sessions.update(changed)
            assertFalse(areas.confirm(area))
        }
        sessions.update(session)
        assertFalse(areas.confirm(area.copy(bounds = area.bounds.copy(top = 19))))
        db.couponProcessingStageLeaseDao().insert(CouponProcessingStageLease(
            "busy", "s", null, 0, "VERIFY", "worker", "ACTIVE", 1, 0, Long.MAX_VALUE, updatedAt = 1
        ))
        assertFalse(areas.confirm(area))
        assertEquals(panel, candidates.get("s", "panel"))
    }

    @Test fun rejectsExtraPeersAndOverlapIncludingOnlyPadding() = runBlocking {
        val area = requireNotNull(areas.find("s", 0))
        for (invalid in listOf(saved.copy(cropPixelTop = 94), saved.copy(ownershipAmbiguous = true),
            saved.copy(boundaryValidated = false), saved.copy(cropArtifactUri = "foreign"))) {
            candidates.update(invalid)
            assertNull(areas.find("s", 0))
        }
        candidates.update(saved)
        for (invalid in listOf(panel.copy(regionType = "MODAL"), panel.copy(boundaryValidated = true),
            panel.copy(repeatedSectionCount = 2), panel.copy(rejectionReason = "PEER_BOUNDARY_OVERLAP"),
            panel.copy(completeness = "PARTIAL"), panel.copy(cropPixelTop = 1), panel.copy(autoSaveEligible = true),
            panel.copy(cropArtifactUri = "other"), panel.copy(ownershipAmbiguous = false), panel.copy(pixelTop = -1))) {
            candidates.update(invalid)
            assertFalse(areas.confirm(area))
        }
        candidates.update(panel)
        candidates.insertAll(listOf(panel.copy(candidateId = "grid-sibling")))
        assertFalse(areas.confirm(area))
    }

    @Test fun cancellationAndConflictingBoundaryCannotReject() = runBlocking {
        val area = requireNotNull(areas.find("s", 0))
        coEvery { store.isValid(any()) } throws CancellationException("preview cancelled")
        val failure = runCatching { areas.confirm(area) }.exceptionOrNull()
        assertTrue(failure is CancellationException)
        coEvery { store.isValid(any()) } returns true
        db.couponCandidateBoundaryEvidenceDao().insert(CouponCandidateBoundaryEvidence(
            "conflict", "s", "panel", 0, "OTHER", 0.1, 0.1, 0.9, 0.9,
            10, 20, 90, 95, 0.9, "ACCEPTED"
        ))
        assertFalse(areas.confirm(area))
        assertEquals(panel, candidates.get("s", "panel"))
        assertEquals(session, sessions.getById("s"))
    }

    @Test fun refusesMissingOrMisalignedSourceAndUnexpectedFieldEvidence() = runBlocking {
        val area = requireNotNull(areas.find("s", 0))
        coEvery { store.matchesReviewSource("s", any()) } returns false
        assertFalse(areas.confirm(area))
        coEvery { store.matchesReviewSource("s", any()) } returns true
        coEvery { store.canAlignCrop("source", 100, 300) } returns false
        assertFalse(areas.confirm(area))
        coEvery { store.canAlignCrop("source", 100, 300) } returns true
        db.couponCandidateFieldEvidenceDao().insertAll(listOf(CouponCandidateFieldEvidence(
            "field", "s", "panel", "STORE", source = "OCR", confidence = 0.8,
            extractionStrategy = "OCR", status = "OBSERVED"
        )))
        assertFalse(areas.confirm(area))
        assertEquals(panel, candidates.get("s", "panel"))
    }
}
