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

    fun layoutAdjudication(proposalIds: List<String>, offerEvidenceIds: Set<String> = emptySet()): String {
        require(proposalIds.isNotEmpty())
        require(proposalIds.containsAll(offerEvidenceIds))
        if (proposalIds.size == 1) {
            val hint = if (offerEvidenceIds.isEmpty()) "" else "Local OCR confirmed an offer in this crop. "
            val row = """{"id":"${proposalIds.single()}","r":ROLE,"c":"EDGES","f":FG,"m":MODAL}"""
            return """JSON only. Replace uppercase placeholders in {"v":3,"p":[$row]}. """ +
                "Require id,r,c,f,m. Keep ID unchanged once. Check crop and SCREEN. " +
                hint + "r JSON boolean: true for discount, voucher, cashback or special price even if used elsewhere, " +
                "false for menus, listings, unrelated dialogs or artwork/controls alone, null if unclear. " +
                "c independent edges, quote: COMPLETE, PARTIAL_TOP, PARTIAL_BOTTOM or OCCLUDED. " +
                "f foreground, m modal: booleans even if false. No coordinates, text or prose."
        }
        val rows = proposalIds.joinToString(",") { id ->
            """{"id":"$id","r":ROLE,"c":EDGES,"f":false,"m":false}"""
        }
        val evidence = if (offerEvidenceIds.isEmpty()) "" else
            "Local OCR confirmed an offer in ${offerEvidenceIds.joinToString(",")}. " +
                "Use that text evidence when small print is hard to read. "
        return """Return JSON only. Replace uppercase placeholders in {"v":3,"p":[$rows]}. """ +
            "Inspect each crop. Use SCREEN for clipping and foreground. " +
            "r is a JSON boolean: true for discounts, cashback, vouchers or special-price rewards. " +
            "Use false for menus, unrelated dialogs, ordinary listings or artwork/controls alone. " +
            "An offer card can lead to details or redemption elsewhere. " +
            "Use JSON null only for unclear roles. " + evidence +
            "Judge c independently of r from visible edges: COMPLETE, PARTIAL_TOP, PARTIAL_BOTTOM or OCCLUDED. " +
            "f and m are booleans for foreground and modal. " +
            "Keep each ID once. Never create IDs or return coordinates, text, or prose."
    }

    fun roughLayoutSeeds(maxSeeds: Int): String {
        require(maxSeeds in 1..8)
        return """JSON only. Use {"v":2,"s":[[null,null,null,null]]} as the shape. Replace the four """ +
            "nulls with left, top, right, bottom integer percentages of the image (0 to 100). " +
            "Use up to $maxSeeds arrays, one per coupon offer and redemption area. Box rows are arrays, not objects. " +
            "Use the visible outer edges in reading order. Ignore artwork, chrome and dialog background. " +
            "Do not box the whole screen. Leave s empty if no coupon is visible."
    }

    // Legacy reader receives plain crop OCR rather than request-local aliases.
    const val FIELD_LABELS: String =
        "Field JSON only; OCR owns exact text. Inspect this crop. Replace every uppercase placeholder: " +
            "{\"ls\":LAYOUT,\"sv\":BOOL,\"dv\":BOOL,\"cs\":CODE,\"cv\":BOOL,\"es\":EXPIRY,\"ev\":BOOL," +
            "\"conf\":NUMBER,\"sr\":ARRAY,\"dr\":ARRAY,\"cr\":ARRAY,\"er\":ARRAY}. sv/dv/cv/ev booleans mean " +
            "store/offer/code/expiry visible. conf is a number 0..1. COMPLETE means one readable " +
            "offer with its redemption area. " +
            "String enums ls=COMPLETE|PARTIAL|MODAL_FOREGROUND|MULTI_CARD|LOW_CONFIDENCE. " +
            "cs=PRESENT|NO_CODE_NEEDED|NOT_VISIBLE|UNKNOWN; " +
            "es=PRESENT|NOT_VISIBLE|UNKNOWN. " +
            "Roles sr=store,dr=offer,cr=code,er=expiry. OCR rows are ID|box|text. " +
            "Arrays use IDs from ALIASES (e.g. [\"S1\"]) once total, or []. " +
            "NO_CODE_NEEDED needs visual proof. Never invent aliases or output OCR text/values/coordinates/prose/extra keys."

    const val CROP_FIELD_LABELS: String =
        "Inspect this coupon crop. Return field JSON with exactly layout, store, offer, code, expiry. " +
            "Example format: {\"layout\":\"COMPLETE\",\"store\":[\"S1\"],\"offer\":[\"S2\"]," +
            "\"code\":[\"S3\"],\"expiry\":\"NOT_VISIBLE\"}. Choose IDs for this image. " +
            "OCR rows are ID|box|text. Copy only IDs from ALIASES. Each ID at most once. " +
            "Store and offer are arrays, [] if no matching row. Code and expiry are arrays when visible, " +
            "or \"NOT_VISIBLE\" or \"UNKNOWN\". Code can be \"NO_CODE_NEEDED\" only with visible proof. " +
            "Layout: COMPLETE, PARTIAL, MODAL_FOREGROUND, MULTI_CARD, LOW_CONFIDENCE. " +
            "COMPLETE is one readable offer and its redemption area. Never output field text or prose."

    const val CROP_EVIDENCE_PREFIX = "Return crop evidence JSON only."

    const val CODE_AREA_IMAGE_ONLY =
        "Inspect this coupon image for a printed redemption code. " +
            "Return exactly one JSON object from these choices. " +
            "Readable promotion, no redemption section or code: {\"codeArea\":\"OFFER_ONLY\"}. " +
            "Printed redemption code: {\"codeArea\":\"TOKEN_VISIBLE\"}. " +
            "Readable redemption details with no printed code: {\"codeArea\":\"READABLE_NO_TOKEN\"}. " +
            "Unreadable or obscured code area: {\"codeArea\":\"UNCLEAR\"}. " +
            "Prices, percentages and product names are not codes."

    const val EXPIRY_IMAGE_ONLY =
        "Inspect this whole coupon image for an expiration date or time limit. " +
            "Return exactly one JSON object. " +
            "If an expiry date or countdown is printed, return {\"expiry\":\"PRESENT\"}. " +
            "If the readable card shows no expiry date or countdown, return {\"expiry\":\"NOT_VISIBLE\"}. " +
            "If the card or a possible expiry is unreadable, return {\"expiry\":\"UNKNOWN\"}. " +
            "Prices, discounts and product numbers do not indicate expiry."

    fun cropEvidenceLabels(
        codeAlias: String?,
        merchantAlias: String?,
        offerAliases: List<String>,
        storeGrounded: Boolean
    ): String {
        val codeKey = if (codeAlias == null) "" else """"codePrinted":CODE,"""
        val storeKey = if (storeGrounded) "" else ""","store":STORE"""
        val storeRule = if (storeGrounded) "" else merchantAlias?.let { "STORE: does $it identify the merchant?" }
            ?: "STORE: array of merchant row numbers, e.g. [2] for S2, or []."
        val offerRule = if (offerAliases.isEmpty()) "OFFER: array of offer row numbers or []."
            else "OFFER: do ${offerAliases.joinToString(",")} show the offer?"
        val codeRule = if (codeAlias == null) "" else "CODE: Check $codeAlias for the printed redemption token. "
        return """$CROP_EVIDENCE_PREFIX {$codeKey"layout":LAYOUT$storeKey,"offer":OFFER,"expiryPrinted":EXPIRY}. """ +
            codeRule + "LAYOUT: COMPLETE, PARTIAL, MODAL_FOREGROUND, MULTI_CARD, or LOW_CONFIDENCE. " +
            "$storeRule $offerRule EXPIRY: is an expiry printed in this crop? " +
            "For visibility questions use JSON true, false, or null if unreadable. " +
            "Do not copy a code, date, or field text. No extra keys."
    }
}
