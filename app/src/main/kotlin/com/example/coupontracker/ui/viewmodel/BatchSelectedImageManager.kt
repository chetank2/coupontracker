package com.example.coupontracker.ui.viewmodel

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.example.coupontracker.domain.processing.SourceType

internal class BatchSelectedImageManager(
    private val context: Context
) {
    fun addImages(
        currentImages: List<SelectedImage>,
        uris: List<Uri>,
        sourceType: SourceType = SourceType.BATCH
    ): List<SelectedImage> {
        if (uris.isEmpty()) return currentImages

        val updatedImages = currentImages.toMutableList()
        val existingUris = updatedImages.map { it.uri.toString() }.toMutableSet()
        val newImages = mutableListOf<SelectedImage>()

        for (uri in uris) {
            val uriKey = uri.toString()
            if (existingUris.contains(uriKey) || newImages.any { it.uri.toString() == uriKey }) {
                Log.d(TAG, "Skipping duplicate image uri=$uriKey")
                continue
            }

            val selectionOrder = updatedImages.size + newImages.size + 1
            newImages.add(
                createSelectedImage(
                    uri = uri,
                    selectionOrder = selectionOrder,
                    explicitMimeType = null,
                    sourceType = sourceType
                )
            )
        }

        if (newImages.isEmpty()) return currentImages
        updatedImages.addAll(newImages)
        return updatedImages
    }

    fun addPdf(
        currentImages: List<SelectedImage>,
        uri: Uri,
        sourceType: SourceType = SourceType.BATCH
    ): List<SelectedImage> {
        val uriKey = uri.toString()
        if (currentImages.any { it.uri.toString() == uriKey }) {
            Log.d(TAG, "Skipping duplicate PDF uri=$uriKey")
            return currentImages
        }

        return currentImages + createSelectedImage(
            uri = uri,
            selectionOrder = currentImages.size + 1,
            explicitMimeType = PDF_MIME_TYPE,
            sourceType = sourceType
        )
    }

    private fun createSelectedImage(
        uri: Uri,
        selectionOrder: Int,
        explicitMimeType: String?,
        sourceType: SourceType
    ): SelectedImage {
        val displayName = resolveDisplayName(uri) ?: "Image $selectionOrder"
        val resolvedMimeType = explicitMimeType ?: context.contentResolver.getType(uri)
        val guessedMimeType = resolvedMimeType ?: guessMimeType(displayName)
        return SelectedImage(
            uri = uri,
            displayName = displayName,
            mimeType = guessedMimeType,
            selectionOrder = selectionOrder,
            sourceType = sourceType
        )
    }

    // A provider exception means the choice failed. Only missing metadata may use a fallback.
    private fun resolveDisplayName(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) cursor.getString(index) else null
            }

    private fun guessMimeType(displayName: String): String {
        return when {
            displayName.endsWith(".pdf", ignoreCase = true) -> PDF_MIME_TYPE
            displayName.endsWith(".png", ignoreCase = true) -> "image/png"
            displayName.endsWith(".jpg", ignoreCase = true) ||
                displayName.endsWith(".jpeg", ignoreCase = true) -> "image/jpeg"
            else -> "image/*"
        }
    }

    private companion object {
        private const val TAG = "BatchScannerViewModel"
        private const val PDF_MIME_TYPE = "application/pdf"
    }
}
