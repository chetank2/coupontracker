package com.example.coupontracker.data.processing

import androidx.room.withTransaction
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.data.local.CouponProcessingStageEvent
import com.example.coupontracker.data.local.CouponProcessingStageEventDao
import com.example.coupontracker.data.local.CouponProcessingStageLease
import com.example.coupontracker.data.local.CouponProcessingStageLeaseDao
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.extraction.candidate.LayoutGemmaRequestKind
import com.example.coupontracker.extraction.candidate.LayoutGemmaRequestOutcome
import javax.inject.Inject

enum class CandidateStageClaimOutcome {
    ACQUIRED,
    BUSY_LIVE_LEASE,
    RECOVERED_STALE_LEASE,
    TERMINAL,
    INVALID_STATE,
    ATTEMPTS_EXHAUSTED
}

enum class CandidateStageTerminalOutcome(val persisted: String) {
    SUCCEEDED("SUCCESS"),
    REVIEWED("SUCCESS_REVIEW"),
    REJECTED("SUCCESS_REJECTED"),
    PREFLIGHT_ALLOWED("GEMMA_ALLOWED"),
    PREFLIGHT_BLOCKED("GEMMA_BLOCKED"),
    PREFLIGHT_FAILED_SAFE("GEMMA_FAILED_SAFE"),
    RETRYABLE_FAILURE("RETRYABLE_FAILURE"),
    FAILED_TERMINAL("FAILED_TERMINAL")
}

data class CandidateStageClaim(
    val outcome: CandidateStageClaimOutcome,
    val attempt: Int? = null
) {
    val acquired: Boolean
        get() = outcome == CandidateStageClaimOutcome.ACQUIRED ||
            outcome == CandidateStageClaimOutcome.RECOVERED_STALE_LEASE
}

data class CandidateStageScope(
    val sessionId: String,
    val candidateId: String? = null,
    val layoutRevision: Int,
    val stage: String
) {
    val scopeKey: String = candidateId?.let { "$sessionId:$it" } ?: sessionId
}

data class OwnedStageMutation<T>(
    val value: T,
    val outcome: CandidateStageTerminalOutcome,
    val failureCode: String? = null
)

data class CandidateDeadlineExpiry(
    val applied: Boolean,
    val candidateIds: List<String> = emptyList()
)

enum class VerificationSequenceDeadlineResolution {
    APPLIED,
    STALE,
    NO_REMAINING,
    DEFERRED_ACTIVE_ATTEMPT
}

data class VerificationSequenceDeadlineExpiry(
    val resolution: VerificationSequenceDeadlineResolution,
    val candidateIds: List<String> = emptyList()
) {
    val applied: Boolean get() = resolution == VerificationSequenceDeadlineResolution.APPLIED
}

class CandidateStageLeaseCoordinator @Inject constructor(
    private val database: CouponDatabase,
    private val sessionDao: CouponProcessingSessionDao,
    private val leaseDao: CouponProcessingStageLeaseDao,
    private val eventDao: CouponProcessingStageEventDao
) {
    suspend fun hasLiveLease(
        sessionId: String,
        layoutRevision: Int,
        now: Long = System.currentTimeMillis()
    ): Boolean = leaseDao.liveCount(sessionId, layoutRevision, now) > 0

    suspend fun liveCandidateIds(
        sessionId: String,
        layoutRevision: Int,
        now: Long = System.currentTimeMillis()
    ): Set<String> = leaseDao.activeForRevision(sessionId, layoutRevision)
        .asSequence()
        .filter { it.leaseExpiresAt > now }
        .mapNotNull { it.candidateId }
        .toSet()

    suspend fun <T> completeOwned(
        scope: CandidateStageScope,
        ownerId: String,
        now: Long = System.currentTimeMillis(),
        mutation: suspend () -> OwnedStageMutation<T>
    ): T? = try {
        database.withTransaction {
            val session = sessionDao.getById(scope.sessionId) ?: return@withTransaction null
            if (session.layoutRevision != scope.layoutRevision || session.completedAt != null ||
                session.status in TERMINAL_SESSION_STATES ||
                leaseDao.ownedActiveCount(
                    scope.scopeKey, scope.layoutRevision, scope.stage, ownerId, now
                ) != 1
            ) return@withTransaction null
            val completed = mutation()
            val finishedAt = System.currentTimeMillis()
            val state = if (
                completed.outcome == CandidateStageTerminalOutcome.FAILED_TERMINAL ||
                completed.outcome == CandidateStageTerminalOutcome.RETRYABLE_FAILURE
            ) {
                STATE_FAILED
            } else {
                STATE_SUCCEEDED
            }
            if (leaseDao.settleOwned(
                    scope.scopeKey, scope.layoutRevision, scope.stage, ownerId, state,
                    completed.outcome.persisted, completed.failureCode, finishedAt
                ) != 1
            ) throw StageSettlementRejected
            val lease = leaseDao.get(scope.scopeKey, scope.layoutRevision, scope.stage)
                ?: throw StageSettlementRejected
            if (eventDao.complete(
                    eventId(scope, lease.attemptCount), completed.outcome.persisted,
                    completed.failureCode, finishedAt
                ) != 1
            ) throw StageSettlementRejected
            completed.value
        }
    } catch (_: StageSettlementRejected) {
        null
    }
    suspend fun stillOwns(
        scope: CandidateStageScope,
        ownerId: String,
        now: Long = System.currentTimeMillis()
    ): Boolean = database.withTransaction {
        val session = sessionDao.getById(scope.sessionId) ?: return@withTransaction false
        session.layoutRevision == scope.layoutRevision && session.completedAt == null &&
            session.status !in TERMINAL_SESSION_STATES &&
            leaseDao.ownedActiveCount(
                scope.scopeKey, scope.layoutRevision, scope.stage, ownerId, now
            ) == 1
    }

    suspend fun renewOwned(
        scope: CandidateStageScope,
        ownerId: String,
        leaseDurationMs: Long,
        now: Long = System.currentTimeMillis()
    ): Boolean {
        require(leaseDurationMs > 0L)
        return leaseDao.renewOwned(
            scope.scopeKey,
            scope.layoutRevision,
            scope.stage,
            ownerId,
            now,
            now + leaseDurationMs
        ) == 1
    }

    suspend fun settle(
        scope: CandidateStageScope,
        ownerId: String,
        outcome: CandidateStageTerminalOutcome,
        failureCode: String? = null,
        now: Long = System.currentTimeMillis()
    ): Boolean = settle(scope, ownerId, outcome.persisted, failureCode, now)
    suspend fun claim(
        scope: CandidateStageScope,
        ownerId: String,
        now: Long = System.currentTimeMillis(),
        leaseDurationMs: Long = DEFAULT_LEASE_DURATION_MS,
        maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
        inputArtifactIdentity: String? = null
    ): CandidateStageClaim = database.withTransaction {
        val session = sessionDao.getById(scope.sessionId)
            ?: return@withTransaction CandidateStageClaim(CandidateStageClaimOutcome.INVALID_STATE)
        if (session.layoutRevision != scope.layoutRevision) {
            return@withTransaction CandidateStageClaim(CandidateStageClaimOutcome.INVALID_STATE)
        }
        if (session.completedAt != null || session.status in TERMINAL_SESSION_STATES) {
            return@withTransaction CandidateStageClaim(CandidateStageClaimOutcome.TERMINAL)
        }
        if (!stageIsEligible(scope, session.status, session.lastCompletedStage, ownerId, now)) {
            return@withTransaction CandidateStageClaim(CandidateStageClaimOutcome.INVALID_STATE)
        }
        if (scope.stage == STAGE_CANDIDATE_VERIFICATION) {
            val candidateId = scope.candidateId
                ?: return@withTransaction CandidateStageClaim(CandidateStageClaimOutcome.INVALID_STATE)
            if (leaseDao.otherLiveCandidateCount(
                    scope.sessionId,
                    candidateId,
                    scope.layoutRevision,
                    scope.stage,
                    now
                ) > 0
            ) {
                return@withTransaction CandidateStageClaim(CandidateStageClaimOutcome.BUSY_LIVE_LEASE)
            }
        }

        val expiresAt = now + leaseDurationMs
        val fresh = CouponProcessingStageLease(
            scopeKey = scope.scopeKey,
            sessionId = scope.sessionId,
            candidateId = scope.candidateId,
            layoutRevision = scope.layoutRevision,
            stage = scope.stage,
            ownerId = ownerId,
            state = STATE_ACTIVE,
            attemptCount = 1,
            leaseStartedAt = now,
            leaseExpiresAt = expiresAt,
            updatedAt = now
        )
        if (leaseDao.insert(fresh) != -1L) {
            insertAttemptEvent(
                scope,
                attempt = 1,
                startedAt = now,
                inputArtifactIdentity = inputArtifactIdentity
            )
            return@withTransaction CandidateStageClaim(CandidateStageClaimOutcome.ACQUIRED, 1)
        }

        val existing = leaseDao.get(scope.scopeKey, scope.layoutRevision, scope.stage)
            ?: return@withTransaction CandidateStageClaim(CandidateStageClaimOutcome.INVALID_STATE)
        if (existing.state == STATE_SUCCEEDED) {
            return@withTransaction CandidateStageClaim(CandidateStageClaimOutcome.TERMINAL)
        }
        if (existing.state == STATE_ACTIVE && existing.leaseExpiresAt > now) {
            return@withTransaction CandidateStageClaim(CandidateStageClaimOutcome.BUSY_LIVE_LEASE)
        }
        if (existing.attemptCount >= maxAttempts) {
            leaseDao.settleOwned(existing.scopeKey, existing.layoutRevision, existing.stage,
                existing.ownerId, STATE_FAILED, OUTCOME_FAILED_TERMINAL, "ATTEMPTS_EXHAUSTED", now)
            eventDao.complete(eventId(scope, existing.attemptCount), OUTCOME_FAILED_TERMINAL,
                "ATTEMPTS_EXHAUSTED", now)
            return@withTransaction CandidateStageClaim(
                CandidateStageClaimOutcome.ATTEMPTS_EXHAUSTED,
                existing.attemptCount
            )
        }
        val recoveredStale = existing.state == STATE_ACTIVE
        val updated = leaseDao.recoverOrRetryCas(
            scopeKey = scope.scopeKey,
            layoutRevision = scope.layoutRevision,
            stage = scope.stage,
            ownerId = ownerId,
            expectedUpdatedAt = existing.updatedAt,
            maxAttempts = maxAttempts,
            now = now,
            leaseExpiresAt = expiresAt
        )
        if (updated != 1) {
            return@withTransaction CandidateStageClaim(CandidateStageClaimOutcome.BUSY_LIVE_LEASE)
        }
        val attempt = existing.attemptCount + 1
        insertAttemptEvent(scope, attempt, now, inputArtifactIdentity)
        CandidateStageClaim(
            if (recoveredStale) CandidateStageClaimOutcome.RECOVERED_STALE_LEASE
            else CandidateStageClaimOutcome.ACQUIRED,
            attempt
        )
    }

    /**
     * Reserves the single full-image Gemma layout request for a revision.
     * The fixed stage key makes classification and recovery mutually exclusive;
     * the immutable first event records which request kind consumed it.
     */
    suspend fun claimLayoutGemmaOneShot(
        sessionId: String,
        layoutRevision: Int,
        ownerId: String,
        kind: LayoutGemmaRequestKind,
        now: Long = System.currentTimeMillis()
    ): CandidateStageClaim = claim(
        scope = CandidateStageScope(
            sessionId = sessionId,
            layoutRevision = layoutRevision,
            stage = STAGE_LAYOUT_FULL_IMAGE_GEMMA
        ),
        ownerId = ownerId,
        now = now,
        maxAttempts = 1,
        inputArtifactIdentity = kind.name
    )

    suspend fun settleLayoutGemmaOneShot(
        sessionId: String,
        layoutRevision: Int,
        ownerId: String,
        outcome: LayoutGemmaRequestOutcome,
        failureCode: String? = null,
        now: Long = System.currentTimeMillis()
    ): Boolean = settle(
        scope = CandidateStageScope(
            sessionId = sessionId,
            layoutRevision = layoutRevision,
            stage = STAGE_LAYOUT_FULL_IMAGE_GEMMA
        ),
        ownerId = ownerId,
        outcome = when (outcome) {
            LayoutGemmaRequestOutcome.SUCCEEDED -> CandidateStageTerminalOutcome.SUCCEEDED
            LayoutGemmaRequestOutcome.FAILED_SAFE,
            LayoutGemmaRequestOutcome.CANCELLED -> CandidateStageTerminalOutcome.REVIEWED
        },
        failureCode = failureCode,
        now = now
    )

    suspend fun settle(
        scope: CandidateStageScope,
        ownerId: String,
        outcome: String,
        failureCode: String? = null,
        now: Long = System.currentTimeMillis()
    ): Boolean = try {
        database.withTransaction {
            val lease = leaseDao.get(scope.scopeKey, scope.layoutRevision, scope.stage)
                ?: return@withTransaction false
            if (lease.ownerId != ownerId || lease.state != STATE_ACTIVE) {
                return@withTransaction false
            }
            val state = if (outcome == OUTCOME_SUCCESS) STATE_SUCCEEDED else STATE_FAILED
            if (leaseDao.settleOwned(
                    scope.scopeKey,
                    scope.layoutRevision,
                    scope.stage,
                    ownerId,
                    state,
                    outcome,
                    failureCode,
                    now
                ) != 1
            ) throw StageSettlementRejected
            if (eventDao.complete(
                    eventId(scope, lease.attemptCount), outcome, failureCode, now
                ) != 1
            ) throw StageSettlementRejected
            true
        }
    } catch (_: StageSettlementRejected) {
        false
    }

    suspend fun expireSessionAtDeadline(
        sessionId: String,
        layoutRevision: Int,
        now: Long,
        revokeLiveLeases: Boolean = false
    ): Boolean =
        database.withTransaction {
            if (!revokeLiveLeases && leaseDao.liveCount(sessionId, layoutRevision, now) > 0) {
                return@withTransaction false
            }
            leaseDao.activeForRevision(sessionId, layoutRevision).forEach { lease ->
                leaseDao.settleOwned(lease.scopeKey, lease.layoutRevision, lease.stage, lease.ownerId,
                    STATE_FAILED, OUTCOME_FAILED_TERMINAL, "SESSION_DEADLINE", now)
                eventDao.complete(
                    "${lease.scopeKey}:${lease.layoutRevision}:${lease.stage}:${lease.attemptCount}",
                    OUTCOME_FAILED_TERMINAL, "SESSION_DEADLINE", now
                )
            }
            sessionDao.settleTerminalIfNoLiveLease(
                sessionId, layoutRevision, "FAILED", "CANDIDATE_SESSION_DEADLINE_EXCEEDED",
                "Candidate processing exceeded the absolute deadline", "SESSION_DEADLINE", now
            ) == 1
        }

    suspend fun expireStageAttemptAtDeadline(
        scope: CandidateStageScope,
        expectedAttempt: Int,
        now: Long
    ): CandidateDeadlineExpiry = database.withTransaction {
        val session = sessionDao.getById(scope.sessionId)
            ?: return@withTransaction CandidateDeadlineExpiry(false)
        if (session.layoutRevision != scope.layoutRevision || session.completedAt != null ||
            session.status in TERMINAL_SESSION_STATES
        ) return@withTransaction CandidateDeadlineExpiry(false)
        val lease = leaseDao.get(scope.scopeKey, scope.layoutRevision, scope.stage)
            ?: return@withTransaction CandidateDeadlineExpiry(false)
        if (lease.state != STATE_ACTIVE || lease.attemptCount != expectedAttempt) {
            return@withTransaction CandidateDeadlineExpiry(false)
        }
        val failureCode = when (scope.stage) {
            STAGE_LAYOUT -> "LAYOUT_STAGE_DEADLINE_EXCEEDED"
            STAGE_CANDIDATE_VERIFICATION -> "CANDIDATE_STAGE_DEADLINE_EXCEEDED"
            else -> return@withTransaction CandidateDeadlineExpiry(false)
        }
        val candidate = if (scope.stage == STAGE_CANDIDATE_VERIFICATION) {
            val candidateId = scope.candidateId
                ?: return@withTransaction CandidateDeadlineExpiry(false)
            database.couponProcessingCandidateDao().get(scope.sessionId, candidateId)
                ?.takeIf {
                    it.status in ACTIVE_CANDIDATE_STATES &&
                        it.layoutRevision == scope.layoutRevision &&
                        it.selectedCouponId == null && it.supersededByCandidateId == null
                }
                ?: return@withTransaction CandidateDeadlineExpiry(false)
        } else null
        if (leaseDao.settleOwned(
                lease.scopeKey,
                lease.layoutRevision,
                lease.stage,
                lease.ownerId,
                STATE_FAILED,
                OUTCOME_FAILED_TERMINAL,
                failureCode,
                now
            ) != 1
        ) return@withTransaction CandidateDeadlineExpiry(false)
        check(eventDao.complete(
            eventId(scope, expectedAttempt),
            OUTCOME_FAILED_TERMINAL,
            failureCode,
            now
        ) == 1) { "Deadline attempted to settle an immutable stage event" }

        if (scope.stage == STAGE_LAYOUT) {
            sessionDao.update(
                session.copy(
                    status = "FAILED",
                    failureCode = failureCode,
                    failureReason = "Layout processing exceeded its stage deadline",
                    lastCompletedStage = "LAYOUT_FAILED",
                    processedItems = session.totalItems,
                    updatedAt = now,
                    completedAt = now
                )
            )
            CandidateDeadlineExpiry(true)
        } else {
            val candidateId = requireNotNull(scope.candidateId)
            database.couponProcessingCandidateDao().update(
                requireNotNull(candidate).copy(
                    status = "FAILED",
                    autoSaveEligible = false,
                    rejectionReason = failureCode,
                    bundleValidationDecision = "REJECT",
                    bundleValidationReason = failureCode,
                    updatedAt = now
                )
            )
            reconcileDeadlineTerminalState(
                scope.sessionId,
                scope.layoutRevision,
                failureCode,
                now
            )
            CandidateDeadlineExpiry(true, listOf(candidateId))
        }
    }

    suspend fun nextVerificationSequenceGeneration(
        sessionId: String,
        layoutRevision: Int,
        orderedCandidateIds: List<String>,
        now: Long = System.currentTimeMillis()
    ): Int? = database.withTransaction {
        val session = sessionDao.getById(sessionId) ?: return@withTransaction null
        if (session.layoutRevision != layoutRevision || session.completedAt != null ||
            session.status != "EXTRACTING" || session.lastCompletedStage != "LAYOUT_PERSISTED"
        ) return@withTransaction null
        val fingerprint = verificationSequenceFingerprint(layoutRevision, orderedCandidateIds)
        val events = eventDao.getForStage(
            sessionId,
            layoutRevision,
            STAGE_VERIFICATION_SEQUENCE_GENERATION
        )
        events.lastOrNull()?.takeIf { it.inputArtifactIdentity == fingerprint }?.let {
            return@withTransaction it.attempt
        }
        val generation = (events.maxOfOrNull { it.attempt } ?: 0) + 1
        eventDao.insert(
            CouponProcessingStageEvent(
                eventId = "$sessionId:$layoutRevision:$STAGE_VERIFICATION_SEQUENCE_GENERATION:$generation",
                scopeKey = sessionId,
                sessionId = sessionId,
                layoutRevision = layoutRevision,
                stage = STAGE_VERIFICATION_SEQUENCE_GENERATION,
                attempt = generation,
                outcome = "SCHEDULED",
                inputArtifactIdentity = fingerprint,
                startedAt = now
            )
        )
        generation
    }

    suspend fun expireVerificationSequenceAtDeadline(
        sessionId: String,
        layoutRevision: Int,
        expectedGeneration: Int,
        now: Long
    ): VerificationSequenceDeadlineExpiry = database.withTransaction {
        val session = sessionDao.getById(sessionId)
            ?: return@withTransaction VerificationSequenceDeadlineExpiry(
                VerificationSequenceDeadlineResolution.STALE
            )
        if (session.layoutRevision != layoutRevision || session.completedAt != null ||
            session.status != "EXTRACTING" || session.lastCompletedStage != "LAYOUT_PERSISTED"
        ) return@withTransaction VerificationSequenceDeadlineExpiry(
            VerificationSequenceDeadlineResolution.STALE
        )
        val latestGeneration = eventDao.getForStage(
            sessionId,
            layoutRevision,
            STAGE_VERIFICATION_SEQUENCE_GENERATION
        ).lastOrNull() ?: return@withTransaction VerificationSequenceDeadlineExpiry(
            VerificationSequenceDeadlineResolution.STALE
        )
        if (latestGeneration.attempt != expectedGeneration) {
            return@withTransaction VerificationSequenceDeadlineExpiry(
                VerificationSequenceDeadlineResolution.STALE
            )
        }
        val candidateDao = database.couponProcessingCandidateDao()
        val remaining = candidateDao.getForRevision(sessionId, layoutRevision)
            .filter {
                it.status in ACTIVE_CANDIDATE_STATES && it.cropArtifactUri != null &&
                    it.selectedCouponId == null && it.supersededByCandidateId == null
            }
            .sortedWith(
                compareBy<com.example.coupontracker.data.local.CouponProcessingCandidate> { it.pixelTop }
                    .thenBy { it.pixelLeft }
                    .thenBy { it.candidateId }
            )
        if (remaining.isEmpty()) {
            return@withTransaction VerificationSequenceDeadlineExpiry(
                VerificationSequenceDeadlineResolution.NO_REMAINING
            )
        }
        if (latestGeneration.inputArtifactIdentity != verificationSequenceFingerprint(
                layoutRevision,
                remaining.map { it.candidateId }
            )
        ) return@withTransaction VerificationSequenceDeadlineExpiry(
            VerificationSequenceDeadlineResolution.STALE
        )
        val activeVerificationLease = leaseDao.activeForRevision(sessionId, layoutRevision)
            .firstOrNull { lease ->
                lease.stage == STAGE_CANDIDATE_VERIFICATION &&
                    lease.candidateId in remaining.map { it.candidateId } &&
                    lease.leaseExpiresAt > now
            }
        if (activeVerificationLease != null) {
            return@withTransaction VerificationSequenceDeadlineExpiry(
                VerificationSequenceDeadlineResolution.DEFERRED_ACTIVE_ATTEMPT,
                listOfNotNull(activeVerificationLease.candidateId)
            )
        }
        val failureCode = "VERIFICATION_SEQUENCE_DEADLINE_EXCEEDED"
        val liveByCandidate = leaseDao.activeForRevision(sessionId, layoutRevision)
            .filter { it.stage == STAGE_CANDIDATE_VERIFICATION && it.candidateId != null }
            .associateBy { requireNotNull(it.candidateId) }
        remaining.forEach { candidate ->
            liveByCandidate[candidate.candidateId]?.let { lease ->
                if (leaseDao.settleOwned(
                        lease.scopeKey,
                        lease.layoutRevision,
                        lease.stage,
                        lease.ownerId,
                        STATE_FAILED,
                        OUTCOME_FAILED_TERMINAL,
                        failureCode,
                        now
                    ) == 1
                ) {
                    check(eventDao.complete(
                        "${lease.scopeKey}:${lease.layoutRevision}:${lease.stage}:${lease.attemptCount}",
                        OUTCOME_FAILED_TERMINAL,
                        failureCode,
                        now
                    ) == 1) { "Sequence deadline attempted to settle an immutable stage event" }
                }
            }
            candidateDao.update(
                candidate.copy(
                    status = "FAILED",
                    autoSaveEligible = false,
                    rejectionReason = failureCode,
                    bundleValidationDecision = "REJECT",
                    bundleValidationReason = failureCode,
                    updatedAt = now
                )
            )
        }
        reconcileDeadlineTerminalState(
            sessionId,
            layoutRevision,
            failureCode,
            now
        )
        VerificationSequenceDeadlineExpiry(
            VerificationSequenceDeadlineResolution.APPLIED,
            remaining.map { it.candidateId }
        )
    }

    private suspend fun reconcileDeadlineTerminalState(
        sessionId: String,
        layoutRevision: Int,
        failureReason: String,
        now: Long
    ) {
        val session = sessionDao.getById(sessionId) ?: return
        val candidates = database.couponProcessingCandidateDao()
            .getForRevision(sessionId, layoutRevision)
        if (candidates.any { it.status !in TERMINAL_CANDIDATE_STATES }) return
        val committed = candidates.count { it.status in COMMITTED_CANDIDATE_STATES }
        val failedWithoutCommit = committed == 0 && session.rolloutMode != "SHADOW"
        sessionDao.settleActiveSessionCas(
            sessionId,
            layoutRevision,
            if (failedWithoutCommit) "FAILED" else "COMPLETED",
            committed,
            0,
            session.totalItems,
            if (failedWithoutCommit) "NO_TRUSTED_CANDIDATE" else "CANDIDATE_PROCESSING_COMPLETE",
            if (failedWithoutCommit) "NO_TRUSTED_CANDIDATE" else null,
            if (failedWithoutCommit) failureReason.take(500) else null,
            now,
            now
        )
    }

    private fun verificationSequenceFingerprint(
        layoutRevision: Int,
        orderedCandidateIds: List<String>
    ): String = "revision=$layoutRevision;remaining=${orderedCandidateIds.joinToString(",")}"

    private suspend fun insertAttemptEvent(
        scope: CandidateStageScope,
        attempt: Int,
        startedAt: Long,
        inputArtifactIdentity: String? = null
    ) {
        eventDao.insert(
            CouponProcessingStageEvent(
                eventId = eventId(scope, attempt),
                scopeKey = scope.scopeKey,
                sessionId = scope.sessionId,
                candidateId = scope.candidateId,
                layoutRevision = scope.layoutRevision,
                stage = scope.stage,
                attempt = attempt,
                outcome = OUTCOME_RUNNING,
                inputArtifactIdentity = inputArtifactIdentity,
                startedAt = startedAt
            )
        )
    }

    private suspend fun stageIsEligible(
        scope: CandidateStageScope,
        sessionStatus: String,
        lastCompletedStage: String,
        ownerId: String,
        now: Long
    ): Boolean {
        return when (scope.stage) {
        "SOURCE_PERSIST" -> sessionStatus in setOf("ACCEPTED", "PROPOSING") &&
            lastCompletedStage in setOf("ACCEPTED", "SOURCE_RETRY_PENDING", "SOURCE_PERSIST_RUNNING")
        "LAYOUT" -> sessionStatus == "AWAITING_LAYOUT" &&
            lastCompletedStage in setOf("SOURCE_NORMALIZED", "LAYOUT_RETRY_PENDING", "LAYOUT_RUNNING")
        STAGE_LAYOUT_FULL_IMAGE_GEMMA -> sessionStatus == "AWAITING_LAYOUT" &&
            lastCompletedStage in setOf("SOURCE_NORMALIZED", "LAYOUT_RETRY_PENDING", "LAYOUT_RUNNING")
        "CANDIDATE_VERIFICATION" -> {
            val candidateId = scope.candidateId ?: return false
            val candidate = database.couponProcessingCandidateDao().get(scope.sessionId, candidateId)
                ?: return false
            candidate.layoutRevision == scope.layoutRevision &&
                candidate.supersededByCandidateId == null &&
                candidate.status in setOf("SELECTED", "EXTRACTING", "VALIDATED")
        }
        "HYBRID_FIELD_GEMMA" -> {
            val id = scope.candidateId ?: return false
            val candidate = database.couponProcessingCandidateDao().get(scope.sessionId, id) ?: return false
            candidate.layoutRevision == scope.layoutRevision &&
                candidate.ownershipSource == com.example.coupontracker.extraction.candidate.HybridCandidateAdapter.SOURCE &&
                candidate.supersededByCandidateId == null && candidate.selectedCouponId == null &&
                candidate.status in ACTIVE_CANDIDATE_STATES && candidate.boundaryValidated && !candidate.ownershipAmbiguous &&
                sessionDao.getById(scope.sessionId)?.rolloutMode == "AUTHORITATIVE_REVIEW_ONLY" &&
                leaseDao.ownedActiveCount(scope.scopeKey, scope.layoutRevision, STAGE_CANDIDATE_VERIFICATION, ownerId, now) == 1 &&
                leaseDao.get(scope.sessionId, scope.layoutRevision, STAGE_LAYOUT_FULL_IMAGE_GEMMA) == null &&
                // Preserve legacy session reservations and never reacquire a spent crop after restart.
                leaseDao.get(scope.sessionId, scope.layoutRevision, scope.stage) == null &&
                leaseDao.get(scope.scopeKey, scope.layoutRevision, scope.stage) == null
        }
        "GEMMA_FIELD_PREFLIGHT", "GEMMA_FIELD_RECOVERY" ->
            database.couponProcessingCandidateDao()
                .getForRevision(scope.sessionId, scope.layoutRevision)
                .any {
                    it.supersededByCandidateId == null &&
                        it.status in setOf("SELECTED", "EXTRACTING", "VALIDATED")
                }
        else -> false
        }
    }

    private fun eventId(scope: CandidateStageScope, attempt: Int): String =
        "${scope.scopeKey}:${scope.layoutRevision}:${scope.stage}:$attempt"

    companion object {
        const val DEFAULT_LEASE_DURATION_MS = 10 * 60 * 1000L
        const val DEFAULT_MAX_ATTEMPTS = 3
        const val OUTCOME_RUNNING = "RUNNING"
        const val OUTCOME_SUCCESS = "SUCCESS"
        const val OUTCOME_RETRYABLE_FAILURE = "RETRYABLE_FAILURE"
        const val OUTCOME_FAILED = "FAILED"
        const val OUTCOME_FAILED_TERMINAL = "FAILED_TERMINAL"
        private const val STATE_ACTIVE = "ACTIVE"
        private const val STATE_SUCCEEDED = "SUCCEEDED"
        private const val STATE_FAILED = "FAILED"
        private const val STAGE_LAYOUT = "LAYOUT"
        private const val STAGE_LAYOUT_FULL_IMAGE_GEMMA = "LAYOUT_FULL_IMAGE_GEMMA"
        private const val STAGE_CANDIDATE_VERIFICATION = "CANDIDATE_VERIFICATION"
        private const val STAGE_VERIFICATION_SEQUENCE_GENERATION =
            "VERIFICATION_SEQUENCE_GENERATION"
        private val ACTIVE_CANDIDATE_STATES = setOf("SELECTED", "EXTRACTING")
        private val COMMITTED_CANDIDATE_STATES = setOf("AUTO_SAVED", "COMMITTED")
        private val TERMINAL_CANDIDATE_STATES = COMMITTED_CANDIDATE_STATES + setOf(
            "VALIDATED", "REVIEW_REQUIRED", "PARTIAL_ONLY", "REJECTED", "FAILED"
        )
        private val TERMINAL_SESSION_STATES = setOf("COMPLETED", "FAILED")
    }

    private object StageSettlementRejected : RuntimeException() {
        override fun fillInStackTrace(): Throwable = this
    }
}
