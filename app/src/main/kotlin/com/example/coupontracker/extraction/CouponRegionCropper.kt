package com.example.coupontracker.extraction

import android.graphics.Bitmap
import android.graphics.Rect
import android.util.Log

internal class CouponRegionCropper {
    fun crop(bitmap: Bitmap, region: Rect): Bitmap? {
        return try {
            val left = region.left.coerceIn(0, bitmap.width)
            val top = region.top.coerceIn(0, bitmap.height)
            val right = region.right.coerceIn(left, bitmap.width)
            val bottom = region.bottom.coerceIn(top, bitmap.height)
            val width = right - left
            val height = bottom - top

            if (width <= 0 || height <= 0) {
                Log.w(TAG, "Invalid crop dimensions: width=$width, height=$height")
                return null
            }

            Bitmap.createBitmap(bitmap, left, top, width, height)
        } catch (e: Exception) {
            Log.e(TAG, "Error cropping bitmap to region", e)
            null
        }
    }

    private companion object {
        private const val TAG = "CouponRegionCropper"
    }
}
