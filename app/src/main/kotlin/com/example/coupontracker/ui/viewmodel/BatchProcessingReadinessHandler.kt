package com.example.coupontracker.ui.viewmodel

import com.example.coupontracker.domain.usecase.BatchScanReadinessDecision
import com.example.coupontracker.domain.usecase.BatchScanReadinessUseCase
import com.example.coupontracker.util.ExtractionTelemetryService
import com.example.coupontracker.util.MultiCouponDetectorState

internal class BatchProcessingReadinessHandler(
    private val batchScanReadinessUseCase: BatchScanReadinessUseCase,
    private val telemetryService: ExtractionTelemetryService
) {
    fun evaluate(
        twoStageDetectorAvailable: Boolean,
        fallbackDetectorAvailable: Boolean,
        detectorInitErrorMessage: String?
    ): BatchProcessingReadinessEffect {
        return when (val readiness = batchScanReadinessUseCase.decide(
            twoStageDetectorAvailable = twoStageDetectorAvailable,
            fallbackDetectorAvailable = fallbackDetectorAvailable,
            detectorInitErrorMessage = detectorInitErrorMessage
        )) {
            BatchScanReadinessDecision.Ready -> BatchProcessingReadinessEffect.Ready
            is BatchScanReadinessDecision.Abort -> {
                telemetryService.trackMultiCouponDetectorState(
                    MultiCouponDetectorState.DISABLED,
                    readiness.telemetryReason
                )
                BatchProcessingReadinessEffect.Abort(readiness.message)
            }
            is BatchScanReadinessDecision.UseOcrAnchorFallback -> {
                telemetryService.trackMultiCouponDetectorState(
                    MultiCouponDetectorState.STUB,
                    readiness.telemetryReason
                )
                BatchProcessingReadinessEffect.UseOcrAnchorFallback(readiness.notice)
            }
        }
    }
}

internal sealed class BatchProcessingReadinessEffect {
    object Ready : BatchProcessingReadinessEffect()
    data class UseOcrAnchorFallback(val notice: String) : BatchProcessingReadinessEffect()
    data class Abort(val message: String) : BatchProcessingReadinessEffect()
}
