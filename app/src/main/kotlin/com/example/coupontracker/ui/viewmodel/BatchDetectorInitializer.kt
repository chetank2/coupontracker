package com.example.coupontracker.ui.viewmodel

import android.content.Context
import android.util.Log
import com.example.coupontracker.ml.MultiCouponDetectorDisabledException
import com.example.coupontracker.ml.TwoStageDetector
import com.example.coupontracker.util.ExtractionTelemetryService
import com.example.coupontracker.util.MultiCouponDetectorState

internal class BatchDetectorInitializer(
    private val context: Context,
    private val telemetryService: ExtractionTelemetryService,
    private val isDebugBuild: Boolean
) {
    fun initializeTwoStageDetector(): BatchDetectorInitializationResult {
        return try {
            val detector = TwoStageDetector(
                context,
                isDebugBuild = isDebugBuild
            )
            telemetryService.trackMultiCouponDetectorState(MultiCouponDetectorState.ENABLED)
            BatchDetectorInitializationResult(detector, null, null)
        } catch (disabled: MultiCouponDetectorDisabledException) {
            val message = disabled.message ?: "Multi-coupon detector is disabled."
            telemetryService.trackMultiCouponDetectorState(
                MultiCouponDetectorState.DISABLED,
                disabled.reasonCode
            )
            Log.w(TAG, "TwoStageDetector disabled: ${disabled.reasonCode}")
            BatchDetectorInitializationResult(null, message, disabled)
        } catch (e: IllegalStateException) {
            val message = e.message ?: "Multi-coupon detector assets are not available for this build."
            Log.e(TAG, "TwoStageDetector initialization blocked", e)
            telemetryService.trackMultiCouponDetectorState(
                MultiCouponDetectorState.DISABLED,
                "illegal_state_exception"
            )
            BatchDetectorInitializationResult(null, message, e)
        } catch (e: Exception) {
            val message = e.message ?: "Failed to initialize multi-coupon detector."
            Log.e(TAG, "TwoStageDetector initialization failed", e)
            telemetryService.trackMultiCouponDetectorState(
                MultiCouponDetectorState.DISABLED,
                "unexpected_initialization_error"
            )
            BatchDetectorInitializationResult(null, message, e)
        }
    }

    fun resolveInitialStateEffect(
        result: BatchDetectorInitializationResult,
        fallbackDetectorAvailable: () -> Boolean
    ): BatchDetectorInitialStateEffect {
        val error = result.errorMessage ?: return BatchDetectorInitialStateEffect.None
        val message = "Multi-coupon detection unavailable: $error"
        val anyDetectorAvailable = runCatching { fallbackDetectorAvailable() }
            .onFailure { throwable ->
                Log.e(TAG, "Failed to evaluate hybrid detector availability", throwable)
            }
            .getOrDefault(false)

        return if (anyDetectorAvailable) {
            Log.w(
                TAG,
                "$message - falling back to OCR anchor segmentation for batch scanning",
                result.exception
            )
            BatchDetectorInitialStateEffect.Notice(message)
        } else {
            Log.e(TAG, message, result.exception)
            BatchDetectorInitialStateEffect.Error(message)
        }
    }

    private companion object {
        private const val TAG = "BatchScannerViewModel"
    }
}

internal data class BatchDetectorInitializationResult(
    val detector: TwoStageDetector?,
    val errorMessage: String?,
    val exception: Throwable?
)

internal sealed class BatchDetectorInitialStateEffect {
    object None : BatchDetectorInitialStateEffect()
    data class Notice(val message: String) : BatchDetectorInitialStateEffect()
    data class Error(val message: String) : BatchDetectorInitialStateEffect()
}
