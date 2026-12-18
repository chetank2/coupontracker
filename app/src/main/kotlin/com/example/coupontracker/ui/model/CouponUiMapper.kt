package com.example.coupontracker.ui.model

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.example.coupontracker.R
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.model.CouponFieldKey
import com.example.coupontracker.data.model.FieldTrust
import com.example.coupontracker.data.model.FieldTrustSnapshot
import com.example.coupontracker.data.util.CurrencyUtils
import com.example.coupontracker.data.util.DescriptionUtils
import com.example.coupontracker.ui.components.CouponCardModel
import com.example.coupontracker.ui.components.CouponCardState
import com.example.coupontracker.util.CleanupStatusFreshness
import com.example.coupontracker.worker.CouponVerificationQueueState
import java.text.NumberFormat
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Date
import java.util.Locale

@Composable
fun Coupon.toCouponCardModel(
    displayDescription: String = DescriptionUtils.formatDisplayDescription(
        description = description,
        storeName = storeName,
        redeemCode = redeemCode,
    ),
    verificationQueueState: CouponVerificationQueueState = CouponVerificationQueueState.IDLE,
    now: Date = Date(),
): CouponCardModel {
    val initial = storeName.firstOrNull { it.isLetterOrDigit() } ?: DEFAULT_COUPON_INITIAL
    val actionable = isCodeActionable()
    val offer = ticketOffer(displayDescription, minimumPurchase)
    return CouponCardModel(
        brandName = brandDisplayName(),
        brandInitial = initial,
        brandColor = null,
        valueLabel = offer.headline ?: cardFallback(displayDescription),
        condition = offer.detail ?: offer.minimum?.let { stringResource(R.string.ticket_wallet_minimum, it) },
        code = codeDisplayText(actionable),
        expiresAt = expiryDisplayText(now),
        statusLabel = cleanupStatusLabel(verificationQueueState),
        statusInProgress = isVerificationInProgress(verificationQueueState),
        state = cardState(now),
        codeIsActionable = actionable,
    )
}

private fun Coupon.brandDisplayName(): String {
    return storeName
}

private fun Coupon.isCodeActionable(): Boolean {
    if (redeemCode.isNullOrBlank()) return false
    val codeTrust = FieldTrustSnapshot.trustFor(fieldTrustJson, CouponFieldKey.REDEEM_CODE)
    return codeTrust != FieldTrust.OCR_GUESS && cleanupStatus != Coupon.CleanupStatus.FAILED
}

@Composable
private fun Coupon.codeDisplayText(actionable: Boolean): String {
    return when {
        actionable -> redeemCode.orEmpty()
        !redeemCode.isNullOrBlank() -> stringResource(R.string.review_check_code)
        codeState == Coupon.CodeState.NO_CODE_NEEDED -> stringResource(R.string.coupon_no_code_needed)
        codeState == Coupon.CodeState.NOT_VISIBLE -> stringResource(R.string.coupon_field_not_visible)
        else -> ""
    }
}

@Composable
internal fun Coupon.expiryDisplayText(now: Date): String {
    return when {
        expiryDate != null && !expiryDate.after(now) -> stringResource(R.string.ticket_wallet_vault_expired)
        expiryDate != null -> when (val days = calendarDaysUntil(now, expiryDate)) {
            0L -> stringResource(R.string.ticket_wallet_today)
            1L -> stringResource(R.string.ticket_wallet_tomorrow)
            else -> stringResource(R.string.ticket_wallet_in_days, days)
        }
        expiryState == Coupon.ExpiryState.NOT_VISIBLE -> stringResource(R.string.coupon_field_not_visible)
        else -> stringResource(R.string.coupon_no_expiry)
    }
}

internal fun calendarDaysUntil(now: Date, expiry: Date, zone: ZoneId = ZoneId.systemDefault()): Long =
    ChronoUnit.DAYS.between(now.toInstant().atZone(zone).toLocalDate(), expiry.toInstant().atZone(zone).toLocalDate())

fun Coupon.cardState(now: Date = Date()): CouponCardState {
    return when {
        status.equals(Coupon.Status.USED, ignoreCase = true) -> CouponCardState.Redeemed
        expiryDate != null && !expiryDate.after(now) -> CouponCardState.Expired
        else -> CouponCardState.Default
    }
}

@Composable
private fun Coupon.cleanupStatusLabel(
    verificationQueueState: CouponVerificationQueueState
): String? {
    if (status.equals(Coupon.Status.USED, ignoreCase = true)) return null
    verificationQueueState.queueStatusLabel()?.let { return it }
    val freshInProgress = CleanupStatusFreshness.isFreshInProgress(this)
    return when (cleanupStatus) {
        Coupon.CleanupStatus.PENDING -> if (freshInProgress) {
            stringResource(R.string.coupon_status_queued)
        } else {
            stringResource(R.string.coupon_status_needs_clean)
        }
        Coupon.CleanupStatus.RUNNING -> if (freshInProgress) {
            stringResource(R.string.coupon_status_cleaning)
        } else {
            stringResource(R.string.coupon_status_needs_clean)
        }
        Coupon.CleanupStatus.FAILED -> stringResource(R.string.coupon_status_needs_clean)
        else -> null
    }
}

@Composable
private fun CouponVerificationQueueState.queueStatusLabel(): String? {
    return when (this) {
        CouponVerificationQueueState.QUEUED,
        CouponVerificationQueueState.BLOCKED -> stringResource(R.string.coupon_status_queued)
        CouponVerificationQueueState.RUNNING -> stringResource(R.string.coupon_status_cleaning)
        CouponVerificationQueueState.IDLE,
        CouponVerificationQueueState.SUCCEEDED,
        CouponVerificationQueueState.FAILED,
        CouponVerificationQueueState.CANCELLED -> null
    }
}

private fun Coupon.isVerificationInProgress(
    verificationQueueState: CouponVerificationQueueState
): Boolean {
    return when (verificationQueueState) {
        CouponVerificationQueueState.QUEUED,
        CouponVerificationQueueState.RUNNING,
        CouponVerificationQueueState.BLOCKED -> true
        CouponVerificationQueueState.IDLE,
        CouponVerificationQueueState.SUCCEEDED,
        CouponVerificationQueueState.FAILED,
        CouponVerificationQueueState.CANCELLED -> CleanupStatusFreshness.isFreshInProgress(this)
    }
}

internal data class TicketOffer(val headline: String?, val detail: String?, val minimum: String?)

// Keep the source wording together unless it already separates an offer and its terms.
internal fun ticketOffer(description: String, minimumPurchase: Double?): TicketOffer {
    val lines = description.trim().split(CONDITION_BOUNDARY, limit = 2)
    val first = normalizeCouponCardDescription(lines.first())
    val headline = first ?: normalizeCouponCardDescription(description)
    val detail = if (first != null && lines.size > 1) {
        lines.drop(1).joinToString(" ").replace(WHITESPACE_REGEX, " ").trim().ifBlank { null }
    } else null
    val minimum = minimumPurchase?.takeIf { it.isFinite() && it > 0.0 && detail == null }?.let {
        val currency = CurrencyUtils.detectSymbol(description).orEmpty()
        val amount = NumberFormat.getNumberInstance(Locale.ENGLISH).apply { maximumFractionDigits = 10 }.format(it)
        currency + amount
    }
    return TicketOffer(headline, detail, minimum)
}

@Composable
private fun cardFallback(displayDescription: String): String = when {
    displayDescription.contains("voucher", ignoreCase = true) -> stringResource(R.string.coupon_saved_voucher)
    displayDescription.contains("coupon", ignoreCase = true) -> stringResource(R.string.coupon_saved_coupon)
    else -> stringResource(R.string.coupon_saved_offer)
}

internal fun normalizeCouponCardDescription(displayDescription: String): String? =
    displayDescription
        .replace(WHITESPACE_REGEX, " ")
        .trim()
        .takeIf { it.isSpecificOfferText() }

private fun String.isSpecificOfferText(): Boolean {
    if (length < MIN_CARD_DESCRIPTION_LENGTH) {
        return SHORT_OFFER.containsMatchIn(this) || (any(Char::isDigit) && OFFER_KEYWORD_REGEX.containsMatchIn(this))
    }
    if (equals("coupon offer", ignoreCase = true)) return false
    if (equals("saved offer", ignoreCase = true)) return false
    return any(Char::isDigit) || OFFER_KEYWORD_REGEX.containsMatchIn(this)
}

private const val DEFAULT_COUPON_INITIAL = 'C'
private const val MIN_CARD_DESCRIPTION_LENGTH = 10
private val WHITESPACE_REGEX = Regex("\\s+")
private val CONDITION_BOUNDARY = Regex("""(?i)\n|\s+(?=on\s+orders?\b)""")
private val SHORT_OFFER = Regex("""(?i)\bfree\b|\d\s*%|\p{Sc}\s*\d""")
private val OFFER_KEYWORD_REGEX = Regex("""(?i)\b(discount|cashback|off|free|prime|premium|plus|voucher|coupon|membership)\b""")
