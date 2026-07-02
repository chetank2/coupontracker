package com.example.coupontracker.ocr

class TesseractHealthGate(
    private val maxInitFailures: Int = 1
) {
    private var consecutiveInitFailures: Int = 0
    private var unhealthyReason: String? = null

    @Synchronized
    fun shouldAttemptInitialization(): Boolean = unhealthyReason == null

    @Synchronized
    fun recordSuccess() {
        consecutiveInitFailures = 0
        unhealthyReason = null
    }

    @Synchronized
    fun recordInitFailure(reason: String?) {
        consecutiveInitFailures += 1
        if (consecutiveInitFailures >= maxInitFailures) {
            unhealthyReason = reason?.takeIf { it.isNotBlank() }
                ?: "Tesseract initialization failed"
        }
    }

    @Synchronized
    fun status(): TesseractHealthStatus {
        return TesseractHealthStatus(
            healthy = unhealthyReason == null,
            consecutiveInitFailures = consecutiveInitFailures,
            unhealthyReason = unhealthyReason
        )
    }
}

data class TesseractHealthStatus(
    val healthy: Boolean,
    val consecutiveInitFailures: Int,
    val unhealthyReason: String?
)
