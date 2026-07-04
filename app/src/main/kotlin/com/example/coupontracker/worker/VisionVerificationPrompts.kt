package com.example.coupontracker.worker

import com.example.coupontracker.extraction.vision.GemmaVisionPrompts

internal object VisionVerificationPrompts {
    fun verification(): String = GemmaVisionPrompts.VERIFICATION

    fun layout(): String = GemmaVisionPrompts.LAYOUT

    fun fieldLabels(): String = GemmaVisionPrompts.FIELD_LABELS
}
