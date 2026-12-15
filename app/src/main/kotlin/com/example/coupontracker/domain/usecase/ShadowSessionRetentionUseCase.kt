package com.example.coupontracker.domain.usecase

import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.data.local.ShadowSessionRetentionRow
import com.example.coupontracker.data.local.ShadowRetentionConflictException
import com.example.coupontracker.data.processing.CandidateSourceArtifactStore
import com.example.coupontracker.data.processing.ShadowSessionArtifactCleaner
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ShadowRetentionPlan(
    val targetCount: Int,
    val selectedCouponLinkCount: Int,
    val sharedArtifactReferenceCount: Int,
    val sessionIds: List<String>,
    val exactTargetSessionIds: List<String>,
    val exactTargetDigest: String
)

data class ShadowPurgeConfirmation(
    val sortedSessionIds: List<String>,
    val identityDigest: String
)

data class ShadowRetentionResult(
    val plannedCount: Int,
    val deletedCount: Int,
    val releasedSourceSessionCount: Int,
    val deletedCropCount: Int,
    val sharedArtifactSkipCount: Int
)

class ShadowRetentionSafetyException(message: String) : IllegalStateException(message)

object ShadowTargetIdentity {
    fun sorted(sessionIds: Collection<String>): List<String> = sessionIds.distinct().sorted()

    fun digest(sortedSessionIds: List<String>): String {
        require(sortedSessionIds == sorted(sortedSessionIds)) {
            "SHADOW target identity must be sorted and unique"
        }
        val bytes = MessageDigest.getInstance("SHA-256").digest(
            sortedSessionIds.joinToString(separator = "") { id -> "${id.length}:$id" }
                .toByteArray(Charsets.UTF_8)
        )
        return bytes.joinToString("") { byte -> "%02x".format(byte) }
    }
}

object ShadowSessionRetentionPolicy {
    const val MAX_RETAINED = 100
    const val TERMINAL_RETENTION_MS = 72 * 60 * 60 * 1_000L
    const val NONTERMINAL_STALE_MS = 30 * 60 * 1_000L

    fun select(rows: List<ShadowSessionRetentionRow>, now: Long): List<String> = rows
        .sortedWith(compareByDescending<ShadowSessionRetentionRow> { it.session.updatedAt }
            .thenByDescending { it.session.sessionId })
        .drop(MAX_RETAINED)
        .filter { row ->
            if (row.selectedCouponLinkCount != 0) return@filter false
            val terminal = row.session.status in setOf("COMPLETED", "FAILED") ||
                row.session.completedAt != null
            val referenceTime = row.session.completedAt ?: row.session.updatedAt
            if (terminal) {
                referenceTime < now - TERMINAL_RETENTION_MS
            } else {
                row.session.updatedAt < now - NONTERMINAL_STALE_MS && row.liveLeaseCount == 0
            }
        }
        .map { it.session.sessionId }
}

@Singleton
class ShadowSessionRetentionUseCase @Inject constructor(
    private val sessionDao: CouponProcessingSessionDao,
    private val sourceArtifactStore: CandidateSourceArtifactStore,
    private val artifactCleaner: ShadowSessionArtifactCleaner
) {
    private val mutex = Mutex()

    suspend fun preview(now: Long = System.currentTimeMillis()): ShadowRetentionPlan {
        val rows = sessionDao.shadowRetentionRows(now)
        val exactTargetSessionIds = ShadowTargetIdentity.sorted(
            rows.map { it.session.sessionId }
        )
        val targetIds = exactTargetSessionIds.toSet()
        val internalOwners = targetIds.flatMapTo(mutableSetOf()) { sessionId ->
            listOf("session:$sessionId", "candidate:$sessionId")
        }
        val artifactUris = rows.flatMap { row ->
            listOfNotNull(
                row.session.sourceUri,
                row.session.originalSourceUri,
                row.session.normalizedSourceUri
            ) + sessionDao.shadowCropUris(row.session.sessionId)
        }.distinct()
        val sharedReferences = artifactUris.sumOf { uri ->
            sessionDao.artifactReferenceOwners(uri).count { it !in internalOwners }
        }
        return ShadowRetentionPlan(
            targetCount = rows.size,
            selectedCouponLinkCount = rows.sumOf { it.selectedCouponLinkCount },
            sharedArtifactReferenceCount = sharedReferences,
            sessionIds = ShadowSessionRetentionPolicy.select(rows, now),
            exactTargetSessionIds = exactTargetSessionIds,
            exactTargetDigest = ShadowTargetIdentity.digest(exactTargetSessionIds)
        )
    }

    suspend operator fun invoke(now: Long = System.currentTimeMillis()): ShadowRetentionResult =
        mutex.withLock {
            val plan = preview(now)
            validatePreflight(plan)
            deletePlan(plan, now, explicitPurge = false)
        }

    /** One-time operator-authorized purge; never called by automatic maintenance. */
    suspend fun purgeConfirmedTarget(
        confirmation: ShadowPurgeConfirmation,
        now: Long = System.currentTimeMillis()
    ): ShadowRetentionResult = mutex.withLock {
        if (confirmation.sortedSessionIds.isEmpty()) throw ShadowRetentionSafetyException(
            "Confirmed SHADOW target must not be empty"
        )
        val canonicalIds = ShadowTargetIdentity.sorted(confirmation.sortedSessionIds)
        if (canonicalIds != confirmation.sortedSessionIds) throw ShadowRetentionSafetyException(
            "Confirmed SHADOW target IDs are not sorted and unique"
        )
        if (ShadowTargetIdentity.digest(canonicalIds) != confirmation.identityDigest) {
            throw ShadowRetentionSafetyException("Confirmed SHADOW target digest is invalid")
        }
        val preview = preview(now)
        if (preview.exactTargetSessionIds != canonicalIds ||
            preview.exactTargetDigest != confirmation.identityDigest
        ) throw ShadowRetentionSafetyException("SHADOW purge target identity changed")
        validatePreflight(preview)
        deletePlan(preview.copy(sessionIds = canonicalIds), now, explicitPurge = true)
    }

    private fun validatePreflight(plan: ShadowRetentionPlan) {
        if (plan.selectedCouponLinkCount != 0) throw ShadowRetentionSafetyException(
            "Shadow retention aborted because a candidate links a saved coupon"
        )
        if (plan.sharedArtifactReferenceCount != 0) throw ShadowRetentionSafetyException(
            "Shadow retention aborted because artifacts are referenced outside SHADOW targets"
        )
    }

    private suspend fun deletePlan(
        plan: ShadowRetentionPlan,
        now: Long,
        explicitPurge: Boolean
    ): ShadowRetentionResult {
        if (plan.sessionIds.isEmpty()) {
            return ShadowRetentionResult(plan.targetCount, 0, 0, 0, 0)
        }
        val deleted = try {
            sessionDao.deleteRetainedShadowSessions(
                sessionIds = plan.sessionIds,
                terminalCutoff = now - ShadowSessionRetentionPolicy.TERMINAL_RETENTION_MS,
                nonterminalCutoff = now - ShadowSessionRetentionPolicy.NONTERMINAL_STALE_MS,
                now = now,
                explicitPurge = explicitPurge,
                requireExactTargetIdentity = explicitPurge
            )
        } catch (conflict: ShadowRetentionConflictException) {
            throw ShadowRetentionSafetyException(requireNotNull(conflict.message))
        }
        var releasedSources = 0
        var deletedCrops = 0
        var sharedSkips = 0
        deleted.artifacts.forEach { artifacts ->
            val sourceShared = artifacts.sourceUris.any {
                sessionDao.artifactReferenceOwners(it).isNotEmpty()
            }
            if (sourceShared) {
                sharedSkips++
            } else {
                val deletedSources = sourceArtifactStore.releaseOwned(
                    artifacts.sessionId,
                    artifacts.sourceUris
                )
                if (deletedSources > 0) releasedSources++
            }
            val unsharedCrops = artifacts.cropUris.filter { uri ->
                val shared = sessionDao.artifactReferenceOwners(uri).isNotEmpty()
                if (shared) sharedSkips++
                !shared
            }
            deletedCrops += artifactCleaner.deleteOwnedCrops(
                artifacts.sessionId,
                unsharedCrops
            )
        }
        return ShadowRetentionResult(
            plannedCount = plan.targetCount,
            deletedCount = deleted.sessionIds.size,
            releasedSourceSessionCount = releasedSources,
            deletedCropCount = deletedCrops,
            sharedArtifactSkipCount = sharedSkips
        )
    }
}
