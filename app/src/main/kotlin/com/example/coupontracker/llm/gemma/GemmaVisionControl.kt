package com.example.coupontracker.llm.gemma

import com.example.coupontracker.data.preferences.SecurePreferencesManager
import com.example.coupontracker.data.preferences.SecureWriteResult
import javax.inject.Inject
import javax.inject.Singleton

enum class GemmaVisionControlState { ENABLED, DISABLED, UNAVAILABLE }

enum class GemmaVisionControlReason {
    ENABLED_BY_USER,
    DISABLED_BY_USER,
    MODEL_NOT_INSTALLED,
    RUNTIME_NOT_READY,
    RECOVERY_REQUIRED,
    INCOMPATIBLE_RUNTIME,
    HEALTH_CHECK_FAILED,
    SECURE_SETTING_WRITE_FAILED
}

enum class GemmaVisionBlockReason {
    USER_DISABLED,
    MODEL_NOT_INSTALLED,
    RUNTIME_NOT_READY,
    RECOVERY_REQUIRED,
    INCOMPATIBLE_RUNTIME,
    HEALTH_CHECK_FAILED,
    SECURE_SETTING_UNAVAILABLE
}

data class GemmaVisionGateDecision(
    val requested: Boolean,
    val allowed: Boolean,
    val blockReason: GemmaVisionBlockReason? = null
)

data class GemmaVisionControlSnapshot(
    val state: GemmaVisionControlState,
    val reason: GemmaVisionControlReason
)

class GemmaVisionDisabledException(
    val blockReason: GemmaVisionBlockReason
) : IllegalStateException("Gemma vision gate denied: ${blockReason.name}")

/** Typed gate shared by Settings and every Gemma visual inference entry point. */
@Singleton
class GemmaVisionControl @Inject constructor(
    private val runtime: GemmaVisionRuntime,
    private val preferences: SecurePreferencesManager
) {
    /** Check the user's choice before a field claim, independently of cold-start readiness. */
    internal fun enabledByUser(): Boolean = preferences.isGemmaVisionVerifierEnabled()

    fun current(): GemmaVisionControlSnapshot {
        val health = runtime.currentHealth()
        if (health.state != GemmaVisionRuntimeState.READY) {
            val reason = when (health.state) {
                GemmaVisionRuntimeState.NOT_INSTALLED -> GemmaVisionControlReason.MODEL_NOT_INSTALLED
                GemmaVisionRuntimeState.RECOVERY_REQUIRED -> GemmaVisionControlReason.RECOVERY_REQUIRED
                GemmaVisionRuntimeState.INCOMPATIBLE_RUNTIME -> GemmaVisionControlReason.INCOMPATIBLE_RUNTIME
                GemmaVisionRuntimeState.FAILED -> GemmaVisionControlReason.HEALTH_CHECK_FAILED
                else -> GemmaVisionControlReason.RUNTIME_NOT_READY
            }
            return GemmaVisionControlSnapshot(GemmaVisionControlState.UNAVAILABLE, reason)
        }
        return if (preferences.isGemmaVisionVerifierEnabled()) {
            GemmaVisionControlSnapshot(
                GemmaVisionControlState.ENABLED,
                GemmaVisionControlReason.ENABLED_BY_USER
            )
        } else {
            GemmaVisionControlSnapshot(
                GemmaVisionControlState.DISABLED,
                GemmaVisionControlReason.DISABLED_BY_USER
            )
        }
    }

    fun requireEnabled(): GemmaVisionControlSnapshot = current().also {
        if (it.state != GemmaVisionControlState.ENABLED) {
            throw GemmaVisionDisabledException(requireNotNull(gate().blockReason))
        }
    }

    suspend fun requireEnabledForInference(): GemmaVisionControlSnapshot {
        val decision = gateForInference()
        if (!decision.allowed) {
            throw GemmaVisionDisabledException(requireNotNull(decision.blockReason))
        }
        return current()
    }

    /** Recovery is attempted only for enabled users and only from the typed recovery state. */
    suspend fun gateForInference(): GemmaVisionGateDecision {
        if (runtime.currentHealth().state == GemmaVisionRuntimeState.RECOVERY_REQUIRED) {
            if (!preferences.isGemmaVisionVerifierEnabled()) {
                return GemmaVisionGateDecision(
                    requested = true,
                    allowed = false,
                    blockReason = GemmaVisionBlockReason.USER_DISABLED
                )
            }
            runtime.recoverIfRequired()
        }
        return gate()
    }

    /** Returning verified installations can use the immediately following owned crop as proof. */
    internal suspend fun prepareOwnedField(): GemmaVisionGateDecision {
        if (!preferences.isGemmaVisionVerifierEnabled() ||
            runtime.currentHealth().state != GemmaVisionRuntimeState.READY
        ) return prepareSessionInference()
        runtime.prepareOwnedField()
        return gate()
    }

    /** Ordinary preflight still proves a cold process before scheduling work. */
    suspend fun prepareSessionInference(): GemmaVisionGateDecision {
        if (!preferences.isGemmaVisionVerifierEnabled()) {
            return GemmaVisionGateDecision(
                requested = true,
                allowed = false,
                blockReason = GemmaVisionBlockReason.USER_DISABLED
            )
        }
        when (runtime.currentHealth().state) {
            GemmaVisionRuntimeState.NOT_INSTALLED,
            GemmaVisionRuntimeState.INCOMPATIBLE_RUNTIME,
            GemmaVisionRuntimeState.FAILED -> return gate()
            else -> Unit
        }
        runtime.ensureCurrentProcessReady()
        return gate()
    }

    fun gate(): GemmaVisionGateDecision {
        val snapshot = current()
        val blocked = when (snapshot.reason) {
            GemmaVisionControlReason.DISABLED_BY_USER -> GemmaVisionBlockReason.USER_DISABLED
            GemmaVisionControlReason.MODEL_NOT_INSTALLED -> GemmaVisionBlockReason.MODEL_NOT_INSTALLED
            GemmaVisionControlReason.RUNTIME_NOT_READY -> GemmaVisionBlockReason.RUNTIME_NOT_READY
            GemmaVisionControlReason.RECOVERY_REQUIRED -> GemmaVisionBlockReason.RECOVERY_REQUIRED
            GemmaVisionControlReason.INCOMPATIBLE_RUNTIME -> GemmaVisionBlockReason.INCOMPATIBLE_RUNTIME
            GemmaVisionControlReason.HEALTH_CHECK_FAILED -> GemmaVisionBlockReason.HEALTH_CHECK_FAILED
            GemmaVisionControlReason.SECURE_SETTING_WRITE_FAILED -> GemmaVisionBlockReason.SECURE_SETTING_UNAVAILABLE
            GemmaVisionControlReason.ENABLED_BY_USER -> null
        }
        return GemmaVisionGateDecision(
            requested = true,
            allowed = snapshot.state == GemmaVisionControlState.ENABLED,
            blockReason = blocked
        )
    }

    fun setEnabled(enabled: Boolean): GemmaVisionControlSnapshot {
        if (enabled && runtime.currentHealth().state != GemmaVisionRuntimeState.READY) return current()
        if (preferences.setGemmaVisionVerifierEnabled(enabled) != SecureWriteResult.SUCCESS) {
            return GemmaVisionControlSnapshot(
                GemmaVisionControlState.UNAVAILABLE,
                GemmaVisionControlReason.SECURE_SETTING_WRITE_FAILED
            )
        }
        return current()
    }
}
