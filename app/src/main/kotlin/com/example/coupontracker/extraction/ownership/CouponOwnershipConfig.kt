package com.example.coupontracker.extraction.ownership

internal object CouponOwnershipConfig {
    const val MIN_PROOF_CONFIDENCE = 0.5f
    const val MIN_TRUSTED_GROUP_CONFIDENCE = 0.5f
    const val MIN_TRUSTED_CANDIDATE_CONFIDENCE = 0.5f
    const val MIN_FIELD_CONFIDENCE = 0.65f
    const val MIN_TRUSTED_LAYOUT_CONFIDENCE = 0.35f
    const val LOW_CONFIDENCE_BOUND = 0.35f
    const val HIGH_CONFIDENCE_BOUND = 0.95f
    const val MAX_FIELD_CONFIDENCE = 0.98f
    const val AMBIGUOUS_CONFIDENCE_CAP = 0.49f
}

