package com.example.coupontracker.data.processing

import androidx.room.withTransaction
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.data.local.CouponProcessingStageEvent
import com.example.coupontracker.data.local.CouponProcessingStageEventDao
import com.example.coupontracker.data.local.CouponProcessingStageLease
import com.example.coupontracker.data.local.CouponProcessingStageLeaseDao
import com.example.coupontracker.data.local.CouponProcessingSessionDao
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
    ): T? = database.withTransaction {
        val session = sessionDao.getById(scope.sessionId) ?: return@withTransaction null
        if (session.layoutRevision != scope.layoutRevision || session.completedAt != null ||
            session.status in TERMINAL_SESSION_STATES ||
            leaseDao.ownedActiveCount(
                scope.scopeKey, scope.layoutRevision, scope.stage, ownerId, now
            ) != 1
        ) return@withTransaction null
        val completed = mutation()
        val finishedAt = System.currentTimeMillis()
        val state = if (completed.outcome == CandidateStageTerminalOutcome.FAILED_TERMINAL) {
            STATE_FAILED
        } else if (completed.outcome == CandidateStageTerminalOutcome.RETRYABLE_FAILURE) {
            STATE_FAILED
        } else {
            STATE_SUCCEEDED
        }
        if (leaseDao.settleOwned(
                scope.scopeKey, scope.layoutRevision, scope.stage, ownerId, state,
                completed.outcome.persisted, completed.failureCode, finishedAt
            ) != 1
        ) return@withTransaction null
        val lease = requireNotNull(leaseDao.get(scope.scopeKey, scope.layoutRevision, scope.stage))
        check(eventDao.complete(
            eventId(scope, lease.attemptCount), completed.outcome.persisted,
            completed.failureCode, finishedAt
        ) == 1) { "Owned stage event was already settled" }
        completed.value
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
        maxAttempts: Int = DEFAULT_MAX_ATTEMPTS
    ): CandidateStageClaim = database.withTransaction {
        val session = sessionDao.getById(scope.sessionId)
            ?: return@withTransaction CandidateStageClaim(CandidateStageClaimOutcome.INVALID_STATE)
        if (session.layoutRevision != scope.layoutRevision) {
            return@withTransaction CandidateStageClaim(CandidateStageClaimOutcome.INVALID_STATE)
        }
        if (session.completedAt != null || session.status in TERMINAL_SESSION_STATES) {
            return@withTransaction CandidateStageClaim(CandidateStageClaimOutcome.TERMINAL)
        }
        if (!stageIsEligible(scope, session.status, session.lastCompletedStage)) {
            return@withTransaction CandidateStageClaim(CandidateStageClaimOutcome.INVALID_STATE)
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
            insertAttemptEvent(scope, attempt = 1, startedAt = now)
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
            return@withTransaction CandidateStageClaim(CandidateStageClaimOutcome.ATTEMPTS_EXHAUSTED)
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
        insertAttemptEvent(scope, attempt, now)
        CandidateStageClaim(
            if (recoveredStale) CandidateStageClaimOutcome.RECOVERED_STALE_LEASE
            else CandidateStageClaimOutcome.ACQUIRED,
            attempt
        )
    }

    suspend fun settle(
        scope: CandidateStageScope,
        ownerId: String,
        outcome: String,
        failureCode: String? = null,
        now: Long = System.currentTimeMillis()
    ): Boolean = database.withTransaction {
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
        ) return@withTransaction false
        eventDao.complete(eventId(scope, lease.attemptCount), outcome, failureCode, now) == 1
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

    private suspend fun insertAttemptEvent(
        scope: CandidateStageScope,
        attempt: Int,
        startedAt: Long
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
                startedAt = startedAt
            )
        )
    }

    private suspend fun stageIsEligible(
        scope: CandidateStageScope,
        sessionStatus: String,
        lastCompletedStage: String
    ): Boolean {
        return when (scope.stage) {
        "SOURCE_PERSIST" -> sessionStatus in setOf("ACCEPTED", "PROPOSING") &&
            lastCompletedStage in setOf("ACCEPTED", "SOURCE_RETRY_PENDING", "SOURCE_PERSIST_RUNNING")
        "LAYOUT" -> sessionStatus == "AWAITING_LAYOUT" &&
            lastCompletedStage in setOf("SOURCE_NORMALIZED", "LAYOUT_RETRY_PENDING", "LAYOUT_RUNNING")
        "CANDIDATE_VERIFICATION" -> {
            val candidateId = scope.candidateId ?: return false
            val candidate = database.couponProcessingCandidateDao().get(scope.sessionId, candidateId)
                ?: return false
            candidate.layoutRevision == scope.layoutRevision &&
                candidate.supersededByCandidateId == null &&
                candidate.status in setOf("SELECTED", "EXTRACTING", "VALIDATED")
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
        private val TERMINAL_SESSION_STATES = setOf("COMPLETED", "FAILED")
    }
}
