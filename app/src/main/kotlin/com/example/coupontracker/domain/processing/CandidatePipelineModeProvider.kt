package com.example.coupontracker.domain.processing

import android.content.SharedPreferences
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CandidatePipelineModeProvider @Inject constructor(
    private val preferences: SharedPreferences
) {
    @Synchronized
    fun current(): CandidatePipelineMode {
        val stored = preferences.getString(KEY, null)
        val parsed = CandidatePipelineMode.entries.firstOrNull { it.name == stored }
        if (preferences.getInt(SEMANTICS_VERSION_KEY, 0) >= CURRENT_SEMANTICS_VERSION) {
            return parsed ?: DEFAULT_MODE
        }
        val migrated = when (parsed) {
            CandidatePipelineMode.OFF -> CandidatePipelineMode.OFF
            CandidatePipelineMode.AUTHORITATIVE_SINGLE ->
                CandidatePipelineMode.AUTHORITATIVE_SINGLE
            CandidatePipelineMode.AUTHORITATIVE_MULTI ->
                CandidatePipelineMode.AUTHORITATIVE_MULTI
            CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY,
            CandidatePipelineMode.SHADOW,
            null -> DEFAULT_MODE
        }
        preferences.edit()
            .putString(KEY, migrated.name)
            .putInt(SEMANTICS_VERSION_KEY, CURRENT_SEMANTICS_VERSION)
            .apply()
        return migrated
    }

    @Synchronized
    fun set(mode: CandidatePipelineMode) {
        preferences.edit()
            .putString(KEY, mode.name)
            .putInt(SEMANTICS_VERSION_KEY, CURRENT_SEMANTICS_VERSION)
            .apply()
    }

    fun effectiveCurrent(): CandidatePipelineMode {
        val configured = current()
        return CandidatePipelineReleasePolicy.resolve(
            configuredMode = configured,
            requestedMode = configured
        ).effectiveMode
    }

    companion object {
        const val KEY = "candidate_pipeline_mode"
        const val SEMANTICS_VERSION_KEY = "candidate_pipeline_mode_semantics_version"
        const val CURRENT_SEMANTICS_VERSION = 1
        val DEFAULT_MODE = CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY
    }
}
