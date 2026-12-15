package com.example.coupontracker.data.repository

import com.example.coupontracker.data.local.CouponDao
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.model.FieldTrustSnapshot
import com.example.coupontracker.extraction.ownership.RedeemCodeOwnershipGate
import com.example.coupontracker.domain.policy.CouponProductVisibilityPolicy
import com.example.coupontracker.util.RedeemCodeSanitizer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.Date
import java.util.concurrent.TimeUnit
import kotlin.math.max
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CouponRepositoryImpl @Inject constructor(
    private val couponDao: CouponDao,
    private val reminderScheduler: CouponReminderScheduler
) : CouponRepository {
    private val redeemCodeOwnershipGate = RedeemCodeOwnershipGate()

    private fun List<Coupon>.visibleCoupons(): List<Coupon> =
        asSequence()
            .filter(CouponProductVisibilityPolicy::isUserCoupon)
            .map { it.withInitializedFieldTrust() }
            .toList()
    // Existing methods
    override fun getAllCoupons(): Flow<List<Coupon>> = couponDao.getAllCoupons()
        .map { coupons -> coupons.visibleCoupons() }

    override fun getCouponCollectionSnapshot(): Flow<CouponCollectionSnapshot> =
        couponDao.getAllCoupons().map { coupons ->
            val (visible, hidden) = coupons.partition(CouponProductVisibilityPolicy::isUserCoupon)
            CouponCollectionSnapshot(
                visible = visible.map { it.withInitializedFieldTrust() },
                hiddenUnsafe = hidden
            )
        }

    override fun observeCouponById(couponId: Long): Flow<Coupon?> = couponDao.observeCouponById(couponId)
        .map { coupon -> coupon?.takeIf(CouponProductVisibilityPolicy::isUserCoupon)?.withInitializedFieldTrust() }

    override suspend fun getCouponById(couponId: Long): Coupon? = couponDao.getCouponById(couponId)
        ?.takeIf(CouponProductVisibilityPolicy::isUserCoupon)
        ?.withInitializedFieldTrust()

    override fun searchCoupons(query: String): Flow<List<Coupon>> = couponDao.searchCoupons(query)
        .map { coupons -> coupons.visibleCoupons() }

    override fun getCouponsByName(): Flow<List<Coupon>> = couponDao.getCouponsByName()
        .map { coupons -> coupons.visibleCoupons() }

    override fun getExpiringCoupons(date: Date): Flow<List<Coupon>> = couponDao.getExpiringCoupons(date)
        .map { coupons -> coupons.visibleCoupons() }

    override suspend fun insertCoupon(coupon: Coupon): Long {
        if (!CouponProductVisibilityPolicy.isUserCoupon(coupon)) return 0L
        val normalized = normalizeReminder(
            redeemCodeOwnershipGate.sanitizeForPersistence(coupon).withInitializedFieldTrust()
        )
        val id = couponDao.insertCoupon(normalized)
        if (id > 0) {
            val persisted = normalized.copy(id = id)
            if (persisted.reminderLeadTimeMinutes != null) {
                reminderScheduler.schedule(persisted, persisted.reminderDate)
            }
        }
        return id
    }

    override suspend fun updateCoupon(coupon: Coupon) {
        if (!CouponProductVisibilityPolicy.isUserCoupon(coupon)) return
        val normalized = normalizeReminder(
            redeemCodeOwnershipGate.sanitizeForPersistence(coupon).withInitializedFieldTrust()
        )
        couponDao.updateCoupon(normalized)
        if (normalized.reminderLeadTimeMinutes != null) {
            reminderScheduler.schedule(normalized, normalized.reminderDate)
        } else {
            reminderScheduler.cancel(normalized.id)
        }
    }

    override suspend fun deleteCoupon(coupon: Coupon) {
        reminderScheduler.cancel(coupon.id)
        couponDao.deleteCoupon(coupon)
    }

    override suspend fun deleteAllCoupons() = couponDao.deleteAllCoupons()

    override suspend fun clearAllExtractionMetadata() = couponDao.clearAllExtractionMetadata()

    override suspend fun replaceAllCoupons(coupons: List<Coupon>): Int {
        val sanitizedCoupons = coupons.map { coupon ->
            // Force Room to generate fresh IDs so we do not rely on the source database
            coupon.withSafeFieldTrustJson().copy(id = 0)
        }
        val insertedIds = couponDao.replaceAllCoupons(sanitizedCoupons)
        sanitizedCoupons.zip(insertedIds).forEach { (coupon, id) ->
            val restored = normalizeReminder(coupon.copy(id = id))
            if (restored.reminderLeadTimeMinutes != null) {
                reminderScheduler.schedule(restored, restored.reminderDate)
            } else {
                reminderScheduler.cancel(id)
            }
        }
        return insertedIds.size
    }

    // New methods
    override fun getPriorityCoupons(): Flow<List<Coupon>> = couponDao.getPriorityCoupons()
        .map { coupons -> coupons.visibleCoupons() }

    override fun getCouponsByPlatform(platformType: String): Flow<List<Coupon>> =
        couponDao.getCouponsByPlatform(platformType)
            .map { coupons -> coupons.visibleCoupons() }

    override fun getCouponsWithReminders(): Flow<List<Coupon>> = couponDao.getCouponsWithReminders()
        .map { coupons -> coupons.visibleCoupons() }

    override suspend fun getCouponsExpiringBetween(startDate: Date, endDate: Date): List<Coupon> =
        couponDao.getCouponsExpiringBetween(startDate, endDate).visibleCoupons()

    override suspend fun updateCouponUsageCount(couponId: Long) {
        val coupon = couponDao.getCouponById(couponId) ?: return
        val updatedCoupon = coupon.copy(
            usageCount = coupon.usageCount + 1,
            updatedAt = Date()
        )
        couponDao.updateCoupon(updatedCoupon)
    }

    override suspend fun updateCouponPriority(couponId: Long, isPriority: Boolean) {
        val coupon = couponDao.getCouponById(couponId) ?: return
        val updatedCoupon = coupon.copy(
            isPriority = isPriority,
            updatedAt = Date()
        )
        couponDao.updateCoupon(updatedCoupon)
    }

    override suspend fun updateCouponReminder(
        couponId: Long,
        reminderDate: Date?,
        reminderLeadTimeMinutes: Int?
    ) {
        val coupon = couponDao.getCouponById(couponId) ?: return
        val updatedCoupon = normalizeReminder(
            coupon.copy(
                reminderDate = reminderDate,
                reminderLeadTimeMinutes = reminderLeadTimeMinutes,
                updatedAt = Date()
            )
        )
        couponDao.updateCoupon(updatedCoupon)
        if (updatedCoupon.reminderLeadTimeMinutes != null) {
            reminderScheduler.schedule(updatedCoupon, updatedCoupon.reminderDate)
        } else {
            reminderScheduler.cancel(couponId)
        }
    }

    override suspend fun updateCouponStatus(couponId: Long, status: String) {
        val coupon = couponDao.getCouponById(couponId) ?: return
        val updatedCoupon = coupon.copy(
            status = status,
            updatedAt = Date()
        )
        couponDao.updateCoupon(updatedCoupon)
    }

    override suspend fun saveOrMergeCoupon(
        coupon: Coupon,
        normalizedDescription: String,
        imagePhash: String?,
        imageSignature: String?
    ): Long {
        if (!CouponProductVisibilityPolicy.isUserCoupon(coupon)) return 0L
        val normalizedCoupon = redeemCodeOwnershipGate.sanitizeForPersistence(coupon)
            .withInitializedFieldTrust()
            .copy(
            normalizedDescription = normalizedDescription,
            imagePhash = imagePhash,
            imageSignature = imageSignature,
            extractionConfidenceBreakdown = coupon.extractionConfidenceBreakdown
            )

        val existing = couponDao.findByStoreAndDescription(
            storeName = normalizedCoupon.storeName,
            normalizedDescription = normalizedDescription,
            imagePhash = imagePhash,
            imageSignature = imageSignature
        ) ?: normalizedCoupon.redeemCode
            ?.takeIf { normalizedCoupon.storeName.isNotBlank() && isReliableDuplicateCode(it) }
            ?.let { code -> couponDao.findByStoreAndRedeemCode(normalizedCoupon.storeName, code) }

        return if (existing != null) {
            val merged = normalizeReminder(mergeCoupons(existing, normalizedCoupon))
            couponDao.updateCoupon(merged)
            if (merged.reminderLeadTimeMinutes != null) {
                reminderScheduler.schedule(merged, merged.reminderDate)
            } else {
                reminderScheduler.cancel(merged.id)
            }
            existing.id
        } else {
            insertCoupon(normalizeReminder(normalizedCoupon))
        }
    }

    private fun mergeCoupons(existing: Coupon, incoming: Coupon): Coupon {
        val incomingClearsTrustedCleanup = incoming.needsAttention ||
            incoming.cleanupStatus == Coupon.CleanupStatus.FAILED

        return incoming.copy(
            id = existing.id,
            expiryDate = incoming.expiryDate ?: existing.expiryDate,
            normalizedDescription = incoming.normalizedDescription ?: existing.normalizedDescription,
            redeemCode = when {
                redeemCodeOwnershipGate.shouldClearExistingRedeemCode(incoming) -> null
                incoming.redeemCode != null -> incoming.redeemCode
                else -> existing.redeemCode
            },
            primaryRedeemCode = when {
                redeemCodeOwnershipGate.shouldClearExistingRedeemCode(incoming) -> null
                incoming.primaryRedeemCode != null -> incoming.primaryRedeemCode
                else -> existing.primaryRedeemCode
            },
            redeemCodes = when {
                redeemCodeOwnershipGate.shouldClearExistingRedeemCode(incoming) -> null
                incoming.redeemCodes != null -> incoming.redeemCodes
                else -> existing.redeemCodes
            },
            imageUri = incoming.imageUri ?: existing.imageUri,
            imagePhash = incoming.imagePhash ?: existing.imagePhash,
            imageSignature = incoming.imageSignature ?: existing.imageSignature,
            category = incoming.category ?: existing.category,
            status = incoming.status ?: existing.status,
            minimumPurchase = incoming.minimumPurchase ?: existing.minimumPurchase,
            maximumDiscount = incoming.maximumDiscount ?: existing.maximumDiscount,
            isPriority = incoming.isPriority || existing.isPriority,
            paymentMethod = incoming.paymentMethod ?: existing.paymentMethod,
            usageLimit = incoming.usageLimit ?: existing.usageLimit,
            usageCount = max(incoming.usageCount, existing.usageCount),
            reminderDate = incoming.reminderDate ?: existing.reminderDate,
            reminderLeadTimeMinutes = incoming.reminderLeadTimeMinutes ?: existing.reminderLeadTimeMinutes,
            platformType = incoming.platformType ?: existing.platformType,
            extractionQualityScore = selectBestQualityScore(incoming, existing),
            extractionConfidenceBreakdown = selectConfidenceMap(incoming, existing),
            extractionStage = incoming.extractionStage ?: existing.extractionStage,
            extractionRunPath = incoming.extractionRunPath ?: existing.extractionRunPath,
            extractionTimestamp = incoming.extractionTimestamp ?: existing.extractionTimestamp,
            rating = incoming.rating ?: existing.rating,
            needsAttention = incoming.needsAttention || existing.needsAttention,
            cleanupStatus = incoming.cleanupStatus,
            cleanupStartedAt = incoming.cleanupStartedAt ?: existing.cleanupStartedAt,
            cleanupFinishedAt = incoming.cleanupFinishedAt ?: existing.cleanupFinishedAt,
            cleanupError = when {
                incoming.cleanupStatus == Coupon.CleanupStatus.FAILED -> incoming.cleanupError
                incomingClearsTrustedCleanup -> incoming.cleanupError
                else -> incoming.cleanupError ?: existing.cleanupError
            },
            lastCleanedBy = if (incomingClearsTrustedCleanup) {
                incoming.lastCleanedBy
            } else {
                incoming.lastCleanedBy ?: existing.lastCleanedBy
            },
            rawOcrText = incoming.rawOcrText ?: existing.rawOcrText,
            ocrConfidence = incoming.ocrConfidence ?: existing.ocrConfidence,
            extractionSource = if (incomingClearsTrustedCleanup) {
                incoming.extractionSource
            } else {
                incoming.extractionSource ?: existing.extractionSource
            },
            codeState = selectExplicitState(incoming.codeState, existing.codeState, Coupon.CodeState.UNKNOWN),
            expiryState = selectExplicitState(incoming.expiryState, existing.expiryState, Coupon.ExpiryState.UNKNOWN),
            layoutState = selectExplicitState(incoming.layoutState, existing.layoutState, Coupon.LayoutState.LOW_CONFIDENCE),
            debugVisionEvidence = incoming.debugVisionEvidence ?: existing.debugVisionEvidence,
            fieldTrustJson = FieldTrustSnapshot.mergePreservingStronger(
                existingJson = existing.fieldTrustJson,
                incomingJson = incoming.fieldTrustJson
            ),
            createdAt = existing.createdAt,
            updatedAt = Date()
        )
    }

    private fun Coupon.withInitializedFieldTrust(): Coupon {
        val normalized = withSafeFieldTrustJson()
        if (normalized !== this) return normalized.withInitializedFieldTrust()
        val invalidUserTrust = extractionSource != Coupon.ExtractionSource.USER_EDITED &&
            FieldTrustSnapshot.hasUserConfirmedTrust(fieldTrustJson)
        val trustRepaired = if (invalidUserTrust) {
            copy(
                fieldTrustJson = FieldTrustSnapshot.repairInvalidUserConfirmed(this),
                needsAttention = true,
                cleanupStatus = if (cleanupStatus == Coupon.CleanupStatus.CLEANED) {
                    Coupon.CleanupStatus.FAILED
                } else {
                    cleanupStatus
                },
                cleanupError = cleanupError ?: "Some saved fields need checking"
            )
        } else {
            this
        }
        if (trustRepaired !== this) return trustRepaired.withInitializedFieldTrust()
        if (extractionSource == Coupon.ExtractionSource.USER_EDITED) {
            return copy(fieldTrustJson = FieldTrustSnapshot.markUserConfirmed(fieldTrustJson))
        }
        val isCaptureOcr =
            extractionSource == Coupon.ExtractionSource.OCR_FAST ||
                extractionSource == Coupon.ExtractionSource.OCR_VERIFIED ||
                storeNameSource.equals("ocr", ignoreCase = true) ||
                rawOcrText != null
        if (!isCaptureOcr) return this
        return copy(fieldTrustJson = FieldTrustSnapshot.initializeOcrGuess(this))
    }

    private fun Coupon.withSafeFieldTrustJson(): Coupon {
        val currentTrustJson: String? = fieldTrustJson
        return if (currentTrustJson.isNullOrBlank()) {
            copy(fieldTrustJson = FieldTrustSnapshot.emptyJson())
        } else {
            this
        }
    }

    private fun selectExplicitState(incoming: String, existing: String, defaultValue: String): String {
        return incoming.takeIf { it != defaultValue } ?: existing
    }

    private fun selectBestQualityScore(incoming: Coupon, existing: Coupon): Int? {
        val incomingScore = incoming.extractionQualityScore
        val existingScore = existing.extractionQualityScore
        return when {
            incomingScore == null -> existingScore
            existingScore == null -> incomingScore
            else -> max(incomingScore, existingScore)
        }
    }

    private fun selectConfidenceMap(incoming: Coupon, existing: Coupon): Map<String, Float> {
        return when {
            incoming.extractionConfidenceBreakdown.isNotEmpty() -> incoming.extractionConfidenceBreakdown
            existing.extractionConfidenceBreakdown.isNotEmpty() -> existing.extractionConfidenceBreakdown
            else -> emptyMap()
        }
    }

    private fun isReliableDuplicateCode(code: String): Boolean {
        val normalized = RedeemCodeSanitizer.comparisonKey(code) ?: return false
        if (normalized.length < 6) return false
        if (normalized in unreliableDuplicateCodes) return false
        return normalized.any { it.isDigit() } && normalized.any { it.isLetter() }
    }

    private fun normalizeReminder(coupon: Coupon): Coupon {
        val leadTime = coupon.reminderLeadTimeMinutes
        val expiry = coupon.expiryDate

        if (leadTime == null) {
            return coupon.copy(reminderDate = null, reminderLeadTimeMinutes = null)
        }

        val computedReminder = when {
            coupon.reminderDate != null -> coupon.reminderDate
            expiry != null -> Date(expiry.time - TimeUnit.MINUTES.toMillis(leadTime.toLong()))
            else -> null
        }

        if (computedReminder == null) {
            return coupon.copy(reminderDate = null, reminderLeadTimeMinutes = null)
        }

        return coupon.copy(reminderDate = computedReminder)
    }

    companion object {
        private val unreliableDuplicateCodes = setOf(
            "ACTIVE",
            "COPY",
            "CODE",
            "COUPON",
            "NEEDED",
            "OFFER",
            "VOUCHER"
        )
    }
}
