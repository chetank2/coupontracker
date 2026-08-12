package com.example.coupontracker.data.local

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
        Index(value = ["sourceUri"])
    ]
)
data class CouponProcessingSession(
    @androidx.room.PrimaryKey
    val sessionId: String,
    val sourceUri: String? = null,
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
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

data class CandidateRecoveryItem(
    @Embedded val candidate: CouponProcessingCandidate,
    val sourceUri: String?
)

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
    indices = [Index(value = ["sessionId"])]
)
data class CouponProcessingGlobalOcrSpan(
    @androidx.room.PrimaryKey
    val spanId: String,
    val sessionId: String,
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

@Dao
interface CouponProcessingSessionDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(session: CouponProcessingSession)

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
        SET status = 'FAILED',
            failureCode = 'CANDIDATE_SESSION_DEADLINE_EXCEEDED',
            failureReason = 'Candidate processing exceeded the foreground review deadline',
            lastCompletedStage = 'SESSION_DEADLINE',
            updatedAt = :now,
            completedAt = :now
        WHERE sessionId = :sessionId
          AND effectiveMode = 'AUTHORITATIVE_REVIEW_ONLY'
          AND status IN ('ACCEPTED', 'PROPOSING', 'AWAITING_LAYOUT', 'EXTRACTING')
          AND completedAt IS NULL
        """
    )
    suspend fun failReviewSessionAtDeadline(sessionId: String, now: Long): Int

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
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(candidates: List<CouponProcessingCandidate>)

    @Query("SELECT * FROM coupon_processing_candidates WHERE sessionId = :sessionId ORDER BY candidateId")
    suspend fun getForSession(sessionId: String): List<CouponProcessingCandidate>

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
        WHERE sessionId = :sessionId
        ORDER BY pixelTop, pixelLeft
        """
    )
    suspend fun getForSession(sessionId: String): List<CouponProcessingGlobalOcrSpan>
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

    @Query("DELETE FROM coupon_candidate_ocr_spans WHERE sessionId = :sessionId")
    suspend fun deleteForSession(sessionId: String): Int
}
