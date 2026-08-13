package com.example.coupontracker.runtime

enum class StartupEventOutcome { SUCCEEDED, RECOVERED, FAILED_OPTIONAL, FAILED_FOUNDATIONAL, FAILED_FATAL }

data class StartupEvent(
    val subsystem: String,
    val outcome: StartupEventOutcome,
    val code: String? = null,
    val occurredAt: Long = System.currentTimeMillis()
)
