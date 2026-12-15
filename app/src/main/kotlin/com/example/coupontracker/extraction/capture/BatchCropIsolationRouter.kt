package com.example.coupontracker.extraction.capture

import android.graphics.Bitmap
import com.example.coupontracker.ml.HybridCouponDetector

fun isFallbackOrFullImageRegion(
    bitmap: Bitmap,
    region: HybridCouponDetector.CouponRegion,
    policy: CropIsolationPolicy = CropIsolationPolicy()
): Boolean {
    val imageArea = bitmap.width.toLong() * bitmap.height.toLong()
    if (imageArea <= 0L) return true

    val left = region.boundingBox.left.coerceIn(0, bitmap.width)
    val top = region.boundingBox.top.coerceIn(0, bitmap.height)
    val right = region.boundingBox.right.coerceIn(left, bitmap.width)
    val bottom = region.boundingBox.bottom.coerceIn(top, bitmap.height)
    val regionArea = (right - left).toLong() * (bottom - top).toLong()
    val coversMostWidth = (right - left) >= bitmap.width * 95 / 100
    val coversMostHeight = (bottom - top) >= bitmap.height * 95 / 100
    val fullImageLike = regionArea >= imageArea * 95L / 100L ||
        (coversMostWidth && coversMostHeight)
    val regionType = if (
        region.source == HybridCouponDetector.DetectionSource.FALLBACK || fullImageLike
    ) {
        CandidateRegionType.FULL_IMAGE_FALLBACK
    } else {
        CandidateRegionType.ISOLATED_CROP
    }

    return policy.decide(
        CropIsolationInput(
            detectedRegionCount = 1,
            candidateRegionType = regionType,
            screenshotType = CaptureScreenshotType.UNKNOWN,
            rawOcrText = region.ocrText,
            likelySingleCoupon = false
        )
    ).mode != CropIsolationMode.ISOLATED_CROP
}
