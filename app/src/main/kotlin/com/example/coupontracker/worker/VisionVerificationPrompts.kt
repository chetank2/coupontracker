package com.example.coupontracker.worker

internal object VisionVerificationPrompts {
    fun verification(): String {
        return "Read this coupon image. Return JSON only: " +
            "{\"storeName\":\"\",\"description\":\"\",\"redeemCode\":null,\"expiryDate\":null," +
            "\"storeNameSource\":\"vision\",\"storeNameEvidence\":[],\"needsAttention\":false}. " +
            "Use visible text only. Code must be exact. Missing fields are null."
    }

    fun layout(): String {
        return "JSON only. Layout only. Do not return store, offer, code, or expiry. " +
            "Return this shape: {\"layoutState\":\"LOW_CONFIDENCE\",\"confidence\":0.0,\"cards\":[]}. " +
            "For a found card, include active, confidence, and bounds with measured x,y,w,h. " +
            "Bounds must be real non-zero normalized 0..1 values around the visible coupon/card/modal, not copied examples. " +
            "Never return zero-size bounds. If unsure, return LOW_CONFIDENCE with cards:[]. " +
            "In multi-coupon screenshots, active means the foreground/selected card with the matching offer, code/expiry area, and redeem/action row; do not select a cut-off previous or next card. " +
            "layoutState: COMPLETE, PARTIAL, MODAL_FOREGROUND, MULTI_CARD, or LOW_CONFIDENCE."
    }

    fun fieldLabels(): String {
        return "JSON only, no markdown. Verify field states for this cropped foreground coupon. " +
            "Do not return final store, offer, code, or expiry text. OCR owns exact text. " +
            "Return tiny JSON with keys ls,sv,dv,cs,cv,es,ev,conf. " +
            "ls one of COMPLETE, PARTIAL, MODAL_FOREGROUND, MULTI_CARD, LOW_CONFIDENCE. " +
            "cs one of PRESENT, NO_CODE_NEEDED, NOT_VISIBLE, UNKNOWN. " +
            "es one of PRESENT, NOT_VISIBLE, UNKNOWN. " +
            "sv,dv,cv,ev are booleans for whether store, offer, code, expiry are visually visible. " +
            "Use cs=NO_CODE_NEEDED only when a no-code message is visible. Do not invent text."
    }
}
