package com.example.coupontracker.worker

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.repository.CouponRepository
import com.example.coupontracker.domain.usecase.DeterministicVerificationCleanupUseCase
import com.example.coupontracker.domain.usecase.VerifyCouponUseCase
import com.example.coupontracker.extraction.model.GemmaVisionCouponModel
import com.example.coupontracker.extraction.ownership.CouponFieldAuthorityPolicy
import com.example.coupontracker.extraction.vision.VisionFieldExtraction
import com.example.coupontracker.extraction.vision.VisionFieldJsonParser
import com.example.coupontracker.extraction.vision.VisionEvidenceMergePolicy
import com.example.coupontracker.model.ModelPaths
import com.example.coupontracker.ocr.OcrEngine
import com.example.coupontracker.util.CouponExtractionConfidenceScorer
import com.example.coupontracker.util.ExtractionRecommendation
import com.example.coupontracker.util.ImageMetadataExtractor
import com.example.coupontracker.util.SecurePreferencesManager
import com.example.coupontracker.extraction.rules.TextExtractor
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.util.Date

@HiltWorker
class VerifyCouponWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val couponRepository: CouponRepository,
    private val ocrEngine: OcrEngine,
    private val gemmaVisionCouponModel: GemmaVisionCouponModel,
    private val securePreferencesManager: SecurePreferencesManager
) : CoroutineWorker(appContext, workerParams) {
    private val textExtractor = TextExtractor()
    private val visionFieldJsonParser = VisionFieldJsonParser()
    private val visionEvidenceMergePolicy = VisionEvidenceMergePolicy()
    private val cleanupStatusWriter = CouponCleanupStatusWriter(couponRepository)
    private val verifyCouponUseCase = VerifyCouponUseCase()
    private val fieldAuthorityPolicy = CouponFieldAuthorityPolicy()
    private val deterministicCleanupUseCase = DeterministicVerificationCleanupUseCase(textExtractor)
    private val visionFieldLabelReader = VisionFieldLabelReader(
        ocrEngine = ocrEngine,
        gemmaVisionCouponModel = gemmaVisionCouponModel,
        visionFieldJsonParser = visionFieldJsonParser
    )
    private val visionCropPreparer = VisionCropPreparer(
        ocrEngine = ocrEngine,
        gemmaVisionCouponModel = gemmaVisionCouponModel,
        visionFieldJsonParser = visionFieldJsonParser,
        visionEvidenceMergePolicy = visionEvidenceMergePolicy,
        textExtractor = textExtractor
    )

    override suspend fun doWork(): Result {
        val couponId = inputData.getLong(KEY_COUPON_ID, 0L)
        if (couponId <= 0L) return Result.failure()
        val userRequested = inputData.getBoolean(KEY_USER_REQUESTED, false)
        val automaticVerification = inputData.getBoolean(KEY_AUTOMATIC_VERIFICATION, false)
        if (!userRequested && !automaticVerification) {
            Log.w(TAG, "Ignoring verification work without explicit mode for couponId=$couponId")
            return Result.success()
        }

        val coupon = couponRepository.getCouponById(couponId) ?: return Result.success()
        couponRepository.updateCoupon(verifyCouponUseCase.markRunning(coupon))

        return try {
            val ocrText = coupon.rawOcrText?.takeIf { it.isNotBlank() }
                ?: extractOcrText(coupon.imageUri)
            if (ocrText.isNullOrBlank()) {
                markFailed(couponId, "Saved OCR text is unavailable")
                return Result.success()
            }

            val gemmaEnabled = securePreferencesManager.isGemmaVisionVerifierEnabled()
            val gemmaStatus = ModelPaths.getGemmaVisionInstallStatus(applicationContext)

            val canRunDeterministicCleanup = fieldAuthorityPolicy.canMutateFromFullImageOcr(coupon)
            if (!canRunDeterministicCleanup) {
                Log.i(
                    TAG,
                    "FULL_IMAGE_OCR_MUTATION_BLOCKED couponId=$couponId reason=ownership_required"
                )
            }
            val deterministicCleaned = if (canRunDeterministicCleanup) {
                deterministicCleanupUseCase.clean(
                    current = coupon,
                    rawOcr = ocrText,
                    captureTimestamp = extractCaptureTimestamp(coupon) ?: coupon.createdAt
                )
            } else {
                null
            }
            val verificationCandidate = deterministicCleaned ?: coupon
            val shouldRunVision = verifyCouponUseCase.shouldRunVisionVerification(
                userRequested = userRequested,
                automaticVerification = automaticVerification,
                deterministicCleaned = verificationCandidate,
                rawOcr = ocrText,
                gemmaEnabled = gemmaEnabled,
                gemmaInstalled = gemmaStatus.installed
            )
            val visionBaseCoupon = verificationCandidate
            if (deterministicCleaned != null) {
                val deterministicState = if (shouldRunVision) {
                    verifyCouponUseCase.markDeterministicBaselineRunning(deterministicCleaned)
                } else {
                    deterministicCleaned
                }
                couponRepository.updateCoupon(deterministicState)
            }
            if (deterministicCleaned != null && !shouldRunVision) {
                return Result.success()
            }

            if (!gemmaEnabled) {
                markFailed(
                    couponId,
                    "Gemma Vision verifier is turned off in Settings."
                )
                return Result.success()
            }

            if (!gemmaStatus.installed) {
                markFailed(
                    couponId,
                    gemmaStatus.message
                )
                return Result.success()
            }

            val bitmap = decodeBitmap(coupon.imageUri)
            if (bitmap == null) {
                markFailed(couponId, "Saved image is unavailable for vision verification.")
                return Result.success()
            }
            val visionInput = visionCropPreparer.prepareTwoPassVisionInput(bitmap, visionBaseCoupon, ocrText)
            if (visionInput == null) {
                val current = couponRepository.getCouponById(couponId) ?: visionBaseCoupon
                markVisionFailed(
                    current = mergeLatestCouponState(visionBaseCoupon, current),
                    visionInput = null,
                    error = IllegalStateException("Could not isolate a coupon crop for Gemma Vision."),
                    stage = "vision_crop_unavailable",
                    rawVisionJson = null,
                    rawOcr = null
                )
                if (!bitmap.isRecycled) bitmap.recycle()
                return Result.success()
            }
            try {
                val readResult = visionFieldLabelReader.read(couponId, visionInput)
                val current = couponRepository.getCouponById(couponId) ?: return Result.success()
                when (readResult) {
                    is VisionFieldLabelReadResult.Failure -> {
                        markVisionFailed(
                            current = mergeLatestCouponState(visionBaseCoupon, current),
                            visionInput = visionInput,
                            error = readResult.error,
                            stage = readResult.stage,
                            rawVisionJson = readResult.rawVisionJson,
                            rawOcr = readResult.rawOcr
                        )
                        return Result.success()
                    }
                    is VisionFieldLabelReadResult.Success -> {
                        val verified = mergeVisionFieldLabels(
                            current = mergeLatestCouponState(visionBaseCoupon, current),
                            vision = readResult.fieldLabels,
                            rawOcr = readResult.rawOcr,
                            visionInput = visionInput
                        )
                        couponRepository.updateCoupon(verified)
                    }
                }
                Result.success()
            } finally {
                if (visionInput.bitmap !== bitmap && !visionInput.bitmap.isRecycled) {
                    visionInput.bitmap.recycle()
                }
                bitmap.recycle()
            }
        } catch (t: CancellationException) {
            Log.i(TAG, "Coupon cleanup cancelled for couponId=$couponId")
            withContext(NonCancellable) {
                markFailed(couponId, "Vision verification was interrupted. The OCR result is still saved for review.")
            }
            throw t
        } catch (t: Throwable) {
            Log.e(TAG, "Coupon cleanup failed", t)
            markFailed(couponId, userFacingFailure(t.message))
            Result.success()
        }
    }

    private suspend fun decodeBitmap(imageUri: String?) = withContext(Dispatchers.IO) {
        if (imageUri.isNullOrBlank()) return@withContext null
        runCatching {
            applicationContext.contentResolver.openInputStream(Uri.parse(imageUri))?.use { input ->
                BitmapFactory.decodeStream(input)
            }
        }.getOrNull()
    }

    private suspend fun extractOcrText(imageUri: String?): String? {
        val bitmap = decodeBitmap(imageUri) ?: return null
        return try {
            withContext(Dispatchers.IO) {
                ocrEngine.recognize(bitmap).takeIf { it.isNotBlank() }
            }
        } finally {
            bitmap.recycle()
        }
    }

    private suspend fun markFailed(couponId: Long, message: String) {
        cleanupStatusWriter.markGenericFailure(couponId, message)
    }

    private suspend fun markVisionFailed(
        current: Coupon,
        visionInput: VisionInput?,
        error: Throwable,
        stage: String,
        rawVisionJson: String?,
        rawOcr: String?
    ) {
        couponRepository.updateCoupon(
            withConfidenceAssessment(
                current.copy(
                    cleanupStatus = Coupon.CleanupStatus.FAILED,
                    cleanupFinishedAt = Date(),
                    cleanupError = userFacingFailure(error.message),
                    debugVisionEvidence = visionEvidenceMergePolicy.buildFailureEvidence(
                        stage = stage,
                        visionInput = visionInput?.toMergeInput(),
                        error = error,
                        rawVisionJson = rawVisionJson,
                        rawOcr = rawOcr
                    ),
                    lastCleanedBy = null,
                    extractionSource = current.extractionSource.withoutTrustedModelSource(),
                    needsAttention = true,
                    updatedAt = Date()
                ),
                rawOcr
            )
        )
    }

    internal fun userFacingFailure(rawMessage: String?): String {
        return cleanupStatusWriter.userFacingFailure(rawMessage)
    }

    private fun mergeLatestCouponState(baseline: Coupon, latest: Coupon): Coupon {
        return verifyCouponUseCase.mergeLatestCouponState(baseline, latest)
    }

    internal fun mergeVisionFieldLabels(
        current: Coupon,
        vision: VisionFieldExtraction,
        rawOcr: String?,
        visionInput: VisionInput
    ): Coupon {
        val merged = visionEvidenceMergePolicy.mergeFieldLabels(
            current = current,
            vision = vision,
            rawOcr = rawOcr,
            visionInput = visionInput.toMergeInput(),
            captureTimestamp = extractCaptureTimestamp(current) ?: current.createdAt
        )
        return withConfidenceAssessment(merged, rawOcr)
    }

    private fun extractCaptureTimestamp(coupon: Coupon): Date? {
        val uri = coupon.imageUri?.takeIf { it.isNotBlank() } ?: return null
        return runCatching {
            ImageMetadataExtractor.extractCaptureTimestamp(applicationContext, Uri.parse(uri))
        }.getOrNull()
    }

    private fun withConfidenceAssessment(coupon: Coupon, rawOcr: String?): Coupon {
        val assessment = CouponExtractionConfidenceScorer.score(coupon, rawOcr)
        return coupon.copy(
            extractionQualityScore = assessment.score,
            extractionConfidenceBreakdown = coupon.extractionConfidenceBreakdown.ifEmpty {
                assessment.fieldConfidences
            },
            needsAttention = coupon.needsAttention ||
                assessment.recommendation != ExtractionRecommendation.SAVE_DIRECTLY
        )
    }

    companion object {
        private const val TAG = "VerifyCouponWorker"
        private const val KEY_COUPON_ID = "coupon_id"
        private const val KEY_USER_REQUESTED = "user_requested"
        private const val KEY_AUTOMATIC_VERIFICATION = "automatic_verification"

    }
}
