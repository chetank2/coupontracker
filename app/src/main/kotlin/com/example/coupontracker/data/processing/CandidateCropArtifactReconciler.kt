package com.example.coupontracker.data.processing

import android.content.Context
import android.net.Uri
import com.example.coupontracker.data.local.CouponProcessingCandidateDao
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Deletes abandoned candidate crops without crossing the owning session/revision boundary. */
class CandidateCropArtifactReconciler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val candidateDao: CouponProcessingCandidateDao
) {
    suspend fun reconcile(
        sessionId: String,
        layoutRevision: Int,
        now: Long = System.currentTimeMillis(),
        graceMs: Long = DEFAULT_GRACE_MS
    ): Int = withContext(Dispatchers.IO) {
        if (!sessionId.matches(SAFE_ID) || layoutRevision < 0 || graceMs < 0) return@withContext 0
        val root = revisionRoot(context.filesDir, sessionId, layoutRevision)
        val canonicalRoot = runCatching { root.canonicalFile }.getOrNull() ?: return@withContext 0
        if (!canonicalRoot.isDirectory) return@withContext 0
        val referenced = candidateDao.cropArtifactUrisForRevision(sessionId, layoutRevision)
            .mapNotNull(::fileFromUri)
            .mapNotNull { runCatching { it.canonicalFile }.getOrNull() }
            .filter { it.parentFile == canonicalRoot }
            .toSet()
        canonicalRoot.listFiles().orEmpty().count { file ->
            file.isFile && file.extension.lowercase() in setOf("jpg", "png") &&
                file.canonicalFile !in referenced && now - file.lastModified() >= graceMs &&
                file.delete()
        }
    }

    companion object {
        const val DEFAULT_GRACE_MS = 5 * 60 * 1000L
        private val SAFE_ID = Regex("[A-Za-z0-9._-]+")

        fun revisionRoot(filesDir: File, sessionId: String, layoutRevision: Int): File =
            File(filesDir, "candidate_crops/$sessionId/r$layoutRevision")

        private fun fileFromUri(uri: String): File? = runCatching {
            Uri.parse(uri).takeIf { it.scheme == "file" }?.path?.let(::File)
        }.getOrNull()
    }
}
