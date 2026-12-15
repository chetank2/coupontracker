package com.example.coupontracker.domain.usecase

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.coupontracker.data.local.CouponCandidateBoundaryEvidence
import com.example.coupontracker.data.local.CouponCandidateFieldEvidence
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.local.CouponProcessingStageLease
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

internal suspend fun CouponDatabase.seedHybridReview(
    id: String,
    peer: String = "saved",
    pendingSave: Boolean = false,
    variant: String = ""
) {
    val mode = "AUTHORITATIVE_REVIEW_ONLY"
    couponProcessingSessionDao().insert(CouponProcessingSession(
        id, sourceType = "GALLERY", status = "REVIEW_REQUIRED", pipelineVersion = "candidate-v33",
        configuredMode = mode, effectiveMode = mode, rolloutMode = mode,
        lastCompletedStage = if (pendingSave) "CANDIDATE_REVIEW_READY" else "USER_REVIEW",
        totalItems = 1, processedItems = 1, sourceWidth = 100, sourceHeight = 100,
        reviewCandidateCount = if (pendingSave) 2 else 1, persistedCouponCount = if (pendingSave) 0 else 1
    ))
    val saved = CouponProcessingCandidate(
        id, peer, if (pendingSave) "REVIEW_REQUIRED" else "COMMITTED",
        selectedCouponId = if (pendingSave) null else 42L, ownershipSource = "HYBRID_CLOSED_SURFACE",
        regionType = "CARD", completeness = "COMPLETE", cropArtifactUri = "file://crop",
        boundaryValidated = true, ownershipAmbiguous = false, pixelLeft = 10, pixelTop = 10,
        pixelRight = 40, pixelBottom = 40, cropPixelLeft = 10, cropPixelTop = 10,
        cropPixelRight = 40, cropPixelBottom = 40
    )
    val denied = saved.copy(
        candidateId = "denied", status = "REVIEW_REQUIRED", cropArtifactUri = "file://second",
        selectedCouponId = null, rejectionReason = "NO_CROP_IDENTITY",
        bundleValidationDecision = "REVIEW", bundleValidationReason = "NO_CROP_IDENTITY",
        pixelLeft = 50, pixelRight = 80, cropPixelLeft = 50, cropPixelRight = 80
    )
    val candidates = listOfNotNull(
        when (variant) {
            "lone" -> null
            "stale" -> saved.copy(layoutRevision = 1)
            "superseded" -> saved.copy(supersededByCandidateId = "replacement")
            "ambiguous" -> saved.copy(ownershipAmbiguous = true)
            else -> saved
        },
        when (variant) {
            "manual" -> denied.copy(ownershipSource = "USER_CROP")
            "draft" -> denied.copy(rejectionReason = null, bundleValidationReason = null)
            "validated" -> denied.copy(status = "VALIDATED")
            else -> denied
        },
        if (variant in listOf("FAILED", "COMMITTING", "UNKNOWN")) denied.copy(
            candidateId = "unsettled", status = variant
        ) else null
    )
    couponProcessingCandidateDao().insertAll(candidates)
    for (row in candidates) {
        if (variant == "no boundary" && row.candidateId == peer) continue
        couponCandidateBoundaryEvidenceDao().insert(CouponCandidateBoundaryEvidence(
            "$id:${row.candidateId}", id, row.candidateId, row.layoutRevision, "VISUAL_SURFACE",
            row.pixelLeft!! / 100.0, 0.1, row.pixelRight!! / 100.0, 0.4,
            row.pixelLeft!!, 10, row.pixelRight!!, 40, 1.0, "ACCEPTED"
        ))
    }
    val raw = CouponCandidateFieldEvidence(
        "$id:diagnostic", id, "denied", "RAW_CROP_OCR", proposedValue = "artwork",
        source = "OCR", confidence = 1.0, extractionStrategy = "candidate_crop_boundary_validation",
        status = "OBSERVED", reason = "NO_CROP_IDENTITY"
    )
    val accepted = raw.copy(evidenceId = "$id:accepted", status = "ACCEPTED", reason = null)
    couponCandidateFieldEvidenceDao().insertAll(when {
        pendingSave -> listOf(raw, accepted.copy(candidateId = peer, proposedValue = "Store Offer CODE1"))
        variant == "missing" -> emptyList()
        variant == "mixed" -> listOf(raw, accepted)
        variant == "accepted" -> listOf(accepted)
        else -> listOf(raw)
    })
    if (variant == "lease") couponProcessingStageLeaseDao().insert(CouponProcessingStageLease(
        id, id, layoutRevision = 0, stage = "VERIFY", ownerId = "worker", state = "ACTIVE",
        attemptCount = 1, leaseStartedAt = 0L, leaseExpiresAt = Long.MAX_VALUE, updatedAt = 0L
    ))
}

@RunWith(RobolectricTestRunner::class)
class CandidateReviewSettlementTest {
    private lateinit var db: CouponDatabase

    @Before fun setup() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(),
            CouponDatabase::class.java).allowMainThreadQueries().build()
    }

    @After fun close() = db.close()

    @Test fun upgradeSettlesOnceKeepingDiagnosticsAndEvidence() = runBlocking {
        db.seedHybridReview("upgrade")
        val sessions = db.couponProcessingSessionDao()
        val rows = db.couponProcessingCandidateDao().getForSession("upgrade")
        val raw = db.couponCandidateFieldEvidenceDao().getForCandidate("upgrade", "denied")
        val reconcile = ReconcileCompletedHybridReviews(db)
        reconcile()
        val settled = requireNotNull(sessions.getById("upgrade"))
        assertEquals("COMPLETED", settled.status)
        assertTrue(settled.completedAt != null)
        assertEquals(1, settled.persistedCouponCount)
        assertEquals(0, settled.reviewCandidateCount)
        assertTrue(sessions.observeAuthoritativeActionRequiredSessions().first().isEmpty())
        reconcile()
        assertEquals(settled, sessions.getById("upgrade"))
        assertEquals(rows, db.couponProcessingCandidateDao().getForSession("upgrade"))
        assertEquals(raw, db.couponCandidateFieldEvidenceDao().getForCandidate("upgrade", "denied"))
    }

    @Test fun upgradeLeavesUnprovenGraphsAndActiveWorkUntouched() = runBlocking {
        val sessions = db.couponProcessingSessionDao()
        val variants = listOf("lone", "stale", "superseded", "ambiguous", "manual", "draft", "validated",
            "FAILED", "COMMITTING", "UNKNOWN", "no boundary", "missing", "mixed", "accepted", "lease")
        variants.forEach { db.seedHybridReview(it, variant = it) }
        val before = variants.map { sessions.getById(it) }
        ReconcileCompletedHybridReviews(db)()
        assertEquals(before, variants.map { sessions.getById(it) })
    }

    @Test fun currentVersionAlsoSettlesDiagnosticOnlyPeers() = runBlocking {
        db.seedHybridReview("current")
        val sessions = db.couponProcessingSessionDao()
        val current = requireNotNull(sessions.getById("current"))
        sessions.update(current.copy(pipelineVersion = com.example.coupontracker.domain.processing.CANDIDATE_PIPELINE_VERSION))
        ReconcileCompletedHybridReviews(db)()
        assertEquals("COMPLETED", sessions.getById("current")?.status)
    }

    @Test fun onlyCurrentScopedGallerySettlesDiagnosticPeersAfterManualSave() = runBlocking {
        db.seedHybridReview("gallery")
        val sessions = db.couponProcessingSessionDao()
        val gallery = requireNotNull(sessions.getById("gallery")).copy(
            pipelineVersion = com.example.coupontracker.domain.processing.CANDIDATE_PIPELINE_VERSION,
            effectiveMode = "AUTHORITATIVE_SINGLE", rolloutMode = "AUTHORITATIVE_SINGLE"
        )
        for (other in listOf(gallery.copy(totalItems = 2), gallery.copy(sourceType = "BATCH"),
            gallery.copy(configuredMode = "AUTHORITATIVE_SINGLE"), gallery.copy(pipelineVersion = "candidate-v33"))) {
            sessions.update(other)
            ReconcileCompletedHybridReviews(db)()
            assertEquals(other, sessions.getById("gallery"))
        }
        sessions.update(gallery)
        ReconcileCompletedHybridReviews(db)()
        assertEquals("COMPLETED", sessions.getById("gallery")?.status)
    }

    @Test fun upgradeSkipsUnreviewedStaleAndMismatchedSessions() = runBlocking {
        val sessions = db.couponProcessingSessionDao()
        db.seedHybridReview("stale")
        val initial = requireNotNull(sessions.getById("stale"))
        for (row in listOf(initial.copy(lastCompletedStage = "CANDIDATE_REVIEW_READY"),
            initial.copy(pipelineVersion = "legacy"), initial.copy(effectiveMode = "SHADOW"),
            initial.copy(completedAt = 5), initial.copy(failureCode = "FAILED"),
            initial.copy(persistedCouponCount = 2), initial.copy(reviewCandidateCount = 2))) {
            sessions.update(row)
            ReconcileCompletedHybridReviews(db)()
            assertEquals(row, sessions.getById("stale"))
        }
    }
}
