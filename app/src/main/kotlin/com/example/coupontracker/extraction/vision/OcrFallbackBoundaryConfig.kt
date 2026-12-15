package com.example.coupontracker.extraction.vision

internal object OcrFallbackBoundaryConfig {
    const val MIN_EVIDENCE_TOKEN_LENGTH = 4
    const val MIN_CODE_LIKE_TOKEN_LENGTH = 5
    const val MIN_MULTI_SECTION_MARKER_ROWS = 2
    const val MIN_MULTI_SECTION_ANCHOR_ROWS = 2
    const val MODAL_BOUNDARY_WINDOW_SPANS = 7
    const val ROW_BUCKET_PX = 72
    const val MIN_OWNERSHIP_CONFIDENCE = 0.5f

    val CODE_LIKE_TOKEN_REGEX = Regex("""\b(?=[A-Z0-9-]{5,}\b)(?=.*[A-Z])(?=.*\d)[A-Z0-9-]+\b""")
    val STANDALONE_ALPHA_CODE_REGEX = Regex("""^[A-Z]{5,16}$""")
    val COUPON_SECTION_MARKER_REGEX = Regex("""\b(code|coupon|promo|voucher|expires?|valid|redeem)\b""")
    val GENERIC_CODE_TOKENS = setOf(
        "VALID",
        "VOUCHER",
        "COUPON",
        "PROMO",
        "REDEEM",
        "EXPIRES"
    )
}

