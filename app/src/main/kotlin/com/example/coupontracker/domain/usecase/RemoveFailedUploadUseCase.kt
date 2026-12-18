package com.example.coupontracker.domain.usecase

import androidx.room.withTransaction
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.data.local.CouponIntakeItem
import com.example.coupontracker.data.processing.FailedUploadArtifactCleaner
import com.example.coupontracker.domain.processing.CouponProcessingSnapshot
import javax.inject.Inject
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

internal data class FailedUploadKey(val id: String, val status: String, val revision: Int, val updatedAt: Long)

internal data class FailedUploadPreview(
    val key: FailedUploadKey,
    val links: List<CouponIntakeItem>,
    val sameSourceRetained: Boolean,
    val intakeItemKey: String? = null,
)

class RemoveFailedUploadUseCase @Inject constructor(
    private val db: CouponDatabase,
    private val cleaner: FailedUploadArtifactCleaner,
) {
    private val sessions get() = db.couponProcessingSessionDao()
    private val intake get() = db.couponIntakeDao()

    internal suspend fun prepare(
        key: FailedUploadKey,
        editableCount: (CouponProcessingSnapshot) -> Int,
    ): FailedUploadPreview? = db.withTransaction { eligible(key, editableCount) }

    private suspend fun eligible(
        key: FailedUploadKey,
        editableCount: (CouponProcessingSnapshot) -> Int,
    ): FailedUploadPreview? {
        // Use the same visibility queries as Home, including suppression of obsolete Gallery failures.
        val (id, status, revision, updatedAt) = key
        val actions = sessions.observeAuthoritativeActionRequiredSessions().first()
        val row = actions.singleOrNull { it.sessionId == id } ?: return null
        if (!row.pipelineVersion.startsWith("candidate-") || row.status != status ||
            row.layoutRevision != revision || row.updatedAt != updatedAt || row.persistedCouponCount != 0 ||
            sessions.hasLiveUploadLease(id, System.currentTimeMillis())
        ) return null
        val hash = row.sourceContentHash
        if (hash != null) {
            val visible = (sessions.observeAuthoritativeLiveSessions().first() + actions)
                .filter { it.sourceContentHash == hash && it.pipelineVersion.startsWith("candidate-") }
                .maxWith(compareBy({ it.updatedAt }, { it.createdAt }))
            if (visible.sessionId != id) return null
        }

        val candidates = db.couponProcessingCandidateDao().getForSession(id)
        if (candidates.any { it.selectedCouponId != null || it.status in setOf("COMMITTED", "AUTO_SAVED") }) return null
        val active = candidates.filter { it.layoutRevision == revision }
        val snapshot = CouponProcessingSnapshot(
            row, active,
            active.flatMap { db.couponCandidateFieldEvidenceDao().getForCandidate(id, it.candidateId) },
            active.flatMap { db.couponCandidateBoundaryEvidenceDao().getForCandidate(id, it.candidateId) },
        )
        if (editableCount(snapshot) != 0) return null

        val links = intake.linkedItems(id)
        if (row.intakeItemKey != null && links.none { it.idempotencyKey == row.intakeItemKey }) return null
        for (item in links) {
            if (item.status != "SUBMITTED" || item.durableUri.isNullOrBlank()) return null
            val owner = sessions.getByIntakeItemKey(item.idempotencyKey)
            if (owner != null && owner.sessionId != id) return null
        }
        for (batchId in links.map { it.batchId }.distinct()) {
            val batch = intake.getBatch(batchId) ?: return null
            if (batch.status !in setOf("COMPLETED", "PARTIAL_FAILURE") || batch.completedAt == null ||
                batch.claimToken != null || batch.claimExpiresAt != null || batch.claimedAt != null ||
                intake.getItems(batchId).any {
                    it.status != "FAILED" && (it.status != "SUBMITTED" || it.sessionId == null)
                }
            ) return null
        }
        return FailedUploadPreview(key, links, hash != null && sessions.hasOtherUpload(id, hash), row.intakeItemKey)
    }

    internal enum class Outcome { CHANGED, REMOVED, CLEANUP_PENDING }

    internal suspend fun confirm(
        preview: FailedUploadPreview,
        editableCount: (CouponProcessingSnapshot) -> Int,
    ): Outcome {
        val (id, status, revision, updatedAt) = preview.key
        val removed = db.withTransaction {
            if (eligible(preview.key, editableCount) != preview) return@withTransaction false
            check(intake.deleteSubmittedLinks(id) == preview.links.size)
            preview.links.map { it.batchId }.distinct().forEach { intake.deleteEmptyBatch(it) }
            // These eight DAO operations are scoped to an exact session, independent of retention mode.
            with(sessions) {
                deleteShadowFieldEvidence(id)
                deleteShadowCandidateOcrSpans(id)
                deleteShadowBoundaryEvidence(id)
                deleteShadowGlobalOcrSpans(id)
                deleteShadowLayoutSnapshots(id)
                deleteShadowStageEvents(id)
                deleteShadowStageLeases(id)
                deleteShadowCandidates(id)
                check(deleteFailedUpload(id, revision, updatedAt, status) == 1)
            }
            true
        }
        if (!removed) return Outcome.CHANGED
        return withContext(NonCancellable) { finishCleanup(preview) }
    }

    internal suspend fun finishCleanup(preview: FailedUploadPreview): Outcome =
        if (cleaner.remove(preview.key.id, preview.links)) Outcome.REMOVED else Outcome.CLEANUP_PENDING
}
