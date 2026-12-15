package com.example.coupontracker.extraction.vision

internal object VisionVerificationConfig {
    const val FIELD_LABEL_RESPONSE_TIMEOUT_MS = 130_000L
    const val FIELD_LABEL_TIMEOUT_GRACE_MS = 5_000L
    const val FIELD_LABEL_TIMEOUT_MS = FIELD_LABEL_RESPONSE_TIMEOUT_MS + FIELD_LABEL_TIMEOUT_GRACE_MS
    // Moto G82 corpus runs repeatedly crossed 120s after the context budget was
    // raised enough to produce complete JSON. Keep one bounded request; do not
    // add an expensive detector-level retry.
    const val LAYOUT_RESPONSE_TIMEOUT_MS = 150_000L
    const val LAYOUT_TIMEOUT_GRACE_MS = 5_000L
    const val LAYOUT_DETECTOR_TIMEOUT_MS = LAYOUT_RESPONSE_TIMEOUT_MS + LAYOUT_TIMEOUT_GRACE_MS
    const val LAYOUT_MAX_IMAGE_EDGE = VisionCropConfig.LAYOUT_MAX_IMAGE_EDGE

    const val MIN_OCR_CROP_ANCHORS = VisionCropConfig.MIN_OCR_CROP_ANCHORS
    const val MIN_OCR_CROP_PADDING_PX = VisionCropConfig.MIN_OCR_CROP_PADDING_PX
    const val OCR_CROP_VERTICAL_PADDING_RATIO = VisionCropConfig.OCR_CROP_VERTICAL_PADDING_RATIO
    const val OCR_CROP_HORIZONTAL_PADDING_RATIO = VisionCropConfig.OCR_CROP_HORIZONTAL_PADDING_RATIO
    const val MAX_OCR_CROP_HEIGHT_RATIO = VisionCropConfig.MAX_OCR_CROP_HEIGHT_RATIO

    const val MIN_LAYOUT_CONFIDENCE = VisionCropConfig.MIN_LAYOUT_CONFIDENCE
    const val LAYOUT_CROP_PADDING_RATIO = VisionCropConfig.LAYOUT_CROP_PADDING_RATIO
    const val MAX_LAYOUT_CROP_WIDTH_RATIO = VisionCropConfig.MAX_LAYOUT_CROP_WIDTH_RATIO
    const val MAX_LAYOUT_CROP_HEIGHT_RATIO = VisionCropConfig.MAX_LAYOUT_CROP_HEIGHT_RATIO
    const val MAX_LAYOUT_CROP_AREA_RATIO = VisionCropConfig.MAX_LAYOUT_CROP_AREA_RATIO
}
