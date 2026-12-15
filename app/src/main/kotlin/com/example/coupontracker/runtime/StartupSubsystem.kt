package com.example.coupontracker.runtime

enum class StartupSubsystemScope { FOUNDATIONAL, OPTIONAL }

data class StartupSubsystemResult(
    val outcome: StartupEventOutcome = StartupEventOutcome.SUCCEEDED,
    val code: String? = null
)

interface StartupSubsystem {
    val id: String
    val scope: StartupSubsystemScope
    suspend fun initialize(): StartupSubsystemResult
    fun isExpectedOptionalFailure(error: Exception): Boolean = false
}
