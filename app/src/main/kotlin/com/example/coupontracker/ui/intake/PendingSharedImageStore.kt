package com.example.coupontracker.ui.intake

import android.content.SharedPreferences
import java.util.UUID

data class PendingSharedImage(
    val id: String,
    val uri: String
)

/**
 * Durable, single-item handoff between Android share intents and the scanner.
 * The request ID lets a warm scanner consume a newly delivered image exactly once.
 */
class PendingSharedImageStore(
    private val preferences: SharedPreferences
) {
    fun enqueue(uri: String, id: String = UUID.randomUUID().toString()): PendingSharedImage {
        val request = PendingSharedImage(id = id, uri = uri)
        preferences.edit()
            .putString(KEY_ID, request.id)
            .putString(KEY_URI, request.uri)
            .commit()
        return request
    }

    fun peek(): PendingSharedImage? {
        val uri = preferences.getString(KEY_URI, null) ?: return null
        val storedId = preferences.getString(KEY_ID, null)
        if (storedId != null) return PendingSharedImage(storedId, uri)

        // Upgrade a pending request written by an older app version.
        return enqueue(uri)
    }

    fun consume(expectedId: String?): PendingSharedImage? {
        val request = peek() ?: return null
        if (expectedId != null && request.id != expectedId) return null

        preferences.edit()
            .remove(KEY_ID)
            .remove(KEY_URI)
            .commit()
        return request
    }

    private companion object {
        const val KEY_ID = "shared_image_input_id"
        const val KEY_URI = "shared_image_uri"
    }
}
