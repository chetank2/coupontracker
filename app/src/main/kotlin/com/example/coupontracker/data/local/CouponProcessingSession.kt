package com.example.coupontracker.data.local

import com.example.coupontracker.domain.processing.GalleryAutoSavePolicy
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Embedded
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * Durable lifecycle record for one coupon-processing request.
 *
 * Control state is stored in typed columns. [metadataJson] is diagnostic only
 * and must never authorize extraction or persistence.
 */
@Entity(
    tableName = "coupon_processing_sessions",
    indices = [
        Index(value = ["status"]),
        Index(value = ["updatedAt"], orders = [Index.Order.DESC]),
        Index(value = ["sourceUri"]),
        Index(value = ["intakeItemKey"], unique = true)
    ]
)
data class CouponProcessingSession(
    @androidx.room.PrimaryKey
    val sessionId: String,
    val sourceUri: String? = null,
    val originalSourceUri: String? = null,
    val normalizedSourceUri: String? = null,
    val intakeItemKey: String? = null,
    val sourceType: String,
    val status: String,
    val pipelineVersion: String = "candidate-v1",
    val configuredMode: String = "OFF",
    val effectiveMode: String = "OFF",
    val modeDowngradeReason: String? = null,
    val rolloutMode: String = "OFF",
    val sourceWidth: Int? = null,
    val sourceHeight: Int? = null,
    val sourceOrientation: Int? = null,
    val sourceContentHash: String? = null,
    val captureTimestamp: Long? = null,
    val timestampSource: String = "IMPORT_TIME_LOW",
    val timestampConfidence: Double = 0.0,
    val totalItems: Int = 0,
    val processedItems: Int = 0,
    val persistedCouponCount: Int = 0,
    val detectedCandidateCount: Int = 0,
    val readyCandidateCount: Int = 0,
    val reviewCandidateCount: Int = 0,
    val partialCandidateCount: Int = 0,
    val rejectedCandidateCount: Int = 0,
    val lastCompletedStage: String = "ACCEPTED",
    val failureCode: String? = null,
    val failureReason: String? = null,
    val homeDismissedAt: Long? = null,
    val layoutRevision: Int = 0,
    val metadataJson: String = "{}",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null
)

@Entity(
    tableName = "coupon_processing_candidates",
    primaryKeys = ["sessionId", "candidateId"],
    indices = [
        Index(value = ["sessionId"]),
        Index(value = ["status"]),
        Index(value = ["selectedCouponId"]),
        Index(value = ["sessionId", "status"]),
        Index(value = ["idempotencyKey"])
    ]
)
data class CouponProcessingCandidate(
    val sessionId: String,
    val candidateId: String,
    val status: String,
    val regionType: String = "FULL_IMAGE_SENTINEL",
    val completeness: String = "OCCLUDED",
    val normalizedLeft: Double? = null,
    val normalizedTop: Double? = null,
    val normalizedRight: Double? = null,
    val normalizedBottom: Double? = null,
    val pixelLeft: Int? = null,
    val pixelTop: Int? = null,
    val pixelRight: Int? = null,
    val pixelBottom: Int? = null,
    val foregroundRank: Int = 0,
    val boundaryConfidence: Double = 0.0,
    val ownershipSource: String = "NONE",
    val ownershipConfidence: Double = 0.0,
    val ownershipAmbiguous: Boolean = true,
    val boundaryValidated: Boolean = false,
    val cropArtifactUri: String? = null,
    val cropPixelLeft: Int? = null,
    val cropPixelTop: Int? = null,
    val cropPixelRight: Int? = null,
    val cropPixelBottom: Int? = null,
    val autoSaveEligible: Boolean = false,
    val rejectionReason: String? = null,
    val bundleValidationDecision: String = "PENDING",
    val bundleValidationReason: String? = null,
    val bundleValidationVersion: String? = null,
    val repeatedSectionCount: Int = 0,
    val idempotencyKey: String? = null,
    val normalizedBoundsJson: String = "{}",
    val ownershipProofJson: String = "{}",
    val cropOcrText: String? = null,
    val selectedCouponId: Long? = null,
    val layoutRevision: Int = 0,
    val parentCandidateId: String? = null,
    val supersededByCandidateId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "coupon_candidate_boundary_evidence",
    indices = [
        Index(value = ["sessionId", "candidateId"]),
        Index(value = ["sessionId", "layoutRevision"])
    ]
)
data class CouponCandidateBoundaryEvidence(
    @androidx.room.PrimaryKey val evidenceId: String,
    val sessionId: String,
    val candidateId: String,
    val layoutRevision: Int,
    val source: String,
    val normalizedLeft: Double,
    val normalizedTop: Double,
    val normalizedRight: Double,
    val normalizedBottom: Double,
    val pixelLeft: Int,
    val pixelTop: Int,
    val pixelRight: Int,
    val pixelBottom: Int,
    val confidence: Double,
    val status: String,
    val reason: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

data class CandidateRecoveryItem(
    @Embedded val candidate: CouponProcessingCandidate,
    val sourceUri: String?
)

data class ShadowSessionRetentionRow(
    @Embedded val session: CouponProcessingSession,
    val candidateCount: Int,
    val selectedCouponLinkCount: Int,
    val liveLeaseCount: Int
)

data class ShadowSessionArtifacts(
    val sessionId: String,
    val sourceUris: List<String>,
    val cropUris: List<String>
)

data class ShadowSessionDeletionBatch(
    val sessionIds: List<String>,
    val artifacts: List<ShadowSessionArtifacts>
)

class ShadowRetentionConflictException(message: String) : IllegalStateException(message)

@Entity(
    tableName = "coupon_candidate_field_evidence",
    indices = [
        Index(value = ["sessionId", "candidateId"]),
        Index(value = ["fieldType"]),
        Index(value = ["status"])
    ]
)
data class CouponCandidateFieldEvidence(
    @androidx.room.PrimaryKey
    val evidenceId: String,
    val sessionId: String,
    val candidateId: String,
    val fieldType: String,
    val proposedValue: String? = null,
    val absenceState: String? = null,
    val source: String,
    val ocrSpanIdsJson: String = "[]",
    val cropRelativeBoundsJson: String? = null,
    val confidence: Double,
    val extractionStrategy: String,
    val status: String,
    val reason: String? = null,
    val timestampSource: String? = null,
    val timestampConfidence: Double? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "coupon_processing_global_ocr_spans",
    indices = [Index(value = ["sessionId", "layoutRevision"])]
)
data class CouponProcessingGlobalOcrSpan(
    @androidx.room.PrimaryKey
    val spanId: String,
    val sessionId: String,
    val layoutRevision: Int = 0,
    val text: String,
    val pixelLeft: Int,
    val pixelTop: Int,
    val pixelRight: Int,
    val pixelBottom: Int,
    val confidence: Double,
    val engine: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "coupon_processing_layout_snapshots",
    primaryKeys = ["sessionId", "layoutRevision"],
    indices = [Index(value = ["state"])]
)
data class CouponProcessingLayoutSnapshot(
    val sessionId: String,
    val layoutRevision: Int,
    val state: String,
    val candidateCount: Int,
    val boundaryEvidenceCount: Int,
    val cropArtifactCount: Int,
    val globalOcrSpanCount: Int,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "coupon_candidate_ocr_spans",
    indices = [Index(value = ["sessionId", "candidateId"])]
)
data class CouponCandidateOcrSpan(
    @androidx.room.PrimaryKey
    val spanId: String,
    val sessionId: String,
    val candidateId: String,
    val text: String,
    val cropLeft: Int,
    val cropTop: Int,
    val cropRight: Int,
    val cropBottom: Int,
    val sourceLeft: Int,
    val sourceTop: Int,
    val sourceRight: Int,
    val sourceBottom: Int,
    val confidence: Double,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "coupon_processing_stage_leases",
    primaryKeys = ["scopeKey", "layoutRevision", "stage"],
    indices = [
        Index(value = ["sessionId", "layoutRevision"]),
        Index(value = ["candidateId", "stage"]),
        Index(value = ["state"]),
        Index(value = ["leaseExpiresAt"])
    ]
)
data class CouponProcessingStageLease(
    val scopeKey: String,
    val sessionId: String,
    val candidateId: String? = null,
    val layoutRevision: Int,
    val stage: String,
    val ownerId: String,
    val state: String,
    val attemptCount: Int,
    val leaseStartedAt: Long,
    val leaseExpiresAt: Long,
    val lastOutcome: String? = null,
    val failureCode: String? = null,
    val updatedAt: Long
)

@Entity(
    tableName = "coupon_processing_stage_events",
    indices = [
        Index(value = ["sessionId", "layoutRevision", "stage"]),
        Index(value = ["candidateId", "stage"]),
        Index(value = ["scopeKey", "layoutRevision", "stage", "attempt"], unique = true),
        Index(value = ["completedAt"])
    ]
)
data class CouponProcessingStageEvent(
    @androidx.room.PrimaryKey val eventId: String,
    val scopeKey: String,
    val sessionId: String,
    val candidateId: String? = null,
    val layoutRevision: Int,
    val stage: String,
    val attempt: Int,
    val engineIdentity: String? = null,
    val outcome: String,
    val inputArtifactIdentity: String? = null,
    val startedAt: Long,
    val completedAt: Long? = null,
    val latencyMs: Long? = null,
    val failureCode: String? = null
)

data class CandidateSessionInsertOutcome(
    val session: CouponProcessingSession,
    val inserted: Boolean
)

data class SavedCouponSource(
    val sessionId: String,
    val originalSourceUri: String?,
    val normalizedSourceUri: String?
)

@Dao
interface CouponProcessingSessionDao {
    @Query(
        """
        SELECT DISTINCT session.sessionId, session.originalSourceUri, session.normalizedSourceUri
        FROM coupon_processing_candidates AS candidate
        JOIN coupon_processing_sessions AS session ON session.sessionId = candidate.sessionId
        WHERE candidate.selectedCouponId = :couponId
          AND candidate.cropArtifactUri = :savedCropUri
          AND candidate.status IN ('COMMITTED', 'AUTO_SAVED')
        LIMIT 2
        """
    )
    fun observeSavedCouponSources(couponId: Long, savedCropUri: String): Flow<List<SavedCouponSource>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(session: CouponProcessingSession)

    @Query(
        """
        SELECT * FROM coupon_processing_sessions
        WHERE sourceContentHash=:sourceContentHash
          AND pipelineVersion=:pipelineVersion
          AND effectiveMode=:effectiveMode
          AND status != 'COMPLETED'
        ORDER BY updatedAt DESC, createdAt DESC
        LIMIT 1
        """
    )
    suspend fun latestUnresolvedBySourceIdentity(
        sourceContentHash: String,
        pipelineVersion: String,
        effectiveMode: String
    ): CouponProcessingSession?

    @Query(
        """
        SELECT s.* FROM coupon_processing_sessions s
        WHERE s.sourceContentHash = :sourceContentHash
          AND (s.effectiveMode = :effectiveMode OR
               (:includeAuthoritative = 1 AND
                s.effectiveMode IN ('AUTHORITATIVE_REVIEW_ONLY','AUTHORITATIVE_MULTI')))
          AND s.status = 'COMPLETED'
          AND EXISTS (
              SELECT 1 FROM coupon_processing_candidates c JOIN coupons p ON p.id = c.selectedCouponId
              WHERE c.sessionId = s.sessionId AND c.layoutRevision = s.layoutRevision
          )
          AND NOT EXISTS (
              SELECT 1 FROM coupon_processing_candidates c
              WHERE c.sessionId = s.sessionId AND c.layoutRevision = s.layoutRevision
                AND c.selectedCouponId IS NOT NULL
                AND NOT EXISTS (SELECT 1 FROM coupons p WHERE p.id = c.selectedCouponId)
          )
        ORDER BY s.updatedAt DESC, s.createdAt DESC
        LIMIT 1
        """
    )
    suspend fun latestSavedBySourceIdentity(
        sourceContentHash: String,
        effectiveMode: String,
        includeAuthoritative: Boolean = false
    ): CouponProcessingSession?

    @Query(
        """
        SELECT EXISTS(SELECT 1 FROM coupon_intake_batches b JOIN coupon_intake_items i ON b.batchId=i.batchId
            WHERE i.batchId || ':' || i.itemId = :itemKey AND i.durableUri = :uri
              AND b.sourceType = 'GALLERY' AND i.sourceType = 'GALLERY' AND i.mediaKind = 'IMAGE'
              AND b.status = 'CLAIMED' AND b.claimToken IS NOT NULL AND b.claimExpiresAt > :now
              AND b.itemCount = 1 AND b.readyItemCount = 1 AND b.failedItemCount = 0
              AND i.ordinal = 0 AND i.sessionId IS NULL AND i.status = 'READY'
              AND NOT EXISTS (SELECT 1 FROM coupon_intake_items other
                  WHERE other.batchId = i.batchId AND other.itemId <> i.itemId))
        """
    )
    suspend fun isClaimedGalleryImage(itemKey: String, uri: String, now: Long): Boolean

    @Query(
        """
        SELECT EXISTS(SELECT 1 FROM coupon_intake_batches b JOIN coupon_intake_items i ON b.batchId=i.batchId
            WHERE i.batchId || ':' || i.itemId = :itemKey AND i.sessionId = :sessionId
              AND b.sourceType = 'GALLERY' AND i.sourceType = 'GALLERY' AND i.mediaKind = 'IMAGE'
              AND b.status = 'COMPLETED' AND b.itemCount = 1 AND b.readyItemCount = 1 AND b.failedItemCount = 0
              AND i.ordinal = 0 AND i.status = 'SUBMITTED' AND i.durableUri IS NOT NULL
              AND NOT EXISTS (SELECT 1 FROM coupon_intake_items other
                  WHERE other.batchId = i.batchId AND other.itemId <> i.itemId))
        """
    )
    suspend fun hasSubmittedGalleryImage(itemKey: String, sessionId: String): Boolean

    @Transaction
    suspend fun insertOrReuseUnresolved(session: CouponProcessingSession): CandidateSessionInsertOutcome {
        session.intakeItemKey?.let { key ->
            getByIntakeItemKey(key)?.let { return CandidateSessionInsertOutcome(it, false) }
        }
        session.sourceContentHash?.let { hash ->
            val gallery = GalleryAutoSavePolicy.isGalleryAttempt(session)
            if (gallery) {
                latestSavedBySourceIdentity(hash, session.effectiveMode, includeAuthoritative = true)
                    ?.let { return CandidateSessionInsertOutcome(it, false) }
            }
            latestUnresolvedBySourceIdentity(
                hash, session.pipelineVersion, session.effectiveMode
            )?.let { return CandidateSessionInsertOutcome(it, false) }
            if (!gallery && session.effectiveMode.startsWith("AUTHORITATIVE_")) {
                latestSavedBySourceIdentity(hash, session.effectiveMode)
                    ?.let { return CandidateSessionInsertOutcome(it, false) }
            }
        }
        insert(session)
        return CandidateSessionInsertOutcome(session, true)
    }

    @Query(
        """
        SELECT cropArtifactUri FROM coupon_processing_candidates
        WHERE sessionId = :sessionId
          AND layoutRevision = :layoutRevision
          AND selectedCouponId IS NULL
          AND cropArtifactUri IS NOT NULL
        """
    )
    suspend fun uncommittedCropUrisForRevision(
        sessionId: String,
        layoutRevision: Int
    ): List<String>

    @Query(
        """
        DELETE FROM coupon_candidate_boundary_evidence
        WHERE sessionId = :sessionId
          AND layoutRevision = :layoutRevision
          AND candidateId IN (
              SELECT candidateId FROM coupon_processing_candidates
              WHERE sessionId = :sessionId
                AND layoutRevision = :layoutRevision
                AND selectedCouponId IS NULL
          )
        """
    )
    suspend fun deleteUncommittedBoundaryEvidenceForRevision(
        sessionId: String,
        layoutRevision: Int
    ): Int

    @Query(
        """
        DELETE FROM coupon_processing_candidates
        WHERE sessionId = :sessionId
          AND layoutRevision = :layoutRevision
          AND selectedCouponId IS NULL
        """
    )
    suspend fun deleteUncommittedCandidatesForRevision(
        sessionId: String,
        layoutRevision: Int
    ): Int

    @Query("DELETE FROM coupon_processing_global_ocr_spans WHERE sessionId = :sessionId AND layoutRevision = :layoutRevision")
    suspend fun deleteGlobalOcrSpansForRevision(sessionId: String, layoutRevision: Int): Int

    @Query("DELETE FROM coupon_processing_layout_snapshots WHERE sessionId = :sessionId AND layoutRevision = :layoutRevision")
    suspend fun deleteLayoutSnapshot(sessionId: String, layoutRevision: Int): Int

    @Query(
        """
        UPDATE coupon_processing_sessions
        SET status = 'AWAITING_LAYOUT',
            detectedCandidateCount = 0,
            readyCandidateCount = 0,
            reviewCandidateCount = 0,
            partialCandidateCount = 0,
            rejectedCandidateCount = 0,
            processedItems = 0,
            lastCompletedStage = 'LAYOUT_RETRY_PENDING',
            failureCode = NULL,
            failureReason = NULL,
            completedAt = NULL,
            updatedAt = :now
        WHERE sessionId = :sessionId
          AND layoutRevision = :layoutRevision
          AND status NOT IN ('COMPLETED', 'FAILED')
        """
    )
    suspend fun resetIncompleteLayoutSession(
        sessionId: String,
        layoutRevision: Int,
        now: Long
    ): Int

    @Query(
        """
        UPDATE coupon_processing_stage_leases
        SET state = 'FAILED',
            lastOutcome = 'RETRYABLE_FAILURE',
            failureCode = 'LAYOUT_SNAPSHOT_INCOMPLETE',
            updatedAt = :now
        WHERE scopeKey = :sessionId
          AND layoutRevision = :layoutRevision
          AND stage = 'LAYOUT'
          AND state = 'SUCCEEDED'
        """
    )
    suspend fun invalidateCompletedLayoutLeaseForRepair(
        sessionId: String,
        layoutRevision: Int,
        now: Long
    ): Int

    @Transaction
    suspend fun discardIncompleteLayoutSnapshot(
        sessionId: String,
        layoutRevision: Int,
        discardGlobalSpans: Boolean
    ): List<String> {
        val cropUris = uncommittedCropUrisForRevision(sessionId, layoutRevision)
        deleteUncommittedBoundaryEvidenceForRevision(sessionId, layoutRevision)
        deleteUncommittedCandidatesForRevision(sessionId, layoutRevision)
        if (discardGlobalSpans) deleteGlobalOcrSpansForRevision(sessionId, layoutRevision)
        deleteLayoutSnapshot(sessionId, layoutRevision)
        val now = System.currentTimeMillis()
        resetIncompleteLayoutSession(sessionId, layoutRevision, now)
        invalidateCompletedLayoutLeaseForRepair(sessionId, layoutRevision, now)
        return cropUris
    }

    @Update
    suspend fun update(session: CouponProcessingSession)

    /** Reconciles abandoned legacy writers without touching candidate sessions or leases. */
    @Transaction
    @Query(
        """
        UPDATE coupon_processing_sessions
        SET status = :failedStatus,
            failureCode = :failureCode,
            failureReason = :failureReason,
            lastCompletedStage = :reconciledStage,
            updatedAt = :now,
            completedAt = :now
        WHERE pipelineVersion = :legacyPipelineVersion
          AND status = :runningStatus
          AND completedAt IS NULL
          AND updatedAt <= :staleBefore
        """
    )
    suspend fun failStaleLegacySessions(
        legacyPipelineVersion: String,
        runningStatus: String,
        failedStatus: String,
        failureCode: String,
        failureReason: String,
        reconciledStage: String,
        staleBefore: Long,
        now: Long
    ): Int

    @Query(
        """
        UPDATE coupon_processing_sessions
        SET status = :terminalStatus,
            failureCode = :failureCode,
            failureReason = :failureReason,
            lastCompletedStage = :completedStage,
            processedItems = totalItems,
            updatedAt = :now,
            completedAt = :now
        WHERE sessionId = :sessionId
          AND layoutRevision = :layoutRevision
          AND pipelineVersion LIKE 'candidate-%'
          AND effectiveMode IN (
              'AUTHORITATIVE_REVIEW_ONLY',
              'AUTHORITATIVE_SINGLE',
              'AUTHORITATIVE_MULTI'
          )
          AND completedAt IS NULL
          AND status IN ('ACCEPTED', 'PROPOSING', 'AWAITING_LAYOUT', 'EXTRACTING')
          AND NOT EXISTS (
              SELECT 1 FROM coupon_processing_stage_leases
              WHERE sessionId = :sessionId
                AND layoutRevision = :layoutRevision
                AND state = 'ACTIVE'
                AND leaseExpiresAt > :now
          )
        """
    )
    suspend fun settleTerminalIfNoLiveLease(
        sessionId: String,
        layoutRevision: Int,
        terminalStatus: String,
        failureCode: String?,
        failureReason: String?,
        completedStage: String,
        now: Long
    ): Int

    @Query(
        """UPDATE coupon_processing_sessions SET status=:status,
        persistedCouponCount=:persistedCouponCount, reviewCandidateCount=:reviewCandidateCount,
        processedItems=:processedItems, lastCompletedStage=:lastCompletedStage,
        failureCode=:failureCode, failureReason=:failureReason, updatedAt=:now, completedAt=:completedAt
        WHERE sessionId=:sessionId AND layoutRevision=:layoutRevision
        AND completedAt IS NULL AND status NOT IN ('COMPLETED','FAILED')"""
    )
    suspend fun settleActiveSessionCas(
        sessionId: String, layoutRevision: Int, status: String,
        persistedCouponCount: Int, reviewCandidateCount: Int, processedItems: Int,
        lastCompletedStage: String, failureCode: String?, failureReason: String?,
        now: Long, completedAt: Long?
    ): Int

    @Query(
        """UPDATE coupon_processing_sessions SET status=:status,
        persistedCouponCount=:persistedCouponCount, reviewCandidateCount=:reviewCandidateCount,
        rejectedCandidateCount=:rejectedCandidateCount, processedItems=:processedItems,
        lastCompletedStage='USER_REVIEW', failureCode=:failureCode, failureReason=:failureReason,
        updatedAt=:now, completedAt=:completedAt
        WHERE sessionId=:sessionId AND layoutRevision=:layoutRevision
          AND pipelineVersion LIKE 'candidate-%'
          AND effectiveMode IN ('AUTHORITATIVE_REVIEW_ONLY','AUTHORITATIVE_SINGLE','AUTHORITATIVE_MULTI')
          AND status='REVIEW_REQUIRED' AND completedAt IS NULL"""
    )
    suspend fun settleReviewSessionCas(
        sessionId: String,
        layoutRevision: Int,
        status: String,
        persistedCouponCount: Int,
        reviewCandidateCount: Int,
        rejectedCandidateCount: Int,
        processedItems: Int,
        failureCode: String?,
        failureReason: String?,
        now: Long,
        completedAt: Long?
    ): Int

    /** Atomically owns one durable stage; a crashed owner can be replaced after its lease expires. */
    @Query(
        """
        UPDATE coupon_processing_sessions
        SET status = :runningStatus,
            lastCompletedStage = :runningStage,
            updatedAt = :now
        WHERE sessionId = :sessionId
          AND (
            (status = :readyStatus AND lastCompletedStage IN (:readyStages))
            OR
            (status = :runningStatus AND lastCompletedStage = :runningStage AND updatedAt <= :staleBefore)
          )
        """
    )
    suspend fun claimStage(
        sessionId: String,
        readyStatus: String,
        readyStages: List<String>,
        runningStatus: String,
        runningStage: String,
        now: Long,
        staleBefore: Long
    ): Int

    @Query("SELECT * FROM coupon_processing_sessions WHERE sessionId = :sessionId LIMIT 1")
    suspend fun getById(sessionId: String): CouponProcessingSession?

    @Query("SELECT * FROM coupon_processing_sessions WHERE intakeItemKey = :key LIMIT 1")
    suspend fun getByIntakeItemKey(key: String): CouponProcessingSession?

    @Query(
        """
        UPDATE coupon_processing_sessions
        SET layoutRevision = layoutRevision + 1,
            homeDismissedAt = NULL,
            status = 'AWAITING_LAYOUT',
            lastCompletedStage = 'LAYOUT_RETRY_PENDING',
            failureCode = NULL,
            failureReason = NULL,
            completedAt = NULL,
            updatedAt = :now
        WHERE sessionId = :sessionId
          AND layoutRevision = :expectedRevision
          AND pipelineVersion LIKE 'candidate-%'
          AND effectiveMode IN ('AUTHORITATIVE_REVIEW_ONLY','AUTHORITATIVE_SINGLE','AUTHORITATIVE_MULTI')
          AND status IN ('REVIEW_REQUIRED', 'FAILED')
        """
    )
    suspend fun retryLayoutCas(sessionId: String, expectedRevision: Int, now: Long): Int

    /** A retry may remeasure a failed grid, never resume an accepted or user-decided layout. */
    @Query("""
        SELECT EXISTS (
            SELECT 1 FROM coupon_processing_sessions s
            JOIN coupon_processing_layout_snapshots l ON l.sessionId = s.sessionId
                AND l.layoutRevision = :revision - 1
            WHERE s.sessionId = :id AND s.layoutRevision = :revision AND :revision > 0
              AND s.sourceUri = :source AND s.normalizedSourceUri = :source AND s.sourceContentHash = :hash
              AND s.persistedCouponCount = 0 AND s.homeDismissedAt IS NULL
              AND l.state = 'COMPLETE' AND l.candidateCount > 1 AND l.cropArtifactCount = 0
              AND l.boundaryEvidenceCount = l.candidateCount
              AND l.candidateCount = (SELECT COUNT(*) FROM coupon_processing_candidates
                  WHERE sessionId = :id AND layoutRevision = l.layoutRevision)
              AND l.candidateCount = (
                  SELECT COUNT(DISTINCT c.candidateId) FROM coupon_processing_candidates c
                  JOIN coupon_candidate_boundary_evidence b ON b.sessionId = c.sessionId
                      AND b.layoutRevision = c.layoutRevision AND b.candidateId = c.candidateId
                  WHERE c.sessionId = :id AND c.layoutRevision = l.layoutRevision
                    AND c.rejectionReason = 'MEASURE_ONLY' AND c.status = 'REVIEW_REQUIRED'
                    AND c.regionType = 'CARD' AND c.completeness = 'OCCLUDED'
                    AND c.ownershipSource = 'VISUAL_SURFACE' AND c.ownershipAmbiguous = 1
                    AND c.boundaryValidated = 0 AND c.autoSaveEligible = 0 AND c.cropArtifactUri IS NULL
                    AND c.supersededByCandidateId IS NULL AND c.parentCandidateId IS NULL
                    AND c.idempotencyKey = :hash || ':' || c.candidateId || ':' || s.pipelineVersion
                    AND b.status = 'OBSERVED' AND b.reason = 'MEASURE_ONLY' AND b.source = 'VISUAL_SURFACE')
              AND NOT EXISTS (SELECT 1 FROM coupon_processing_candidates WHERE sessionId = :id
                  AND (selectedCouponId IS NOT NULL OR (layoutRevision < :revision AND status != 'REVIEW_REQUIRED')))
              AND NOT EXISTS (SELECT 1 FROM coupon_candidate_boundary_evidence WHERE sessionId = :id
                  AND layoutRevision < :revision AND status = 'ACCEPTED')
              AND NOT EXISTS (SELECT 1 FROM coupon_candidate_field_evidence WHERE sessionId = :id
                  AND candidateId IN (SELECT candidateId FROM coupon_processing_candidates
                      WHERE sessionId = :id AND layoutRevision < :revision))
              AND NOT EXISTS (SELECT 1 FROM coupon_processing_stage_leases WHERE sessionId = :id
                  AND layoutRevision < :revision AND state = 'ACTIVE')
        )
    """)
    suspend fun hasUnownedGridBeforeRetry(id: String, revision: Int, source: String, hash: String): Boolean

    @Query(
        """
        UPDATE coupon_processing_sessions
        SET homeDismissedAt = COALESCE(homeDismissedAt, :now), updatedAt = :now
        WHERE sessionId = :sessionId
          AND pipelineVersion LIKE 'candidate-%'
          AND status IN ('REVIEW_REQUIRED', 'FAILED', 'COMPLETED')
        """
    )
    suspend fun dismissFromHome(sessionId: String, now: Long): Int

    @Query(
        """
        SELECT * FROM coupon_processing_sessions
        WHERE pipelineVersion LIKE 'candidate-%'
          AND effectiveMode IN ('AUTHORITATIVE_REVIEW_ONLY','AUTHORITATIVE_SINGLE','AUTHORITATIVE_MULTI')
          AND homeDismissedAt IS NULL
          AND status IN ('ACCEPTED', 'PROPOSING', 'AWAITING_LAYOUT', 'EXTRACTING')
        ORDER BY updatedAt DESC
        """
    )
    fun observeAuthoritativeLiveSessions(): Flow<List<CouponProcessingSession>>

    @Query(
        """
        SELECT * FROM coupon_processing_sessions
        WHERE pipelineVersion LIKE 'candidate-%'
          AND effectiveMode IN ('AUTHORITATIVE_REVIEW_ONLY','AUTHORITATIVE_SINGLE','AUTHORITATIVE_MULTI')
          AND homeDismissedAt IS NULL
          AND status IN ('REVIEW_REQUIRED', 'FAILED')
          AND NOT (pipelineVersion = 'candidate-v33' AND sourceType = 'GALLERY'
            AND persistedCouponCount = 0 AND sourceContentHash IS NOT NULL
            AND NOT EXISTS (
                SELECT 1 FROM coupon_processing_candidates old
                WHERE old.sessionId = coupon_processing_sessions.sessionId
                  AND old.layoutRevision = coupon_processing_sessions.layoutRevision
                  AND (old.selectedCouponId IS NOT NULL OR old.status <> 'REVIEW_REQUIRED'
                    OR old.ownershipSource <> 'HYBRID_CLOSED_SURFACE'
                    OR coalesce(old.rejectionReason,'') NOT IN ('NO_CROP_IDENTITY','MIXED_CANDIDATE_CROP')
                    OR EXISTS (
                        SELECT 1 FROM coupon_candidate_field_evidence f
                        WHERE f.sessionId=old.sessionId AND f.candidateId=old.candidateId
                          AND f.status='ACCEPTED'
                    )))
            AND EXISTS (
                SELECT 1 FROM coupon_processing_sessions newer JOIN coupon_processing_candidates c
                ON c.sessionId = newer.sessionId AND c.layoutRevision = newer.layoutRevision
                JOIN coupons p ON p.id = c.selectedCouponId
                WHERE newer.sourceContentHash = coupon_processing_sessions.sourceContentHash
                  AND newer.createdAt > coupon_processing_sessions.createdAt
                  AND newer.sourceType='GALLERY' AND newer.status='COMPLETED'
                  AND newer.effectiveMode='AUTHORITATIVE_SINGLE' AND c.status='AUTO_SAVED'))
        ORDER BY updatedAt DESC
        """
    )
    fun observeAuthoritativeActionRequiredSessions(): Flow<List<CouponProcessingSession>>

    /** Fails only abandoned candidate rows that never obtained durable source identity. */
    @Query(
        """
        UPDATE coupon_processing_sessions
        SET status = 'FAILED',
            failureCode = 'PRE_DURABILITY_SESSION_TIMEOUT',
            failureReason = 'Processing did not obtain durable source identity within 30 minutes',
            lastCompletedStage = 'PRE_DURABILITY_STALE_RECONCILED',
            updatedAt = :now,
            completedAt = :now
        WHERE pipelineVersion LIKE 'candidate-%'
          AND status IN ('ACCEPTED', 'PROPOSING', 'AWAITING_LAYOUT', 'EXTRACTING')
          AND completedAt IS NULL
          AND updatedAt <= :staleBefore
          AND (originalSourceUri IS NULL OR normalizedSourceUri IS NULL OR sourceContentHash IS NULL)
          AND NOT EXISTS (
              SELECT 1 FROM coupon_processing_stage_leases
              WHERE sessionId = coupon_processing_sessions.sessionId
                AND layoutRevision = coupon_processing_sessions.layoutRevision
                AND state = 'ACTIVE'
                AND leaseExpiresAt > :now
          )
        """
    )
    suspend fun reconcileStalePreDurabilitySessions(staleBefore: Long, now: Long): Int

    @Query(
        """
        SELECT s.*,
          (SELECT COUNT(*) FROM coupon_processing_candidates c WHERE c.sessionId=s.sessionId) AS candidateCount,
          (SELECT COUNT(*) FROM coupon_processing_candidates c WHERE c.sessionId=s.sessionId AND c.selectedCouponId IS NOT NULL) AS selectedCouponLinkCount,
          (SELECT COUNT(*) FROM coupon_processing_stage_leases l
             WHERE l.sessionId=s.sessionId AND l.layoutRevision=s.layoutRevision
               AND l.state='ACTIVE' AND l.leaseExpiresAt>:now) AS liveLeaseCount
        FROM coupon_processing_sessions s
        WHERE s.effectiveMode='SHADOW'
          AND EXISTS (SELECT 1 FROM coupon_processing_candidates c WHERE c.sessionId=s.sessionId)
        ORDER BY s.updatedAt DESC, s.sessionId DESC
        """
    )
    suspend fun shadowRetentionRows(now: Long): List<ShadowSessionRetentionRow>

    @Query(
        """
        SELECT s.*,
          (SELECT COUNT(*) FROM coupon_processing_candidates c WHERE c.sessionId=s.sessionId) AS candidateCount,
          (SELECT COUNT(*) FROM coupon_processing_candidates c WHERE c.sessionId=s.sessionId AND c.selectedCouponId IS NOT NULL) AS selectedCouponLinkCount,
          (SELECT COUNT(*) FROM coupon_processing_stage_leases l
             WHERE l.sessionId=s.sessionId AND l.layoutRevision=s.layoutRevision
               AND l.state='ACTIVE' AND l.leaseExpiresAt>:now) AS liveLeaseCount
        FROM coupon_processing_sessions s
        WHERE s.sessionId=:sessionId AND s.effectiveMode='SHADOW'
          AND EXISTS (SELECT 1 FROM coupon_processing_candidates c WHERE c.sessionId=s.sessionId)
        LIMIT 1
        """
    )
    suspend fun shadowRetentionRow(sessionId: String, now: Long): ShadowSessionRetentionRow?

    @Query("SELECT cropArtifactUri FROM coupon_processing_candidates WHERE sessionId=:sessionId AND cropArtifactUri IS NOT NULL")
    suspend fun shadowCropUris(sessionId: String): List<String>

    @Query(
        """
        SELECT 'session:' || sessionId FROM coupon_processing_sessions
        WHERE sourceUri=:uri OR originalSourceUri=:uri OR normalizedSourceUri=:uri
        UNION
        SELECT 'candidate:' || sessionId FROM coupon_processing_candidates
        WHERE cropArtifactUri=:uri
        UNION
        SELECT 'coupon:' || CAST(id AS TEXT) FROM coupons
        WHERE imageUri=:uri
        UNION
        SELECT 'intake:' || batchId || ':' || itemId FROM coupon_intake_items
        WHERE originalUri=:uri OR durableUri=:uri
        """
    )
    suspend fun artifactReferenceOwners(uri: String): List<String>

    @Query("""
        SELECT EXISTS(SELECT 1 FROM coupon_processing_stage_leases
            WHERE sessionId=:id AND state='ACTIVE' AND leaseExpiresAt > :now)
    """)
    suspend fun hasLiveUploadLease(id: String, now: Long): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM coupon_processing_sessions WHERE sessionId<>:id AND sourceContentHash=:hash)")
    suspend fun hasOtherUpload(id: String, hash: String): Boolean

    @Query("""
        DELETE FROM coupon_processing_sessions
        WHERE sessionId=:id AND layoutRevision=:revision AND updatedAt=:updatedAt AND status=:status
          AND persistedCouponCount=0 AND homeDismissedAt IS NULL
          AND effectiveMode IN ('AUTHORITATIVE_SINGLE','AUTHORITATIVE_MULTI','AUTHORITATIVE_REVIEW_ONLY')
    """)
    suspend fun deleteFailedUpload(id: String, revision: Int, updatedAt: Long, status: String): Int

    // Compare canonical file identities as well as URI strings during post-commit cleanup.
    @Query("""
        SELECT sourceUri FROM coupon_processing_sessions WHERE sourceUri IS NOT NULL
        UNION SELECT originalSourceUri FROM coupon_processing_sessions WHERE originalSourceUri IS NOT NULL
        UNION SELECT normalizedSourceUri FROM coupon_processing_sessions WHERE normalizedSourceUri IS NOT NULL
        UNION SELECT cropArtifactUri FROM coupon_processing_candidates WHERE cropArtifactUri IS NOT NULL
        UNION SELECT imageUri FROM coupons WHERE imageUri IS NOT NULL
        UNION SELECT originalUri FROM coupon_intake_items
        UNION SELECT durableUri FROM coupon_intake_items WHERE durableUri IS NOT NULL
    """)
    suspend fun retainedUploadUris(): List<String>

    @Query("DELETE FROM coupon_candidate_field_evidence WHERE sessionId=:sessionId")
    suspend fun deleteShadowFieldEvidence(sessionId: String): Int

    @Query("DELETE FROM coupon_candidate_ocr_spans WHERE sessionId=:sessionId")
    suspend fun deleteShadowCandidateOcrSpans(sessionId: String): Int

    @Query("DELETE FROM coupon_candidate_boundary_evidence WHERE sessionId=:sessionId")
    suspend fun deleteShadowBoundaryEvidence(sessionId: String): Int

    @Query("DELETE FROM coupon_processing_global_ocr_spans WHERE sessionId=:sessionId")
    suspend fun deleteShadowGlobalOcrSpans(sessionId: String): Int

    @Query("DELETE FROM coupon_processing_layout_snapshots WHERE sessionId=:sessionId")
    suspend fun deleteShadowLayoutSnapshots(sessionId: String): Int

    @Query("DELETE FROM coupon_processing_stage_events WHERE sessionId=:sessionId")
    suspend fun deleteShadowStageEvents(sessionId: String): Int

    @Query("DELETE FROM coupon_processing_stage_leases WHERE sessionId=:sessionId")
    suspend fun deleteShadowStageLeases(sessionId: String): Int

    @Query("DELETE FROM coupon_processing_candidates WHERE sessionId=:sessionId")
    suspend fun deleteShadowCandidates(sessionId: String): Int

    @Query("UPDATE coupon_intake_items SET sessionId=NULL WHERE sessionId=:sessionId")
    suspend fun detachShadowIntakeItems(sessionId: String): Int

    @Query("DELETE FROM coupon_processing_sessions WHERE sessionId=:sessionId AND effectiveMode='SHADOW'")
    suspend fun deleteShadowSession(sessionId: String): Int

    @Transaction
    suspend fun deleteRetainedShadowSessions(
        sessionIds: List<String>,
        terminalCutoff: Long,
        nonterminalCutoff: Long,
        now: Long,
        explicitPurge: Boolean = false,
        requireExactTargetIdentity: Boolean = false
    ): ShadowSessionDeletionBatch {
        val uniqueIds = sessionIds.distinct()
        if (requireExactTargetIdentity) {
            val confirmedIds = uniqueIds.sorted()
            val currentIds = shadowRetentionRows(now)
                .map { it.session.sessionId }
                .distinct()
                .sorted()
            if (confirmedIds != currentIds) throw ShadowRetentionConflictException(
                "SHADOW purge target identity changed inside deletion transaction"
            )
        }
        val artifacts = uniqueIds.map { sessionId ->
            val row = shadowRetentionRow(sessionId, now)
                ?: throw ShadowRetentionConflictException(
                    "Shadow retention target changed before deletion"
                )
            if (row.selectedCouponLinkCount != 0) throw ShadowRetentionConflictException(
                "Shadow retention cannot delete a linked coupon candidate"
            )
            val terminal = row.session.status in setOf("COMPLETED", "FAILED") ||
                row.session.completedAt != null
            val referenceTime = row.session.completedAt ?: row.session.updatedAt
            val safelyExpired = (terminal && referenceTime < terminalCutoff) ||
                (!terminal && row.session.updatedAt < nonterminalCutoff && row.liveLeaseCount == 0)
            if (!(if (explicitPurge) row.liveLeaseCount == 0 else safelyExpired)
            ) throw ShadowRetentionConflictException(
                "Shadow retention target is not safely expired"
            )
            ShadowSessionArtifacts(
                sessionId = sessionId,
                sourceUris = listOfNotNull(
                    row.session.sourceUri,
                    row.session.originalSourceUri,
                    row.session.normalizedSourceUri
                ).distinct(),
                cropUris = shadowCropUris(sessionId).distinct()
            )
        }
        uniqueIds.forEach { sessionId ->
            deleteShadowFieldEvidence(sessionId)
            deleteShadowCandidateOcrSpans(sessionId)
            deleteShadowBoundaryEvidence(sessionId)
            deleteShadowGlobalOcrSpans(sessionId)
            deleteShadowLayoutSnapshots(sessionId)
            deleteShadowStageEvents(sessionId)
            deleteShadowStageLeases(sessionId)
            deleteShadowCandidates(sessionId)
            detachShadowIntakeItems(sessionId)
            if (deleteShadowSession(sessionId) != 1) throw ShadowRetentionConflictException(
                "Shadow session deletion lost ownership"
            )
        }
        return ShadowSessionDeletionBatch(uniqueIds, artifacts)
    }

    @Query("SELECT * FROM coupon_processing_sessions WHERE sessionId = :sessionId LIMIT 1")
    fun observeById(sessionId: String): Flow<CouponProcessingSession?>

    @Query(
        """
        SELECT * FROM coupon_processing_sessions
        WHERE status IN (:statuses)
        ORDER BY updatedAt DESC
        """
    )
    suspend fun getByStatuses(statuses: List<String>): List<CouponProcessingSession>

    @Query(
        """
        SELECT * FROM coupon_processing_sessions
        WHERE status IN (:statuses)
        ORDER BY updatedAt DESC
        """
    )
    fun observeByStatuses(statuses: List<String>): Flow<List<CouponProcessingSession>>

    @Query("DELETE FROM coupon_processing_sessions WHERE completedAt IS NOT NULL AND completedAt < :cutoff")
    suspend fun deleteCompletedBefore(cutoff: Long): Int
}

@Dao
interface CouponProcessingCandidateDao {
    @Query("SELECT cropArtifactUri FROM coupon_processing_candidates WHERE sessionId = :sessionId AND layoutRevision = :layoutRevision AND cropArtifactUri IS NOT NULL")
    suspend fun cropArtifactUrisForRevision(sessionId: String, layoutRevision: Int): List<String>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(candidates: List<CouponProcessingCandidate>)

    @Query("SELECT * FROM coupon_processing_candidates WHERE sessionId = :sessionId ORDER BY candidateId")
    suspend fun getForSession(sessionId: String): List<CouponProcessingCandidate>

    @Query("SELECT * FROM coupon_processing_candidates WHERE sessionId = :sessionId AND layoutRevision = :layoutRevision ORDER BY candidateId")
    suspend fun getForRevision(sessionId: String, layoutRevision: Int): List<CouponProcessingCandidate>

    @Query("SELECT * FROM coupon_processing_candidates WHERE sessionId = :sessionId AND layoutRevision = :layoutRevision ORDER BY foregroundRank DESC, candidateId")
    fun observeForRevision(sessionId: String, layoutRevision: Int): Flow<List<CouponProcessingCandidate>>

    @Query("SELECT * FROM coupon_processing_candidates WHERE sessionId = :sessionId ORDER BY foregroundRank DESC, candidateId")
    fun observeForSession(sessionId: String): Flow<List<CouponProcessingCandidate>>

    @Query("SELECT * FROM coupon_processing_candidates WHERE sessionId = :sessionId AND candidateId = :candidateId LIMIT 1")
    suspend fun get(sessionId: String, candidateId: String): CouponProcessingCandidate?

    @Update
    suspend fun update(candidate: CouponProcessingCandidate)

    /** Atomic extraction lease using existing typed status and updatedAt columns. */
    @Query(
        """
        UPDATE coupon_processing_candidates
        SET status = 'EXTRACTING', updatedAt = :now
        WHERE sessionId = :sessionId
          AND candidateId = :candidateId
          AND selectedCouponId IS NULL
          AND (
            status IN ('SELECTED', 'VALIDATED')
            OR (status = 'EXTRACTING' AND updatedAt <= :staleBefore)
          )
        """
    )
    suspend fun claimExtraction(
        sessionId: String,
        candidateId: String,
        now: Long,
        staleBefore: Long
    ): Int

    @Query(
        """
        UPDATE coupon_processing_candidates
        SET status = 'COMMITTING', updatedAt = :now
        WHERE sessionId = :sessionId
          AND candidateId = :candidateId
          AND layoutRevision = :layoutRevision
          AND status = 'VALIDATED'
          AND supersededByCandidateId IS NULL
          AND EXISTS (
              SELECT 1 FROM coupon_processing_sessions
              WHERE sessionId = :sessionId
                AND layoutRevision = :layoutRevision
                AND completedAt IS NULL
                AND status NOT IN ('COMPLETED', 'FAILED')
          )
        """
    )
    suspend fun claimCommitCas(
        sessionId: String,
        candidateId: String,
        layoutRevision: Int,
        now: Long
    ): Int

    @Query(
        """
        UPDATE coupon_processing_candidates
        SET status='COMMITTING', updatedAt=:now
        WHERE sessionId=:sessionId AND candidateId=:candidateId
          AND layoutRevision=:layoutRevision
          AND status IN ('VALIDATED','REVIEW_REQUIRED')
          AND selectedCouponId IS NULL AND supersededByCandidateId IS NULL
          AND EXISTS (
              SELECT 1 FROM coupon_processing_sessions s
              WHERE s.sessionId=:sessionId AND s.layoutRevision=:layoutRevision
                AND s.pipelineVersion LIKE 'candidate-%'
                AND s.effectiveMode IN ('AUTHORITATIVE_REVIEW_ONLY','AUTHORITATIVE_SINGLE','AUTHORITATIVE_MULTI')
                AND s.status='REVIEW_REQUIRED' AND s.completedAt IS NULL
          )
        """
    )
    suspend fun claimReviewCommitCas(
        sessionId: String,
        candidateId: String,
        layoutRevision: Int,
        now: Long
    ): Int

    @Query(
        """
        UPDATE coupon_processing_candidates
        SET status='REJECTED', autoSaveEligible=0,
            rejectionReason='USER_REJECTED', bundleValidationDecision='REJECT',
            bundleValidationReason='USER_REJECTED', updatedAt=:now
        WHERE sessionId=:sessionId AND candidateId=:candidateId
          AND layoutRevision=:layoutRevision
          AND status IN ('VALIDATED','REVIEW_REQUIRED')
          AND selectedCouponId IS NULL AND supersededByCandidateId IS NULL
        """
    )
    suspend fun rejectReviewCas(
        sessionId: String,
        candidateId: String,
        layoutRevision: Int,
        now: Long
    ): Int

    @Query(
        """
        UPDATE coupon_processing_candidates
        SET status = :newStatus, updatedAt = :updatedAt
        WHERE sessionId = :sessionId
          AND candidateId IN (:candidateIds)
          AND status IN (:allowedStatuses)
        """
    )
    suspend fun transitionStatuses(
        sessionId: String,
        candidateIds: List<String>,
        allowedStatuses: List<String>,
        newStatus: String,
        updatedAt: Long
    ): Int

    @Query(
        """
        SELECT * FROM coupon_processing_candidates
        WHERE idempotencyKey = :idempotencyKey
        ORDER BY CASE WHEN selectedCouponId IS NULL THEN 1 ELSE 0 END, updatedAt DESC
        LIMIT 1
        """
    )
    suspend fun getByIdempotencyKey(idempotencyKey: String): CouponProcessingCandidate?

    @Query(
        """
        DELETE FROM coupon_processing_candidates
        WHERE sessionId = :sessionId AND selectedCouponId IS NULL
        """
    )
    suspend fun deleteUncommittedForSession(sessionId: String): Int

    @Query(
        """
        SELECT * FROM coupon_processing_candidates
        WHERE status IN ('REVIEW_REQUIRED', 'PARTIAL_ONLY', 'FAILED')
        ORDER BY updatedAt DESC
        """
    )
    fun observeReviewInbox(): Flow<List<CouponProcessingCandidate>>

    @Query(
        """
        SELECT candidate.*, session.sourceUri AS sourceUri
        FROM coupon_processing_candidates AS candidate
        INNER JOIN coupon_processing_sessions AS session
            ON session.sessionId = candidate.sessionId
        WHERE candidate.status IN ('VALIDATED', 'REVIEW_REQUIRED', 'FAILED')
          AND candidate.selectedCouponId IS NULL
          AND candidate.layoutRevision = session.layoutRevision
          AND candidate.supersededByCandidateId IS NULL
          AND session.status IN ('REVIEW_REQUIRED', 'FAILED')
          AND session.effectiveMode IN (
              'AUTHORITATIVE_REVIEW_ONLY',
              'AUTHORITATIVE_SINGLE',
              'AUTHORITATIVE_MULTI'
          )
        ORDER BY candidate.updatedAt DESC
        """
    )
    fun observeRecoverableCandidates(): Flow<List<CandidateRecoveryItem>>

    @Transaction
    suspend fun select(
        sessionId: String,
        candidateIds: List<String>,
        updatedAt: Long
    ): Int = transitionStatuses(
        sessionId = sessionId,
        candidateIds = candidateIds,
        allowedStatuses = listOf("READY", "SELECTED"),
        newStatus = "SELECTED",
        updatedAt = updatedAt
    )
}

@Dao
interface CouponProcessingStageLeaseDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(lease: CouponProcessingStageLease): Long

    @Query("SELECT * FROM coupon_processing_stage_leases WHERE scopeKey = :scopeKey AND layoutRevision = :layoutRevision AND stage = :stage LIMIT 1")
    suspend fun get(scopeKey: String, layoutRevision: Int, stage: String): CouponProcessingStageLease?

    @Query("SELECT COUNT(*) FROM coupon_processing_stage_leases WHERE sessionId = :sessionId AND layoutRevision = :layoutRevision AND state = 'ACTIVE' AND leaseExpiresAt > :now")
    suspend fun liveCount(sessionId: String, layoutRevision: Int, now: Long): Int

    @Query("SELECT COUNT(*) FROM coupon_processing_stage_leases WHERE sessionId = :sessionId AND candidateId = :candidateId AND layoutRevision = :layoutRevision AND stage = :stage AND state = 'ACTIVE' AND leaseExpiresAt > :now")
    suspend fun liveCandidateCount(
        sessionId: String,
        candidateId: String,
        layoutRevision: Int,
        stage: String,
        now: Long
    ): Int

    @Query("SELECT COUNT(*) FROM coupon_processing_stage_leases WHERE sessionId = :sessionId AND candidateId != :candidateId AND layoutRevision = :layoutRevision AND stage = :stage AND state = 'ACTIVE' AND leaseExpiresAt > :now")
    suspend fun otherLiveCandidateCount(
        sessionId: String,
        candidateId: String,
        layoutRevision: Int,
        stage: String,
        now: Long
    ): Int

    @Query("SELECT * FROM coupon_processing_stage_leases WHERE sessionId = :sessionId AND layoutRevision = :layoutRevision AND state = 'ACTIVE'")
    suspend fun activeForRevision(sessionId: String, layoutRevision: Int): List<CouponProcessingStageLease>

    @Query("SELECT COUNT(*) FROM coupon_processing_stage_leases WHERE scopeKey=:scopeKey AND layoutRevision=:layoutRevision AND stage=:stage AND ownerId=:ownerId AND state='ACTIVE' AND leaseExpiresAt>:now")
    suspend fun ownedActiveCount(scopeKey: String, layoutRevision: Int, stage: String, ownerId: String, now: Long): Int

    @Query(
        """
        UPDATE coupon_processing_stage_leases
        SET leaseExpiresAt=:leaseExpiresAt, updatedAt=:now
        WHERE scopeKey=:scopeKey AND layoutRevision=:layoutRevision AND stage=:stage
          AND ownerId=:ownerId AND state='ACTIVE'
        """
    )
    suspend fun renewOwned(
        scopeKey: String,
        layoutRevision: Int,
        stage: String,
        ownerId: String,
        now: Long,
        leaseExpiresAt: Long
    ): Int

    @Query(
        """
        UPDATE coupon_processing_stage_leases
        SET ownerId = :ownerId,
            state = 'ACTIVE',
            attemptCount = attemptCount + 1,
            leaseStartedAt = :now,
            leaseExpiresAt = :leaseExpiresAt,
            lastOutcome = NULL,
            failureCode = NULL,
            updatedAt = :now
        WHERE scopeKey = :scopeKey
          AND layoutRevision = :layoutRevision
          AND stage = :stage
          AND updatedAt = :expectedUpdatedAt
          AND attemptCount < :maxAttempts
          AND (state != 'ACTIVE' OR leaseExpiresAt <= :now)
        """
    )
    suspend fun recoverOrRetryCas(
        scopeKey: String,
        layoutRevision: Int,
        stage: String,
        ownerId: String,
        expectedUpdatedAt: Long,
        maxAttempts: Int,
        now: Long,
        leaseExpiresAt: Long
    ): Int

    @Query(
        """
        UPDATE coupon_processing_stage_leases
        SET state = :state,
            leaseExpiresAt = :now,
            lastOutcome = :outcome,
            failureCode = :failureCode,
            updatedAt = :now
        WHERE scopeKey = :scopeKey
          AND layoutRevision = :layoutRevision
          AND stage = :stage
          AND ownerId = :ownerId
          AND state = 'ACTIVE'
        """
    )
    suspend fun settleOwned(
        scopeKey: String,
        layoutRevision: Int,
        stage: String,
        ownerId: String,
        state: String,
        outcome: String,
        failureCode: String?,
        now: Long
    ): Int
}

@Dao
interface CouponProcessingStageEventDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(event: CouponProcessingStageEvent)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDiagnostic(event: CouponProcessingStageEvent): Long

    @Query(
        """
        UPDATE coupon_processing_stage_events
        SET outcome = :outcome,
            completedAt = :completedAt,
            latencyMs = :completedAt - startedAt,
            failureCode = :failureCode
        WHERE eventId = :eventId AND completedAt IS NULL
        """
    )
    suspend fun complete(
        eventId: String,
        outcome: String,
        failureCode: String?,
        completedAt: Long
    ): Int

    @Query("SELECT * FROM coupon_processing_stage_events WHERE scopeKey = :scopeKey AND layoutRevision = :layoutRevision AND stage = :stage ORDER BY attempt")
    suspend fun getForStage(scopeKey: String, layoutRevision: Int, stage: String): List<CouponProcessingStageEvent>

    @Query("SELECT MAX(attempt) FROM coupon_processing_stage_events WHERE scopeKey = :scopeKey AND layoutRevision = :layoutRevision AND stage = :stage")
    suspend fun maxAttempt(scopeKey: String, layoutRevision: Int, stage: String): Int?
}

@Dao
interface CouponCandidateBoundaryEvidenceDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(evidence: CouponCandidateBoundaryEvidence): Long

    @Query("SELECT * FROM coupon_candidate_boundary_evidence WHERE sessionId = :sessionId AND candidateId = :candidateId ORDER BY createdAt")
    suspend fun getForCandidate(sessionId: String, candidateId: String): List<CouponCandidateBoundaryEvidence>

    @Query("SELECT * FROM coupon_candidate_boundary_evidence WHERE sessionId = :sessionId AND layoutRevision = :layoutRevision ORDER BY candidateId, createdAt")
    suspend fun getForRevision(
        sessionId: String,
        layoutRevision: Int
    ): List<CouponCandidateBoundaryEvidence>

    @Query("SELECT COUNT(*) FROM coupon_candidate_boundary_evidence WHERE sessionId = :sessionId AND candidateId = :candidateId AND status = 'ACCEPTED'")
    suspend fun acceptedCount(sessionId: String, candidateId: String): Int

    @Query("SELECT * FROM coupon_candidate_boundary_evidence WHERE sessionId = :sessionId ORDER BY candidateId, createdAt")
    fun observeForSession(sessionId: String): Flow<List<CouponCandidateBoundaryEvidence>>
}

@Dao
interface CouponCandidateFieldEvidenceDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(evidence: List<CouponCandidateFieldEvidence>)

    @Query(
        """
        SELECT * FROM coupon_candidate_field_evidence
        WHERE sessionId = :sessionId AND candidateId = :candidateId
        ORDER BY fieldType, createdAt
        """
    )
    suspend fun getForCandidate(
        sessionId: String,
        candidateId: String
    ): List<CouponCandidateFieldEvidence>

    @Query(
        """
        SELECT * FROM coupon_candidate_field_evidence
        WHERE sessionId = :sessionId AND candidateId = :candidateId
        ORDER BY fieldType, createdAt
        """
    )
    fun observeForCandidate(
        sessionId: String,
        candidateId: String
    ): Flow<List<CouponCandidateFieldEvidence>>

    @Query(
        """
        SELECT * FROM coupon_candidate_field_evidence
        WHERE sessionId = :sessionId
        ORDER BY candidateId, fieldType, createdAt
        """
    )
    fun observeForSession(sessionId: String): Flow<List<CouponCandidateFieldEvidence>>

    @Query(
        """
        SELECT COUNT(*) FROM coupon_candidate_field_evidence
        WHERE sessionId = :sessionId
          AND candidateId = :candidateId
          AND status = 'ACCEPTED'
        """
    )
    suspend fun acceptedCount(sessionId: String, candidateId: String): Int

    @Query(
        """
        SELECT COUNT(DISTINCT fieldType) FROM coupon_candidate_field_evidence
        WHERE sessionId = :sessionId
          AND candidateId = :candidateId
          AND status = 'ACCEPTED'
          AND fieldType IN ('STORE', 'OFFER', 'CODE', 'EXPIRY')
          AND (
              ocrSpanIdsJson != '[]'
              OR (
                  source = 'VLM_VISUAL_STATE'
                  AND (
                      (fieldType = 'CODE' AND absenceState = 'NO_CODE_NEEDED')
                      OR (fieldType = 'EXPIRY' AND absenceState = 'NOT_VISIBLE')
                  )
              )
          )
        """
    )
    suspend fun acceptedRequiredFieldCountWithAuthority(
        sessionId: String,
        candidateId: String
    ): Int

    @Query(
        """
        SELECT COUNT(*) FROM coupon_candidate_field_evidence
        WHERE sessionId = :sessionId
          AND candidateId = :candidateId
          AND source = 'VLM_VISUAL_STATE'
          AND fieldType = 'VLM_VISUAL_STATE_VERIFICATION'
          AND absenceState = 'VERIFIED'
          AND status = 'ACCEPTED'
        """
    )
    suspend fun acceptedVisualStateVerificationCount(
        sessionId: String,
        candidateId: String
    ): Int

    @Query(
        """
        DELETE FROM coupon_candidate_field_evidence
        WHERE sessionId = :sessionId
          AND candidateId = :candidateId
          AND source IN (:sources)
        """
    )
    suspend fun deleteForCandidateAndSources(
        sessionId: String,
        candidateId: String,
        sources: List<String>
    ): Int

    @Query(
        """
        UPDATE coupon_candidate_field_evidence
        SET status = 'REJECTED',
            reason = 'SUPERSEDED_BY_USER',
            updatedAt = :updatedAt
        WHERE sessionId = :sessionId
          AND candidateId = :candidateId
          AND source IN ('OCR', 'VLM_VISUAL_STATE')
          AND status = 'ACCEPTED'
        """
    )
    suspend fun supersedeAcceptedExtractionEvidence(
        sessionId: String,
        candidateId: String,
        updatedAt: Long
    ): Int

    @Query("DELETE FROM coupon_candidate_field_evidence WHERE sessionId = :sessionId")
    suspend fun deleteForSession(sessionId: String): Int
}

@Dao
interface CouponProcessingGlobalOcrSpanDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(spans: List<CouponProcessingGlobalOcrSpan>)

    @Query(
        """
        SELECT * FROM coupon_processing_global_ocr_spans
        WHERE sessionId = :sessionId AND layoutRevision = :layoutRevision
        ORDER BY pixelTop, pixelLeft
        """
    )
    suspend fun getForRevision(
        sessionId: String,
        layoutRevision: Int
    ): List<CouponProcessingGlobalOcrSpan>
}

@Dao
interface CouponProcessingLayoutSnapshotDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(snapshot: CouponProcessingLayoutSnapshot)

    @Query("SELECT * FROM coupon_processing_layout_snapshots WHERE sessionId = :sessionId AND layoutRevision = :layoutRevision LIMIT 1")
    suspend fun get(
        sessionId: String,
        layoutRevision: Int
    ): CouponProcessingLayoutSnapshot?
}

@Dao
interface CouponCandidateOcrSpanDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(spans: List<CouponCandidateOcrSpan>)

    @Query(
        """
        SELECT * FROM coupon_candidate_ocr_spans
        WHERE sessionId = :sessionId AND candidateId = :candidateId
        ORDER BY cropTop, cropLeft
        """
    )
    suspend fun getForCandidate(
        sessionId: String,
        candidateId: String
    ): List<CouponCandidateOcrSpan>

    @Query(
        """
        DELETE FROM coupon_candidate_ocr_spans
        WHERE sessionId = :sessionId AND candidateId = :candidateId
        """
    )
    suspend fun deleteForCandidate(sessionId: String, candidateId: String): Int

    @Query("DELETE FROM coupon_candidate_ocr_spans WHERE sessionId = :sessionId")
    suspend fun deleteForSession(sessionId: String): Int
}
