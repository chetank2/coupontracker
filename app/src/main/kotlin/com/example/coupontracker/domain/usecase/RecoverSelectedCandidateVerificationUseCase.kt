package com.example.coupontracker.domain.usecase

import android.content.Context
import android.net.Uri
import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.coupontracker.data.local.CouponProcessingCandidateDao
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.data.local.CouponProcessingStageLeaseDao
import com.example.coupontracker.data.processing.CandidateCropArtifactReconciler
import com.example.coupontracker.data.processing.CandidateStageLeaseCoordinator
import com.example.coupontracker.worker.CandidateVerificationWorker
import com.example.coupontracker.worker.ProcessingWorkIdentity
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/** Reconstructs verification work from the durable SELECTED candidate intent. */
class RecoverSelectedCandidateVerificationUseCase @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sessionDao: CouponProcessingSessionDao,
    private val candidateDao: CouponProcessingCandidateDao,
    private val leaseDao: CouponProcessingStageLeaseDao,
    private val cropReconciler: CandidateCropArtifactReconciler,
    private val workManager: WorkManager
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
        selected.forEach { candidate ->
            val request = OneTimeWorkRequestBuilder<CandidateVerificationWorker>()
                .setInputData(
                    workDataOf(
                        CandidateVerificationWorker.KEY_SESSION_ID to sessionId,
                        CandidateVerificationWorker.KEY_CANDIDATE_ID to candidate.candidateId,
                        CandidateVerificationWorker.KEY_CROP_ARTIFACT_URI to candidate.cropArtifactUri
                    )
                )
                .setBackoffCriteria(BackoffPolicy.LINEAR, 30L, TimeUnit.SECONDS)
                .build()
            workManager.enqueueUniqueWork(
                ProcessingWorkIdentity.candidateVerification(
                    sessionId,
                    candidate.candidateId,
                    session.pipelineVersion,
                    session.layoutRevision
                ),
                ExistingWorkPolicy.KEEP,
                request
            )
        }
        return selected.size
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
