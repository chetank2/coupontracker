package com.example.coupontracker.domain.usecase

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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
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
        coEvery { store.readableSourceUri("s", "source") } returns "source"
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
        coEvery { store.readableSourceUri("s", "source") } returns null
        assertFalse(areas.confirm(area))
        coEvery { store.readableSourceUri("s", "source") } returns "source"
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
