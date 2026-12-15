package com.example.coupontracker.extraction.ownership

import android.graphics.Bitmap

internal object OwnershipTrustPolicy {
    fun isProven(proof: OwnershipProof): Boolean {
        return !proof.ambiguous &&
            proof.confidence >= CouponOwnershipConfig.MIN_PROOF_CONFIDENCE &&
            proof.bounds.width() > 0 &&
            proof.bounds.height() > 0
    }

    fun isTrusted(group: CouponOwnershipGroup): Boolean {
        return !group.ambiguous &&
            group.ownershipConfidence >= CouponOwnershipConfig.MIN_TRUSTED_GROUP_CONFIDENCE
    }

    fun hasForegroundModalProof(group: CouponOwnershipGroup, bitmap: Bitmap): Boolean {
        if (group.groupType != CouponGroupType.MODAL) return false
        val centerY = group.bounds.exactCenterY()
        val foregroundTop = bitmap.height * OwnershipGeometryConfig.FOREGROUND_MODAL_TOP_FRACTION
        val foregroundBottom = bitmap.height * OwnershipGeometryConfig.FOREGROUND_MODAL_BOTTOM_FRACTION
        return centerY in foregroundTop..foregroundBottom
    }

    fun hasSingleTrustedForegroundGroup(
        result: CouponOwnershipResult,
        activeGroup: CouponOwnershipGroup,
        bitmap: Bitmap
    ): Boolean {
        val trustedGroups = result.groups.filter(::isTrusted)
        if (trustedGroups.size <= 1) return true
        if (!hasForegroundModalProof(activeGroup, bitmap)) return false
        return trustedGroups.none { group ->
            group.groupId != activeGroup.groupId && hasForegroundModalProof(group, bitmap)
        }
    }
}

