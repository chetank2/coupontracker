package com.example.coupontracker.extraction.capture

import android.content.Intent
import android.net.Uri
import android.util.Log
import com.example.coupontracker.data.processing.CouponMediaInput
import com.example.coupontracker.data.processing.CouponMediaIntakeOrchestrator
import com.example.coupontracker.di.ExternalShareDispatcher
import com.example.coupontracker.domain.processing.CandidatePipelineModeProvider
import com.example.coupontracker.domain.processing.SourceType
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import javax.inject.Inject
import javax.inject.Singleton

sealed interface ExternalCouponIntent {
    data class CouponDeepLink(val couponId: Long) : ExternalCouponIntent
    data class SharedText(val text: String) : ExternalCouponIntent
    data class MediaBatch(
        val batchId: String,
        val itemCount: Int,
        val processingSessionId: String? = null
    ) : ExternalCouponIntent
    data class Failed(val code: String) : ExternalCouponIntent
    data object None : ExternalCouponIntent
}

private sealed interface ExternalCouponDelivery {
    data class CouponDeepLink(val couponId: Long) : ExternalCouponDelivery
    data class SharedText(val text: String) : ExternalCouponDelivery
    data class Media(val uris: List<Uri>) : ExternalCouponDelivery
    data object None : ExternalCouponDelivery
}

/** Sole Android Intent interpreter; URI MIME truth remains in the intake orchestrator. */
@Singleton
class CouponExternalIntentOwner @Inject constructor(
    private val mediaIntake: CouponMediaIntakeOrchestrator,
    private val modeProvider: CandidatePipelineModeProvider,
    @ExternalShareDispatcher dispatcher: CoroutineDispatcher
) {
    private val applicationScope = CoroutineScope(SupervisorJob() + dispatcher)

    /** Copies the mutable Android delivery immediately; application scope owns all durable work. */
    fun submit(intent: Intent): Deferred<ExternalCouponIntent> {
        val delivery = copyDelivery(intent)
        return applicationScope.async {
            runCatching { accept(delivery) }.getOrElse { error ->
                val code = failureCode(error)
                Log.e(TAG, "External coupon delivery failed code=$code", error)
                ExternalCouponIntent.Failed(code)
            }
        }
    }

    private fun copyDelivery(intent: Intent): ExternalCouponDelivery {
        intent.getLongExtra(EXTRA_COUPON_ID, 0L).takeIf { it > 0L }?.let {
            return ExternalCouponDelivery.CouponDeepLink(it)
        }
        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            return intent.getStringExtra(Intent.EXTRA_TEXT)
                ?.takeIf(String::isNotBlank)
                ?.let(ExternalCouponDelivery::SharedText)
                ?: ExternalCouponDelivery.None
        }
        val uris = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
            Intent.ACTION_SEND_MULTIPLE ->
                intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
            else -> emptyList()
        }
        return if (uris.isEmpty()) ExternalCouponDelivery.None else ExternalCouponDelivery.Media(uris.toList())
    }

    private suspend fun accept(delivery: ExternalCouponDelivery): ExternalCouponIntent = when (delivery) {
        is ExternalCouponDelivery.CouponDeepLink ->
            ExternalCouponIntent.CouponDeepLink(delivery.couponId)
        is ExternalCouponDelivery.SharedText -> ExternalCouponIntent.SharedText(delivery.text)
        is ExternalCouponDelivery.Media -> acceptMedia(delivery.uris)
        ExternalCouponDelivery.None -> ExternalCouponIntent.None
    }

    private suspend fun acceptMedia(uris: List<Uri>): ExternalCouponIntent {
        val submission = mediaIntake.prepare(
            uris.map { CouponMediaInput(it, SourceType.SHARE_INTENT) }
        )
        val result = if (
            submission.itemCount == 1 && modeProvider.effectiveCurrent().isAuthoritative
        ) {
            mediaIntake.processClaimed(submission.batchId)
                .singleOrNull()
                ?.takeIf { it.effectiveMode.isAuthoritative }
        } else {
            null
        }
        result?.committedCouponIds?.singleOrNull()?.let {
            return ExternalCouponIntent.CouponDeepLink(it)
        }
        return ExternalCouponIntent.MediaBatch(
            submission.batchId,
            submission.itemCount,
            result?.sessionId
        )
    }

    private fun failureCode(error: Throwable): String = error.message
        ?.takeIf { it.matches(Regex("[A-Z0-9_]+")) }
        ?: error.javaClass.simpleName.uppercase()

    private companion object {
        const val TAG = "CouponExternalIntent"
        const val EXTRA_COUPON_ID = "couponId"
    }
}
