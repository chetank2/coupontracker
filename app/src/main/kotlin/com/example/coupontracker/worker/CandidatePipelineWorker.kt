package com.example.coupontracker.worker

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.util.ImageMetadataExtractor
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Intake-only worker. It makes the original source durable before any OCR or
 * model runs, records its stable identity, then delegates topology resolution.
 */
@HiltWorker
class CandidatePipelineWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val sessionDao: CouponProcessingSessionDao
) : CoroutineWorker(appContext, workerParams) {
    override suspend fun doWork(): Result {
        val sessionId = inputData.getString(KEY_SESSION_ID) ?: return Result.failure()
        var session = sessionDao.getById(sessionId) ?: return Result.success()
        if (session.status in TERMINAL_STATUSES) return Result.success()
        if (session.status == "AWAITING_LAYOUT" && session.lastCompletedStage == "SOURCE_NORMALIZED") {
            enqueueLayout(sessionId, session.pipelineVersion)
            return Result.success()
        }
        val claimTime = System.currentTimeMillis()
        val claimed = sessionDao.claimStage(
            sessionId = sessionId,
            readyStatus = "ACCEPTED",
            readyStages = listOf("ACCEPTED", "SOURCE_RETRY_PENDING"),
            runningStatus = "PROPOSING",
            runningStage = "SOURCE_PERSIST_RUNNING",
            now = claimTime,
            staleBefore = CandidateStageLeasePolicy.staleBefore(claimTime)
        )
        if (claimed != 1) return Result.retry()
        session = sessionDao.getById(sessionId) ?: return Result.success()

        return runCatching {
            val originalUri = requireNotNull(session.sourceUri)
            val timestampEvidence = ImageMetadataExtractor.extractCaptureTimestampEvidence(
                applicationContext,
                Uri.parse(originalUri)
            )
            val durable = persistOriginal(sessionId, originalUri)
            val now = System.currentTimeMillis()
            val resolvedTimestamp = CandidateIntakeTimestampPolicy.resolve(session, timestampEvidence)
            sessionDao.update(
                session.copy(
                    sourceUri = durable.uri,
                    sourceWidth = durable.width,
                    sourceHeight = durable.height,
                    sourceOrientation = durable.orientationDegrees,
                    sourceContentHash = durable.sha256,
                    captureTimestamp = resolvedTimestamp.timestamp,
                    timestampSource = resolvedTimestamp.source,
                    timestampConfidence = resolvedTimestamp.confidence,
                    status = "AWAITING_LAYOUT",
                    lastCompletedStage = "SOURCE_NORMALIZED",
                    updatedAt = now
                )
            )
            enqueueLayout(sessionId, session.pipelineVersion)
            Result.success()
        }.getOrElse { error ->
            val now = System.currentTimeMillis()
            when (CandidateWorkerFailurePolicy.afterFailure(runAttemptCount)) {
                CandidateWorkerFailureAction.RETRY -> {
                    sessionDao.update(
                        session.copy(
                            status = "ACCEPTED",
                            failureCode = "SOURCE_PERSIST_RETRY_PENDING",
                            failureReason = error.message?.take(500),
                            lastCompletedStage = "SOURCE_RETRY_PENDING",
                            updatedAt = now
                        )
                    )
                    Result.retry()
                }
                CandidateWorkerFailureAction.FAIL -> {
                    sessionDao.update(
                        session.copy(
                            status = "FAILED",
                            failureCode = "SOURCE_PERSIST_FAILED",
                            failureReason = error.message?.take(500),
                            lastCompletedStage = "SOURCE_FAILED",
                            processedItems = session.totalItems,
                            updatedAt = now,
                            completedAt = now
                        )
                    )
                    Result.failure()
                }
            }
        }
    }

    private suspend fun persistOriginal(sessionId: String, sourceUri: String): DurableSource =
        withContext(Dispatchers.IO) {
            val directory = File(applicationContext.filesDir, "candidate_sources").apply { mkdirs() }
            val target = File(directory, "$sessionId-original")
            val digest = MessageDigest.getInstance("SHA-256")
            applicationContext.contentResolver.openInputStream(Uri.parse(sourceUri)).use { input ->
                requireNotNull(input) { "Source URI is unavailable" }
                FileOutputStream(target).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                    }
                }
            }
            val orientationDegrees = readOrientationDegrees(target)
            val normalizedTarget = if (orientationDegrees == 0) {
                target
            } else {
                val decoded = requireNotNull(BitmapFactory.decodeFile(target.absolutePath)) {
                    "Source image could not be decoded for orientation normalization"
                }
                val normalized = Bitmap.createBitmap(
                    decoded,
                    0,
                    0,
                    decoded.width,
                    decoded.height,
                    Matrix().apply { postRotate(orientationDegrees.toFloat()) },
                    true
                )
                val outputFile = File(directory, "$sessionId-normalized.jpg")
                try {
                    FileOutputStream(outputFile).use { output ->
                        check(normalized.compress(Bitmap.CompressFormat.JPEG, 98, output)) {
                            "Normalized source could not be persisted"
                        }
                    }
                } finally {
                    if (normalized !== decoded && !normalized.isRecycled) normalized.recycle()
                    if (!decoded.isRecycled) decoded.recycle()
                }
                outputFile
            }
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(normalizedTarget.absolutePath, options)
            require(options.outWidth > 0 && options.outHeight > 0) { "Source image could not be decoded" }
            DurableSource(
                uri = Uri.fromFile(normalizedTarget).toString(),
                width = options.outWidth,
                height = options.outHeight,
                sha256 = digest.digest().joinToString("") { "%02x".format(it) },
                orientationDegrees = orientationDegrees
            )
        }

    private fun readOrientationDegrees(file: File): Int = runCatching {
        when (
            ExifInterface(file).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        ) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    }.getOrDefault(0)

    private fun enqueueLayout(sessionId: String, pipelineVersion: String) {
        val request = OneTimeWorkRequestBuilder<LayoutResolutionWorker>()
            .setInputData(workDataOf(LayoutResolutionWorker.KEY_SESSION_ID to sessionId))
            .build()
        WorkManager.getInstance(applicationContext).enqueueUniqueWork(
            ProcessingWorkIdentity.candidateLayout(sessionId, pipelineVersion),
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    private data class DurableSource(
        val uri: String,
        val width: Int,
        val height: Int,
        val sha256: String,
        val orientationDegrees: Int
    )

    companion object {
        const val KEY_SESSION_ID = "session_id"
        private val TERMINAL_STATUSES = setOf("COMPLETED", "FAILED")
    }
}

internal object CandidateIntakeTimestampPolicy {
    data class Resolved(val timestamp: Long, val source: String, val confidence: Double)

    fun resolve(
        session: CouponProcessingSession,
        evidence: ImageMetadataExtractor.CaptureTimestampEvidence?
    ): Resolved {
        session.captureTimestamp?.let {
            return Resolved(it, session.timestampSource, session.timestampConfidence)
        }
        evidence?.let { return Resolved(it.timestamp.time, it.source, it.confidence) }
        return Resolved(session.createdAt, "IMPORT_TIME_LOW", 0.1)
    }
}
