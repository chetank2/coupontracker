package com.example.coupontracker.ui.viewmodel

import com.example.coupontracker.extraction.capture.BatchCaptureInput
import com.example.coupontracker.extraction.capture.BatchCaptureItemStatus

internal fun SelectedImage.toBatchCaptureInput(): BatchCaptureInput {
    return BatchCaptureInput(
        uri = uri,
        displayName = displayName,
        mimeType = mimeType
    )
}

internal fun List<BatchCaptureItemStatus>.toImageProcessingStatuses(
    selectedImagesByUri: Map<String, SelectedImage>
): List<ImageProcessingStatus> {
    return map { status ->
        ImageProcessingStatus(
            image = selectedImagesByUri.getValue(status.input.uri.toString()),
            success = status.success,
            message = status.message,
            couponsFound = status.couponsFound
        )
    }
}
