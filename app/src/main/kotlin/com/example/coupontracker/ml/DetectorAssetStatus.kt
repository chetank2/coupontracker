package com.example.coupontracker.ml

import android.content.Context
import org.json.JSONObject

enum class DetectorAssetState {
    AVAILABLE,
    PLACEHOLDER,
    MISSING,
    INVALID
}

data class DetectorAssetStatus(
    val state: DetectorAssetState,
    val reasonCode: String
) {
    val isAvailable: Boolean get() = state == DetectorAssetState.AVAILABLE
}

/** Single source of truth for whether bundled detector assets may be executed. */
object DetectorAssetInspector {
    private const val MANIFEST_PATH = "models/multi_coupon/manifest.json"
    private const val STAGE1_MODEL_PATH = "models/multi_coupon/stage1_coupon_detector.tflite"
    private const val STAGE2_MODEL_PATH = "models/multi_coupon/stage2_field_detector.tflite"
    private const val MIN_STAGE1_MODEL_BYTES = 1_000_000L
    private const val MIN_STAGE2_MODEL_BYTES = 500_000L

    fun inspect(context: Context): DetectorAssetStatus {
        val manifest = runCatching {
            context.assets.open(MANIFEST_PATH).bufferedReader().use { JSONObject(it.readText()) }
        }.getOrElse {
            return DetectorAssetStatus(DetectorAssetState.MISSING, "MANIFEST_MISSING")
        }
        if (manifest.optBoolean("stub_mode", false)) {
            return DetectorAssetStatus(DetectorAssetState.PLACEHOLDER, "MANIFEST_STUB_MODE")
        }
        val validation = runCatching {
            ModelAssetIntegrity.ensureAssetMinSize(
                context, STAGE1_MODEL_PATH, MIN_STAGE1_MODEL_BYTES, "stage1"
            )
            ModelAssetIntegrity.ensureAssetMinSize(
                context, STAGE2_MODEL_PATH, MIN_STAGE2_MODEL_BYTES, "stage2"
            )
        }
        return if (validation.isSuccess) {
            DetectorAssetStatus(DetectorAssetState.AVAILABLE, "ASSETS_VALIDATED")
        } else {
            val state = if (validation.exceptionOrNull() is IllegalArgumentException) {
                DetectorAssetState.PLACEHOLDER
            } else {
                DetectorAssetState.INVALID
            }
            DetectorAssetStatus(state, "ASSET_VALIDATION_FAILED")
        }
    }
}
