package com.example.coupontracker.domain.usecase

import android.content.Context
import android.net.Uri
import com.example.coupontracker.data.local.CouponProcessingCandidateDao
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.data.local.CouponProcessingStageLeaseDao
import com.example.coupontracker.data.processing.CandidateCropArtifactReconciler
import com.example.coupontracker.data.processing.CandidateStageLeaseCoordinator
import com.example.coupontracker.worker.CandidateVerificationWorkScheduler
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject

/** Reconstructs verification work from the durable SELECTED candidate intent. */
class RecoverSelectedCandidateVerificationUseCase @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sessionDao: CouponProcessingSessionDao,
    private val candidateDao: CouponProcessingCandidateDao,
    private val leaseDao: CouponProcessingStageLeaseDao,
    private val cropReconciler: CandidateCropArtifactReconciler,
    private val verificationScheduler: CandidateVerificationWorkScheduler
) {
    suspend operator fun invoke(sessionId: String): Int {
        val session = sessionDao.getById(sessionId) ?: return 0
        if (!session.pipelineVersion.startsWith("candidate-") ||
            session.effectiveMode !in AUTHORITATIVE_MODES ||
            session.status !in RECONCILABLE_STATUSES
        ) return 0
        cropReconciler.reconcile(sessionId, session.layoutRevision)
        if (session.status != "EXTRACTING" || session.completedAt != null) return 0
        val now = System.currentTimeMillis()
        val selected = candidateDao.getForRevision(sessionId, session.layoutRevision).filter {
            val recoverableState = it.status == "SELECTED" ||
                (it.status == "EXTRACTING" &&
                    it.updatedAt <= now - CandidateStageLeaseCoordinator.DEFAULT_LEASE_DURATION_MS)
            recoverableState && it.supersededByCandidateId == null &&
                it.selectedCouponId == null && it.cropArtifactUri?.let(::isReadable) == true &&
                leaseDao.liveCandidateCount(
                    sessionId,
                    it.candidateId,
                    session.layoutRevision,
                    STAGE,
                    now
                ) == 0
        }
        return verificationScheduler.enqueueChain(selected, session.pipelineVersion)
    }

    private fun isReadable(value: String): Boolean = runCatching {
        val uri = Uri.parse(value)
        if (uri.scheme == "file") {
            uri.path?.let(::File)?.let { it.isFile && it.canRead() && it.length() > 0L } == true
        } else {
            context.contentResolver.openInputStream(uri).use { it?.read() != -1 }
        }
    }.getOrDefault(false)

    private companion object {
        const val STAGE = "CANDIDATE_VERIFICATION"
        val RECONCILABLE_STATUSES = setOf("REVIEW_REQUIRED", "FAILED", "EXTRACTING")
        val AUTHORITATIVE_MODES = setOf(
            "AUTHORITATIVE_REVIEW_ONLY",
            "AUTHORITATIVE_SINGLE",
            "AUTHORITATIVE_MULTI"
        )
    }
}
