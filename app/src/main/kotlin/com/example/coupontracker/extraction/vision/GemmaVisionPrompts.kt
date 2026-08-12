package com.example.coupontracker.extraction.vision

object GemmaVisionPrompts {
    const val VERIFICATION: String =
        "Read this coupon image. Return JSON only: " +
            "{\"storeName\":\"\",\"description\":\"\",\"redeemCode\":null,\"expiryDate\":null," +
            "\"storeNameSource\":\"vision\",\"storeNameEvidence\":[],\"needsAttention\":false}. " +
            "Use visible text only. Code must be exact. Missing fields are null."

    const val LAYOUT: String =
        "JSON only. Layout only; never return visible text, store, offer, code, or expiry. " +
            "Use exactly root keys layoutState,confidence,cards. " +
            "Each cards item uses only bounds,layoutState,active,modal,confidence. " +
            "Bounds must be an object with exactly numeric keys x,y,w,h; never use an array. " +
            "Measure non-zero decimal 0..1 card or modal edges; never use 0..1000, not copied examples. " +
            "Return every visible complete or partial coupon surface, including viewport-edge cards. " +
            "Each item must be a distinct surface; never repeat or duplicate a box. " +
            "Do not return the whole screenshot as a coupon surface. " +
            "active is true only for a visually proven foreground or selected surface. " +
            "States: COMPLETE,PARTIAL,MODAL_FOREGROUND,MULTI_CARD,LOW_CONFIDENCE. " +
            "No markdown or explanation. " +
            "If no boundary is reliable or more than 12 surfaces are visible, return " +
            "{\"layoutState\":\"LOW_CONFIDENCE\",\"confidence\":0.0,\"cards\":[]}."

    fun layoutAdjudication(proposalIds: List<String>): String {
        require(proposalIds.isNotEmpty())
        val ids = proposalIds.joinToString(",")
        return "JSON only. Classify every labeled region ID in this image exactly once. " +
            "Required IDs: $ids. Never create IDs or return coordinates, bounds, visible text, " +
            "merchant, offer, code, expiry, or explanation. Root key: proposals. " +
            "proposals is an array with one row per required ID. Every row has exactly these " +
            "keys: id, role, completeness, foreground, modal, confidence. " +
            "role is COUPON, NON_COUPON, or UNKNOWN. completeness is COMPLETE, " +
            "PARTIAL_TOP, PARTIAL_BOTTOM, or OCCLUDED. " +
            "COUPON means the outlined region is a whole coupon surface or a complete " +
            "single-coupon detail bundle with offer identity and redemption area. A text band, " +
            "button, code row, expiry row, image, or other nested control is NON_COUPON even " +
            "when it contains coupon-related content. Prefer the enclosing complete region over " +
            "its nested controls. " +
            "Inspect each outlined region before choosing values. Use UNKNOWN only when its " +
            "visual role is genuinely indiscernible. confidence is a number from 0 to 1. " +
            "Use foreground=true only for a visually elevated active surface. " +
            "Use modal=true only when a bounded modal surface is visually proven."
    }

    const val FIELD_LABELS: String =
        "JSON only, no markdown. Verify field states for this cropped foreground coupon. " +
            "Do not return final store, offer, code, or expiry text. OCR owns exact text. " +
            "Return tiny JSON with keys ls,sv,dv,cs,cv,es,ev,conf. " +
            "ls one of COMPLETE, PARTIAL, MODAL_FOREGROUND, MULTI_CARD, LOW_CONFIDENCE. " +
            "cs one of PRESENT, NO_CODE_NEEDED, NOT_VISIBLE, UNKNOWN. " +
            "es one of PRESENT, NOT_VISIBLE, UNKNOWN. " +
            "sv,dv,cv,ev are booleans for whether store, offer, code, expiry are visually visible. " +
            "Use cs=NO_CODE_NEEDED only when a no-code message is visible. Do not invent text."
}
