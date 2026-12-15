package com.example.coupontracker.data.model

import org.json.JSONObject

object FieldTrust {
    const val UNKNOWN = "UNKNOWN"
    const val OCR_GUESS = "OCR_GUESS"
    const val OCR_VERIFIED = "OCR_VERIFIED"
    const val VISION_STATE_VERIFIED = "VISION_STATE_VERIFIED"
    const val VISION_VALUE_VERIFIED = "VISION_VALUE_VERIFIED"
    const val USER_CONFIRMED = "USER_CONFIRMED"

    fun rank(value: String?): Int {
        return when (value) {
            USER_CONFIRMED -> 5
            VISION_VALUE_VERIFIED -> 4
            OCR_VERIFIED -> 3
            VISION_STATE_VERIFIED -> 2
            OCR_GUESS -> 1
            else -> 0
        }
    }
}

object FieldProvenance {
    const val UNKNOWN = "unknown"
    const val OCR_TEXT = "ocr_text"
    const val OCR_CROP = "ocr_crop"
    const val VISION_FIELD_LABEL = "vision_field_label"
    const val USER = "user"
}

object CouponFieldKey {
    const val STORE_NAME = "storeName"
    const val DESCRIPTION = "description"
    const val REDEEM_CODE = "redeemCode"
    const val EXPIRY_DATE = "expiryDate"
}

object FieldTrustSnapshot {
    fun emptyJson(): String = "{}"

    fun ownedCropOcr(
        storePresent: Boolean,
        descriptionPresent: Boolean,
        codePresent: Boolean,
        expiryPresent: Boolean
    ): String {
        val root = JSONObject()
        putIfStronger(
            root,
            CouponFieldKey.STORE_NAME,
            if (storePresent) FieldTrust.OCR_VERIFIED else FieldTrust.UNKNOWN,
            FieldProvenance.OCR_CROP
        )
        putIfStronger(
            root,
            CouponFieldKey.DESCRIPTION,
            if (descriptionPresent) FieldTrust.OCR_VERIFIED else FieldTrust.UNKNOWN,
            FieldProvenance.OCR_CROP
        )
        putIfStronger(
            root,
            CouponFieldKey.REDEEM_CODE,
            if (codePresent) FieldTrust.OCR_VERIFIED else FieldTrust.UNKNOWN,
            FieldProvenance.OCR_CROP
        )
        putIfStronger(
            root,
            CouponFieldKey.EXPIRY_DATE,
            if (expiryPresent) FieldTrust.OCR_VERIFIED else FieldTrust.UNKNOWN,
            FieldProvenance.OCR_CROP
        )
        return root.toString()
    }

    fun initializeOcrGuess(coupon: Coupon): String {
        val root = parse(coupon.fieldTrustJson)
        putIfStronger(
            root,
            CouponFieldKey.STORE_NAME,
            trust = if (coupon.storeName.isBlank() || coupon.storeName == Coupon.Defaults.UNKNOWN_STORE) {
                FieldTrust.UNKNOWN
            } else {
                FieldTrust.OCR_GUESS
            },
            provenance = FieldProvenance.OCR_TEXT
        )
        putIfStronger(
            root,
            CouponFieldKey.DESCRIPTION,
            trust = if (coupon.description.isBlank()) FieldTrust.UNKNOWN else FieldTrust.OCR_GUESS,
            provenance = FieldProvenance.OCR_TEXT
        )
        putIfStronger(
            root,
            CouponFieldKey.REDEEM_CODE,
            trust = if (coupon.redeemCode.isNullOrBlank()) FieldTrust.UNKNOWN else FieldTrust.OCR_GUESS,
            provenance = FieldProvenance.OCR_TEXT
        )
        putIfStronger(
            root,
            CouponFieldKey.EXPIRY_DATE,
            trust = if (coupon.expiryDate == null) FieldTrust.UNKNOWN else FieldTrust.OCR_GUESS,
            provenance = FieldProvenance.OCR_TEXT
        )
        return root.toString()
    }

    fun markUserConfirmed(existingJson: String?): String {
        val root = parse(existingJson)
        listOf(
            CouponFieldKey.STORE_NAME,
            CouponFieldKey.DESCRIPTION,
            CouponFieldKey.REDEEM_CODE,
            CouponFieldKey.EXPIRY_DATE
        ).forEach { field ->
            putIfStronger(root, field, FieldTrust.USER_CONFIRMED, FieldProvenance.USER)
        }
        return root.toString()
    }

    fun hasUserConfirmedTrust(json: String?): Boolean {
        val root = parse(json)
        val keys = root.keys()
        while (keys.hasNext()) {
            val field = keys.next()
            if (root.optJSONObject(field)?.optString("trust") == FieldTrust.USER_CONFIRMED) {
                return true
            }
        }
        return false
    }

    fun repairInvalidUserConfirmed(coupon: Coupon): String {
        val source = coupon.extractionSource
        if (source == Coupon.ExtractionSource.USER_EDITED) {
            return coupon.fieldTrustJson
        }
        val repaired = parse(coupon.fieldTrustJson)
        replaceUserConfirmed(
            root = repaired,
            field = CouponFieldKey.STORE_NAME,
            replacementTrust = if (coupon.storeName.isBlank() || coupon.storeName == Coupon.Defaults.UNKNOWN_STORE) {
                FieldTrust.UNKNOWN
            } else {
                FieldTrust.OCR_GUESS
            }
        )
        replaceUserConfirmed(
            root = repaired,
            field = CouponFieldKey.DESCRIPTION,
            replacementTrust = if (coupon.description.isBlank()) FieldTrust.UNKNOWN else FieldTrust.OCR_GUESS
        )
        replaceUserConfirmed(
            root = repaired,
            field = CouponFieldKey.REDEEM_CODE,
            replacementTrust = if (coupon.redeemCode.isNullOrBlank()) FieldTrust.UNKNOWN else FieldTrust.OCR_GUESS
        )
        replaceUserConfirmed(
            root = repaired,
            field = CouponFieldKey.EXPIRY_DATE,
            replacementTrust = if (coupon.expiryDate == null) FieldTrust.UNKNOWN else FieldTrust.OCR_GUESS
        )
        return repaired.toString()
    }

    fun markVisionMerge(
        existingJson: String?,
        storeVerified: Boolean,
        descriptionVerified: Boolean,
        codeVerified: Boolean,
        expiryValueVerified: Boolean,
        codeStateVerified: Boolean,
        expiryStateVerified: Boolean
    ): String {
        val root = parse(existingJson)
        if (storeVerified) {
            putIfStronger(root, CouponFieldKey.STORE_NAME, FieldTrust.VISION_VALUE_VERIFIED, FieldProvenance.VISION_FIELD_LABEL)
        }
        if (descriptionVerified) {
            putIfStronger(root, CouponFieldKey.DESCRIPTION, FieldTrust.VISION_VALUE_VERIFIED, FieldProvenance.VISION_FIELD_LABEL)
        }
        if (codeVerified) {
            putIfStronger(root, CouponFieldKey.REDEEM_CODE, FieldTrust.OCR_VERIFIED, FieldProvenance.OCR_CROP)
        } else if (codeStateVerified) {
            putIfStronger(root, CouponFieldKey.REDEEM_CODE, FieldTrust.VISION_STATE_VERIFIED, FieldProvenance.VISION_FIELD_LABEL)
        }
        if (expiryValueVerified) {
            putIfStronger(root, CouponFieldKey.EXPIRY_DATE, FieldTrust.OCR_VERIFIED, FieldProvenance.OCR_CROP)
        } else if (expiryStateVerified) {
            putIfStronger(root, CouponFieldKey.EXPIRY_DATE, FieldTrust.VISION_STATE_VERIFIED, FieldProvenance.VISION_FIELD_LABEL)
        }
        return root.toString()
    }

    fun mergePreservingStronger(existingJson: String?, incomingJson: String?): String {
        val merged = parse(existingJson)
        val incoming = parse(incomingJson)
        val keys = incoming.keys()
        while (keys.hasNext()) {
            val field = keys.next()
            val incomingField = incoming.optJSONObject(field) ?: continue
            val existingField = merged.optJSONObject(field)
            val incomingTrust = incomingField.optString("trust", FieldTrust.UNKNOWN)
            val existingTrust = existingField?.optString("trust", FieldTrust.UNKNOWN)
            if (FieldTrust.rank(incomingTrust) >= FieldTrust.rank(existingTrust)) {
                merged.put(field, incomingField)
            }
        }
        return merged.toString()
    }

    fun trustFor(json: String?, field: String): String {
        return parse(json).optJSONObject(field)?.optString("trust", FieldTrust.UNKNOWN) ?: FieldTrust.UNKNOWN
    }

    private fun putIfStronger(root: JSONObject, field: String, trust: String, provenance: String) {
        val current = root.optJSONObject(field)
        val currentTrust = current?.optString("trust", FieldTrust.UNKNOWN)
        if (FieldTrust.rank(trust) < FieldTrust.rank(currentTrust)) return
        root.put(
            field,
            JSONObject()
                .put("trust", trust)
                .put("provenance", provenance)
        )
    }

    private fun replaceUserConfirmed(root: JSONObject, field: String, replacementTrust: String) {
        val current = root.optJSONObject(field) ?: return
        if (current.optString("trust") != FieldTrust.USER_CONFIRMED) return
        root.put(
            field,
            JSONObject()
                .put("trust", replacementTrust)
                .put("provenance", FieldProvenance.OCR_TEXT)
        )
    }

    private fun parse(json: String?): JSONObject {
        if (json.isNullOrBlank()) return JSONObject()
        return runCatching { JSONObject(json) }.getOrDefault(JSONObject())
    }
}
