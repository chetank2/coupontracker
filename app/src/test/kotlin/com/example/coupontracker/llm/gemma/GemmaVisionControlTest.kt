package com.example.coupontracker.llm.gemma

import com.example.coupontracker.data.preferences.SecurePreferencesManager
import com.example.coupontracker.data.preferences.SecureWriteResult
import io.mockk.every
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import kotlinx.coroutines.test.runTest

class GemmaVisionControlTest {
    private val runtime = mockk<GemmaVisionRuntime>()
    private val preferences = mockk<SecurePreferencesManager>()

    @Test
    fun admissionPreferenceDoesNotQueryHealthOrPrepareTheRuntime() {
        val control = GemmaVisionControl(runtime, preferences)
        every { preferences.isGemmaVisionVerifierEnabled() } returnsMany listOf(false, true)
        assertEquals(false, control.enabledByUser())
        assertEquals(true, control.enabledByUser())
        io.mockk.verify { runtime wasNot io.mockk.Called }
    }

    @Test
    fun `ready model with user setting off is disabled not unavailable`() {
        every { runtime.currentHealth() } returns GemmaVisionRuntimeHealth(
            GemmaVisionRuntimeState.READY, "ready"
        )
        every { preferences.isGemmaVisionVerifierEnabled() } returns false

        val control = GemmaVisionControl(runtime, preferences)

        assertEquals(GemmaVisionControlState.DISABLED, control.current().state)
        assertEquals(
            GemmaVisionBlockReason.USER_DISABLED,
            assertThrows(GemmaVisionDisabledException::class.java) { control.requireEnabled() }.blockReason
        )
    }

    @Test
    fun `missing model is unavailable with typed reason`() {
        every { runtime.currentHealth() } returns GemmaVisionRuntimeHealth(
            GemmaVisionRuntimeState.NOT_INSTALLED, "missing"
        )

        val result = GemmaVisionControl(runtime, preferences).current()

        assertEquals(GemmaVisionControlState.UNAVAILABLE, result.state)
        assertEquals(GemmaVisionControlReason.MODEL_NOT_INSTALLED, result.reason)
        assertEquals(
            GemmaVisionBlockReason.MODEL_NOT_INSTALLED,
            GemmaVisionControl(runtime, preferences).gate().blockReason
        )
    }

    @Test
    fun `not tested runtime is denied with runtime not ready reason`() {
        every { runtime.currentHealth() } returns GemmaVisionRuntimeHealth(
            GemmaVisionRuntimeState.NOT_TESTED, "not tested"
        )

        val gate = GemmaVisionControl(runtime, preferences).gate()

        assertEquals(false, gate.allowed)
        assertEquals(GemmaVisionBlockReason.RUNTIME_NOT_READY, gate.blockReason)
    }

    @Test
    fun `enable writes secure setting only when runtime is ready`() {
        every { runtime.currentHealth() } returns GemmaVisionRuntimeHealth(
            GemmaVisionRuntimeState.READY, "ready"
        )
        every { preferences.setGemmaVisionVerifierEnabled(true) } returns SecureWriteResult.SUCCESS
        every { preferences.isGemmaVisionVerifierEnabled() } returns true

        assertEquals(
            GemmaVisionControlState.ENABLED,
            GemmaVisionControl(runtime, preferences).setEnabled(true).state
        )
    }

    @Test
    fun `enabled recovery state runs one recovery before allowing inference`() = runTest {
        every { runtime.currentHealth() } returnsMany listOf(
            GemmaVisionRuntimeHealth(GemmaVisionRuntimeState.RECOVERY_REQUIRED, "timeout"),
            GemmaVisionRuntimeHealth(GemmaVisionRuntimeState.READY, "recovered"),
            GemmaVisionRuntimeHealth(GemmaVisionRuntimeState.READY, "recovered")
        )
        every { preferences.isGemmaVisionVerifierEnabled() } returns true
        coEvery { runtime.recoverIfRequired() } returns GemmaVisionRuntimeHealth(
            GemmaVisionRuntimeState.READY, "recovered"
        )

        val gate = GemmaVisionControl(runtime, preferences).gateForInference()

        assertEquals(true, gate.allowed)
        assertEquals(null, gate.blockReason)
        coVerify(exactly = 1) { runtime.recoverIfRequired() }
    }

    @Test
    fun `disabled user does not trigger runtime recovery`() = runTest {
        every { runtime.currentHealth() } returns GemmaVisionRuntimeHealth(
            GemmaVisionRuntimeState.RECOVERY_REQUIRED, "timeout"
        )
        every { preferences.isGemmaVisionVerifierEnabled() } returns false

        val gate = GemmaVisionControl(runtime, preferences).gateForInference()

        assertEquals(false, gate.allowed)
        assertEquals(GemmaVisionBlockReason.USER_DISABLED, gate.blockReason)
        coVerify(exactly = 0) { runtime.recoverIfRequired() }
    }

    @Test
    fun `failed recovery remains denied with typed failure`() = runTest {
        every { runtime.currentHealth() } returnsMany listOf(
            GemmaVisionRuntimeHealth(GemmaVisionRuntimeState.RECOVERY_REQUIRED, "timeout"),
            GemmaVisionRuntimeHealth(GemmaVisionRuntimeState.FAILED, "health failed")
        )
        every { preferences.isGemmaVisionVerifierEnabled() } returns true
        coEvery { runtime.recoverIfRequired() } returns GemmaVisionRuntimeHealth(
            GemmaVisionRuntimeState.FAILED, "health failed"
        )

        val gate = GemmaVisionControl(runtime, preferences).gateForInference()

        assertEquals(false, gate.allowed)
        assertEquals(GemmaVisionBlockReason.HEALTH_CHECK_FAILED, gate.blockReason)
    }

    @Test
    fun `incompatible runtime remains denied without recovery`() = runTest {
        every { runtime.currentHealth() } returns GemmaVisionRuntimeHealth(
            GemmaVisionRuntimeState.INCOMPATIBLE_RUNTIME, "incompatible"
        )

        val gate = GemmaVisionControl(runtime, preferences).gateForInference()

        assertEquals(false, gate.allowed)
        assertEquals(GemmaVisionBlockReason.INCOMPATIBLE_RUNTIME, gate.blockReason)
        coVerify(exactly = 0) { runtime.recoverIfRequired() }
    }

    @Test
    fun `session preflight prepares enabled cold process before passive gate`() = runTest {
        every { preferences.isGemmaVisionVerifierEnabled() } returns true
        coEvery { runtime.ensureCurrentProcessReady() } returns GemmaVisionRuntimeHealth(
            GemmaVisionRuntimeState.READY, "verified in process"
        )
        every { runtime.currentHealth() } returns GemmaVisionRuntimeHealth(
            GemmaVisionRuntimeState.READY, "verified in process"
        )

        val decision = GemmaVisionControl(runtime, preferences).prepareSessionInference()

        assertEquals(true, decision.allowed)
        coVerify(exactly = 1) { runtime.ensureCurrentProcessReady() }
        coVerify(exactly = 0) { runtime.recoverIfRequired() }
    }

    @Test
    fun `disabled session preflight remains passive`() = runTest {
        every { preferences.isGemmaVisionVerifierEnabled() } returns false

        val decision = GemmaVisionControl(runtime, preferences).prepareSessionInference()

        assertEquals(false, decision.allowed)
        assertEquals(GemmaVisionBlockReason.USER_DISABLED, decision.blockReason)
        coVerify(exactly = 0) { runtime.ensureCurrentProcessReady() }
        coVerify(exactly = 0) { runtime.recoverIfRequired() }
    }

    @Test
    fun `known terminal runtime failure remains passive during session preflight`() = runTest {
        every { preferences.isGemmaVisionVerifierEnabled() } returns true
        every { runtime.currentHealth() } returns GemmaVisionRuntimeHealth(
            GemmaVisionRuntimeState.INCOMPATIBLE_RUNTIME, "incompatible"
        )

        val decision = GemmaVisionControl(runtime, preferences).prepareSessionInference()

        assertEquals(false, decision.allowed)
        assertEquals(GemmaVisionBlockReason.INCOMPATIBLE_RUNTIME, decision.blockReason)
        coVerify(exactly = 0) { runtime.ensureCurrentProcessReady() }
    }

    @Test
    fun `not tested session preflight performs one ordinary runtime preparation`() = runTest {
        every { preferences.isGemmaVisionVerifierEnabled() } returns true
        every { runtime.currentHealth() } returnsMany listOf(
            GemmaVisionRuntimeHealth(GemmaVisionRuntimeState.NOT_TESTED, "not tested"),
            GemmaVisionRuntimeHealth(GemmaVisionRuntimeState.READY, "verified in process")
        )
        coEvery { runtime.ensureCurrentProcessReady() } returns GemmaVisionRuntimeHealth(
            GemmaVisionRuntimeState.READY, "verified in process"
        )

        val decision = GemmaVisionControl(runtime, preferences).prepareSessionInference()

        assertEquals(true, decision.allowed)
        assertEquals(null, decision.blockReason)
        coVerify(exactly = 1) { runtime.ensureCurrentProcessReady() }
        coVerify(exactly = 0) { runtime.recoverIfRequired() }
    }

    @Test
    fun `failed session preflight performs no runtime preparation`() = runTest {
        every { preferences.isGemmaVisionVerifierEnabled() } returns true
        every { runtime.currentHealth() } returns GemmaVisionRuntimeHealth(
            GemmaVisionRuntimeState.FAILED, "failed"
        )

        val decision = GemmaVisionControl(runtime, preferences).prepareSessionInference()

        assertEquals(false, decision.allowed)
        assertEquals(GemmaVisionBlockReason.HEALTH_CHECK_FAILED, decision.blockReason)
        coVerify(exactly = 0) { runtime.ensureCurrentProcessReady() }
    }

    @Test
    fun `missing model session preflight performs no runtime preparation`() = runTest {
        every { preferences.isGemmaVisionVerifierEnabled() } returns true
        every { runtime.currentHealth() } returns GemmaVisionRuntimeHealth(
            GemmaVisionRuntimeState.NOT_INSTALLED, "missing"
        )

        val decision = GemmaVisionControl(runtime, preferences).prepareSessionInference()

        assertEquals(false, decision.allowed)
        assertEquals(GemmaVisionBlockReason.MODEL_NOT_INSTALLED, decision.blockReason)
        coVerify(exactly = 0) { runtime.ensureCurrentProcessReady() }
    }

    @Test
    fun `ordinary gate never prepares current process`() {
        every { runtime.currentHealth() } returns GemmaVisionRuntimeHealth(
            GemmaVisionRuntimeState.READY, "persisted ready"
        )
        every { preferences.isGemmaVisionVerifierEnabled() } returns true

        assertEquals(true, GemmaVisionControl(runtime, preferences).gate().allowed)

        coVerify(exactly = 0) { runtime.ensureCurrentProcessReady() }
    }

    @Test fun ownedFieldRequiresEnabledReturningHealthAndChecksAgainAfterPreparation() = runTest {
        val control = GemmaVisionControl(runtime, preferences)
        var enabled = false
        every { preferences.isGemmaVisionVerifierEnabled() } answers { enabled }
        every { runtime.currentHealth() } returns GemmaVisionRuntimeHealth(GemmaVisionRuntimeState.READY, "installed")
        assertEquals(GemmaVisionBlockReason.USER_DISABLED, control.prepareOwnedField().blockReason)
        coVerify(exactly = 0) { runtime.prepareOwnedField() }
        enabled = true
        coEvery { runtime.prepareOwnedField() } returns Unit
        assertEquals(true, control.prepareOwnedField().allowed)
        coEvery { runtime.prepareOwnedField() } answers { enabled = false }
        assertEquals(GemmaVisionBlockReason.USER_DISABLED, control.prepareOwnedField().blockReason)
        coVerify(exactly = 0) { runtime.ensureCurrentProcessReady() }
    }

    @Test fun freshRecoveryAndDeniedFieldRequestsRetainTheSessionPolicy() = runTest {
        val control = GemmaVisionControl(runtime, preferences)
        every { preferences.isGemmaVisionVerifierEnabled() } returns true
        coEvery { runtime.ensureCurrentProcessReady() } returns GemmaVisionRuntimeHealth(GemmaVisionRuntimeState.FAILED, "failed")
        for (state in listOf(GemmaVisionRuntimeState.NOT_TESTED, GemmaVisionRuntimeState.RECOVERY_REQUIRED,
            GemmaVisionRuntimeState.NOT_INSTALLED, GemmaVisionRuntimeState.INCOMPATIBLE_RUNTIME, GemmaVisionRuntimeState.FAILED)) {
            every { runtime.currentHealth() } returns GemmaVisionRuntimeHealth(state, "not ready")
            assertEquals(false, control.prepareOwnedField().allowed)
        }
        coVerify(exactly = 2) { runtime.ensureCurrentProcessReady() }
        coVerify(exactly = 0) { runtime.prepareOwnedField() }
    }
}
