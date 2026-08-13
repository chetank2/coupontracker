package com.example.coupontracker.extraction.capture

import android.content.Intent
import android.net.Uri
import com.example.coupontracker.data.processing.CouponMediaInput
import com.example.coupontracker.data.processing.CouponMediaIntakeOrchestrator
import com.example.coupontracker.domain.processing.SourceType
import javax.inject.Inject
import javax.inject.Singleton

sealed interface ExternalCouponIntent {
    data class CouponDeepLink(val couponId: Long) : ExternalCouponIntent
    data class SharedText(val text: String) : ExternalCouponIntent
    data class MediaBatch(val batchId: String, val itemCount: Int) : ExternalCouponIntent
    data object None : ExternalCouponIntent
}

/** Sole Android Intent interpreter; URI MIME truth remains in the intake orchestrator. */
@Singleton
class CouponExternalIntentOwner @Inject constructor(
    private val mediaIntake: CouponMediaIntakeOrchestrator
) {
    suspend fun accept(intent: Intent): ExternalCouponIntent {
        intent.getLongExtra(EXTRA_COUPON_ID, 0L).takeIf { it > 0L }?.let {
            return ExternalCouponIntent.CouponDeepLink(it)
        }
        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            return intent.getStringExtra(Intent.EXTRA_TEXT)
                ?.takeIf(String::isNotBlank)
                ?.let(ExternalCouponIntent::SharedText)
                ?: ExternalCouponIntent.None
        }
        val uris = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
            Intent.ACTION_SEND_MULTIPLE ->
                intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
            else -> emptyList()
        }
        if (uris.isEmpty()) return ExternalCouponIntent.None
        val submission = mediaIntake.prepare(uris.map { CouponMediaInput(it, SourceType.SHARE_INTENT) })
        return ExternalCouponIntent.MediaBatch(submission.batchId, submission.itemCount)
    }

    private companion object { const val EXTRA_COUPON_ID = "couponId" }
}
