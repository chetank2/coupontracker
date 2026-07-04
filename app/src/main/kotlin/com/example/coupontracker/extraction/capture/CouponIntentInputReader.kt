package com.example.coupontracker.extraction.capture

import android.content.Intent
import android.net.Uri

internal class CouponIntentInputReader {
    fun handleIntent(intent: Intent): Uri? {
        return when (intent.action) {
            Intent.ACTION_SEND -> {
                when {
                    intent.type?.startsWith("image/") == true -> {
                        intent.getParcelableExtra(Intent.EXTRA_STREAM)
                    }
                    intent.type == "application/pdf" -> {
                        intent.getParcelableExtra(Intent.EXTRA_STREAM)
                    }
                    intent.type == "text/plain" -> {
                        val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                        if (!text.isNullOrBlank()) {
                            null
                        } else {
                            null
                        }
                    }
                    else -> null
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                if (intent.type?.startsWith("image/") == true) {
                    val uris = intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                    uris?.firstOrNull()
                } else {
                    null
                }
            }
            else -> null
        }
    }

    fun getTextFromIntent(intent: Intent): String? {
        return if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            intent.getStringExtra(Intent.EXTRA_TEXT)
        } else {
            null
        }
    }

    fun getMultipleImagesFromIntent(intent: Intent): List<Uri> {
        return if (intent.action == Intent.ACTION_SEND_MULTIPLE &&
            intent.type?.startsWith("image/") == true
        ) {
            intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM) ?: emptyList()
        } else {
            emptyList()
        }
    }
}
