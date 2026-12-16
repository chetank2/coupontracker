package com.example.coupontracker.llm.gemma

import com.example.couponprototype.CouponFieldRequest
import com.example.couponprototype.FieldReply
import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.example.coupontracker.model.ModelPaths
import com.example.coupontracker.extraction.vision.VisionRuntimePolicy
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkObject
import io.mockk.verify
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class GemmaVisionRuntimeTest {
    private lateinit var context: Context
    private lateinit var model: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(HEALTH_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
        model = File(context.cacheDir, "gemma-health-model.task").apply {
            writeText("installed-test-model")
        }
        mockkObject(ModelPaths)
        every { ModelPaths.getGemmaVisionInstallStatus(any()) } returns
            ModelPaths.GemmaVisionInstallStatus(true, "installed", model)
    }

    @After
    fun tearDown() {
        unmockkObject(ModelPaths)
        model.delete()
    }

    @Test
    fun `OpenCL loader failure is classified as incompatible runtime`() {
        assertEquals(
            GemmaVisionRuntimeState.INCOMPATIBLE_RUNTIME,
            GemmaVisionRuntime.classifyFailure(
                "Can not open OpenCL library: libvndksupport.so not found"
            )
        )
        assertEquals(
            GemmaVisionRuntimeState.INCOMPATIBLE_RUNTIME,
            GemmaVisionRuntime.classifyFailure(
                "llm_vision_inference_runner_cl.cc ModifyGraphWithDelegate returned kTfLiteError"
            )
        )
    }

    @Test
    fun `ordinary inference failure requires a bounded health probe`() {
        assertEquals(
            GemmaVisionInferenceFailureDisposition.RECOVERY_REQUIRED,
            IllegalStateException("Malformed model metadata")
                .inferenceFailureDisposition()
        )
    }

    @Test
    fun `non runtime unsupported message requires recovery instead of incompatibility`() {
        assertEquals(
            GemmaVisionInferenceFailureDisposition.RECOVERY_REQUIRED,
            IllegalStateException("unsupported response schema")
                .inferenceFailureDisposition()
        )
        assertEquals(
            GemmaVisionInferenceFailureDisposition.PERMANENT_RUNTIME,
            IllegalStateException("OpenCL delegate unavailable")
                .inferenceFailureDisposition()
        )
    }

    @Test
    fun `admission recovery fence preserves permanent health states`() = runBlocking {
        listOf(
            GemmaVisionRuntimeState.INCOMPATIBLE_RUNTIME,
            GemmaVisionRuntimeState.FAILED
        ).forEach { permanentState ->
            markHealth(permanentState)
            val gateway = readyGateway()
            coEvery { gateway.infer(any(), any(), any(), any(), any(), any()) } throws
                GemmaVisionRuntimeRecoveryPendingException()
            val runtime = GemmaVisionRuntime(context, gateway)
            val bitmap = android.graphics.Bitmap.createBitmap(
                32,
                32,
                android.graphics.Bitmap.Config.ARGB_8888
            )

            runCatching { runtime.runVisionInferenceOrThrow(bitmap, "queued request") }
            bitmap.recycle()

            assertEquals(permanentState, runtime.currentHealth().state)
        }
    }

    @Test
    fun `request output failures remain local to the current inference`() = runBlocking {
        val requestLocalCodes = listOf(
            GemmaVisionGenerationFailureCode.CONTEXT_OVERFLOW,
            GemmaVisionGenerationFailureCode.OUTPUT_LIMIT,
            GemmaVisionGenerationFailureCode.TRUNCATED,
            GemmaVisionGenerationFailureCode.FRAMING_INVALID,
            GemmaVisionGenerationFailureCode.JSON_SYNTAX_INVALID
        )

        requestLocalCodes.forEach { code ->
            markReady()
            val gateway = readyGateway()
            val failure = GemmaVisionGenerationException(
                code = code,
                requestKind = GemmaVisionRequestKind.MEASURED_CLASSIFICATION
            )
            coEvery { gateway.infer(any(), any(), any(), any(), any(), any()) } throws failure
            val runtime = GemmaVisionRuntime(context, gateway)
            val bitmap = android.graphics.Bitmap.createBitmap(
                32,
                32,
                android.graphics.Bitmap.Config.ARGB_8888
            )

            val thrown = runCatching {
                runtime.runVisionInferenceOrThrow(bitmap, "layout request")
            }.exceptionOrNull()
            bitmap.recycle()

            assertEquals(failure, thrown)
            assertEquals(code, (thrown as GemmaVisionGenerationException).code)
            assertEquals(GemmaVisionRuntimeState.READY, runtime.currentHealth().state)
            coVerify(exactly = 0) { gateway.prepare(any(), any(), any(), any()) }
            verify(exactly = 0) { gateway.shutdown() }
        }
    }

    @Test
    fun `streaming unavailable requires recovery and next readiness performs one probe`() =
        runBlocking {
            markReady()
            var inferenceCount = 0
            val gateway = readyGateway()
            coEvery { gateway.infer(any(), any(), any(), any(), any(), any()) } coAnswers {
                inferenceCount++
                if (inferenceCount == 1) {
                    throw GemmaVisionGenerationException(
                        code = GemmaVisionGenerationFailureCode.STREAMING_UNAVAILABLE,
                        requestKind = GemmaVisionRequestKind.MEASURED_CLASSIFICATION
                    )
                }
                arg<() -> Unit>(4).invoke()
                "READY"
            }
            val runtime = GemmaVisionRuntime(context, gateway)
            val bitmap = android.graphics.Bitmap.createBitmap(
                32,
                32,
                android.graphics.Bitmap.Config.ARGB_8888
            )

            runCatching { runtime.runVisionInferenceOrThrow(bitmap, "layout request") }
            assertEquals(GemmaVisionRuntimeState.RECOVERY_REQUIRED, runtime.currentHealth().state)
            assertEquals(
                GemmaVisionRecoveryIncident.STREAMING_UNAVAILABLE,
                runtime.currentHealth().recoveryIncident
            )

            assertEquals(GemmaVisionRuntimeState.READY, runtime.ensureCurrentProcessReady().state)
            bitmap.recycle()
            coVerify(exactly = 1) {
                gateway.prepare(
                    "recovery_health_check_prepare",
                    GemmaVisionRuntime.ENGINE_PREPARE_TIMEOUT_MS,
                    GemmaVisionGenerationBudgetPolicy.health(),
                    true
                )
            }
            coVerify(exactly = 2) { gateway.infer(any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun `unknown inference failure requires recovery instead of persisting failed`() = runBlocking {
        markReady()
        val gateway = readyGateway()
        coEvery { gateway.infer(any(), any(), any(), any(), any(), any()) } throws
            IllegalStateException("unexpected inference failure")
        val runtime = GemmaVisionRuntime(context, gateway)
        val bitmap = android.graphics.Bitmap.createBitmap(
            32,
            32,
            android.graphics.Bitmap.Config.ARGB_8888
        )

        runCatching { runtime.runVisionInferenceOrThrow(bitmap, "layout request") }
        bitmap.recycle()

        assertEquals(GemmaVisionRuntimeState.RECOVERY_REQUIRED, runtime.currentHealth().state)
        assertEquals(
            GemmaVisionRecoveryIncident.UNKNOWN_ENGINE_STATE,
            runtime.currentHealth().recoveryIncident
        )
    }

    @Test
    fun `only specifically identified legacy timeout is reclassified`() {
        assertEquals(
            GemmaVisionRecoveryIncident.TIMEOUT,
            GemmaVisionRuntime.legacyRecoveryIncident(
                "Gemma Vision layout timed out after 150000ms"
            )
        )
        assertEquals(
            null,
            GemmaVisionRuntime.legacyRecoveryIncident("Health check failed")
        )
        assertEquals(
            null,
            GemmaVisionRuntime.legacyRecoveryIncident("operation timed out")
        )
    }

    @Test
    fun `dedicated service death requires fresh runtime recovery`() {
        assertEquals(
            GemmaVisionRecoveryIncident.SERVICE_DIED,
            GemmaVisionServiceDiedException().recoveryIncidentOrNull()
        )
    }

    @Test
    fun `warm health check reuses prepared gateway and applies fresh response deadline`() =
        runBlocking {
            val gateway = readyGateway()
            val options = slot<GemmaVisionRuntime.VisionRequestOptions>()
            val runtime = GemmaVisionRuntime(context, gateway)

            val health = runtime.runHealthCheck()

            assertEquals(GemmaVisionRuntimeState.READY, health.state)
            coVerify(exactly = 0) { gateway.prepare(any(), any(), any(), any()) }
            verify(exactly = 0) { gateway.shutdown() }
            coVerify(exactly = 1) {
                gateway.infer(any(), "Reply with exactly READY.", capture(options), any(), any(), any())
            }
            assertEquals("health_check", options.captured.stage)
            assertEquals(
                VisionRuntimePolicy.default().fieldLabelResponseTimeoutMs,
                options.captured.responseTimeoutMs
            )
        }

    @Test
    fun `cold health check prepares engine before starting response deadline`() = runBlocking {
        val gateway = readyGateway(isReady = false)
        val options = slot<GemmaVisionRuntime.VisionRequestOptions>()
        val runtime = GemmaVisionRuntime(context, gateway)

        val health = runtime.runHealthCheck()

        assertEquals(GemmaVisionRuntimeState.READY, health.state)
        coVerify(exactly = 1) {
            gateway.prepare(
                "health_check_prepare",
                GemmaVisionRuntime.ENGINE_PREPARE_TIMEOUT_MS,
                GemmaVisionGenerationBudgetPolicy.health(),
                false
            )
        }
        coVerify(exactly = 1) { gateway.infer(any(), any(), capture(options), any(), any(), any()) }
        coVerifyOrder {
            gateway.prepare(
                "health_check_prepare",
                GemmaVisionRuntime.ENGINE_PREPARE_TIMEOUT_MS,
                GemmaVisionGenerationBudgetPolicy.health(),
                false
            )
            gateway.infer(any(), any(), any(), any(), any(), any())
        }
        assertEquals(
            VisionRuntimePolicy.default().fieldLabelResponseTimeoutMs,
            options.captured.responseTimeoutMs
        )
    }

    @Test
    fun `health accepts a response budget above thirty seconds from ordinary policy`() =
        runBlocking {
            val gateway = readyGateway()
            val options = mutableListOf<GemmaVisionRuntime.VisionRequestOptions>()
            coEvery {
                gateway.infer(any(), any(), capture(options), any(), any(), any())
            } coAnswers {
                arg<() -> Unit>(4).invoke()
                "READY"
            }
            val ordinaryPolicy = VisionRuntimePolicy.default()
                .copy(fieldLabelResponseTimeoutMs = 45_000L)
            val runtime = GemmaVisionRuntime(context, gateway, ordinaryPolicy)
            val inferenceBitmap = android.graphics.Bitmap.createBitmap(
                32,
                32,
                android.graphics.Bitmap.Config.ARGB_8888
            )

            runtime.runVisionInferenceOrThrow(inferenceBitmap, "ordinary request")
            val health = runtime.runHealthCheck()
            inferenceBitmap.recycle()

            assertEquals(GemmaVisionRuntimeState.READY, health.state)
            assertEquals(listOf(45_000L, 45_000L), options.map { it.responseTimeoutMs })
            assertTrue(options.all { it.responseTimeoutMs > 30_000L })
            assertTrue(options.all {
                it.responseTimeoutMs <= VisionRuntimePolicy.default().fieldLabelResponseTimeoutMs
            })
        }

    @Test
    fun `twenty cold process readiness callers coalesce one prepare and 32 pixel probe`() = runBlocking {
        var ready = false
        val probeStarted = CompletableDeferred<Unit>()
        val releaseProbe = CompletableDeferred<Unit>()
        val gateway = mockk<GemmaVisionRemoteGateway>()
        every { gateway.isReady } answers { ready }
        coEvery { gateway.prepare(any(), any(), any(), any()) } answers { ready = true }
        coEvery { gateway.infer(any(), any(), any(), any(), any(), any()) } coAnswers {
            probeStarted.complete(Unit)
            releaseProbe.await()
            arg<() -> Unit>(4).invoke()
            "READY"
        }
        val runtime = GemmaVisionRuntime(context, gateway)

        val first = async { runtime.ensureCurrentProcessReady() }
        probeStarted.await()
        val concurrent = List(19) { async { runtime.ensureCurrentProcessReady() } }
        yield()
        releaseProbe.complete(Unit)

        assertEquals(GemmaVisionRuntimeState.READY, first.await().state)
        assertEquals(
            List(19) { GemmaVisionRuntimeState.READY },
            concurrent.map { it.await().state }
        )
        coVerify(exactly = 1) {
            gateway.prepare(
                "health_check_prepare",
                GemmaVisionRuntime.ENGINE_PREPARE_TIMEOUT_MS,
                GemmaVisionGenerationBudgetPolicy.health(),
                false
            )
        }
        coVerify(exactly = 1) {
            gateway.infer(
                match { it.width == 32 && it.height == 32 },
                "Reply with exactly READY.",
                match {
                    it.stage == "health_check" &&
                        it.maxImageEdge == 32 &&
                        it.responseTimeoutMs ==
                            VisionRuntimePolicy.default().fieldLabelResponseTimeoutMs
                },
                any(),
                any(),
                any()
            )
        }
    }

    @Test
    fun `completed current process readiness makes later ensure a warm no op`() = runBlocking {
        var ready = false
        val gateway = mockk<GemmaVisionRemoteGateway>()
        every { gateway.isReady } answers { ready }
        coEvery { gateway.prepare(any(), any(), any(), any()) } answers { ready = true }
        coEvery { gateway.infer(any(), any(), any(), any(), any(), any()) } coAnswers {
            arg<() -> Unit>(4).invoke()
            "READY"
        }
        markReady()
        val runtime = GemmaVisionRuntime(context, gateway)

        assertEquals(GemmaVisionRuntimeState.READY, runtime.ensureCurrentProcessReady().state)
        assertEquals(GemmaVisionRuntimeState.READY, runtime.ensureCurrentProcessReady().state)

        coVerify(exactly = 1) { gateway.prepare(any(), any(), any(), any()) }
        coVerify(exactly = 1) { gateway.infer(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `text admission invalidates warm vision engine even after text failure`() = runBlocking {
        val gateway = readyGateway()
        coEvery { gateway.infer(any(), any(), any(), any(), any(), any()) } coAnswers {
            arg<() -> Unit>(4).invoke()
            "READY"
        }
        coEvery { gateway.inferText(any(), any(), any(), any()) } coAnswers {
            arg<suspend () -> Unit>(3).invoke()
            throw java.util.concurrent.TimeoutException()
        }
        markReady()
        val runtime = GemmaVisionRuntime(context, gateway)
        runtime.ensureCurrentProcessReady()
        var admitted = 0
        val failure = runCatching { runtime.labelText("sample.task", CouponFieldRequest(FieldReply.NUMBER, "prompt")) { admitted++ } }
        assertTrue(failure.exceptionOrNull() is java.util.concurrent.TimeoutException)
        assertEquals(1, admitted)
        assertEquals(GemmaVisionRuntimeState.READY, runtime.ensureCurrentProcessReady().state)
        coVerify(exactly = 2) { gateway.infer(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `release preserves Gemma readiness and does not bind a missing service`() = runBlocking {
        val file = "b".repeat(64) + ".litertlm"
        assertTrue(GemmaVisionRuntime(context, GemmaVisionRemoteGateway(context)).releaseLiteRt(file))
        val gateway = readyGateway()
        coEvery { gateway.releaseLiteRt(file) } just Runs
        markReady()
        val runtime = GemmaVisionRuntime(context, gateway)
        runtime.ensureCurrentProcessReady()
        assertTrue(runtime.releaseLiteRt(file))
        assertEquals(GemmaVisionRuntimeState.READY, runtime.ensureCurrentProcessReady().state)
        coVerify(exactly = 1) { gateway.infer(any(), any(), any(), any(), any(), any()) }
        verify(exactly = 0) { gateway.shutdown() }
    }

    @Test
    fun `release waits for the active custom image request`() = runBlocking {
        val gateway = readyGateway()
        val image = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888)
        val request = LiteRtVisionRequest("a".repeat(64) + ".litertlm", "read", LiteRtVisionReply.OFFER_LINE)
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        coEvery { gateway.inferLiteRt(any(), any(), any(), any()) } coAnswers {
            started.complete(Unit)
            finish.await()
            "done"
        }
        coEvery { gateway.releaseLiteRt(any()) } just Runs
        val runtime = GemmaVisionRuntime(context, gateway)
        val inference = async { runtime.inferLiteRt(image, request) }
        started.await()
        val cleanup = async { runtime.releaseLiteRt(request.filename) }
        yield()
        coVerify(exactly = 0) { gateway.releaseLiteRt(any()) }
        finish.complete(Unit)
        assertEquals("done", inference.await())
        assertTrue(cleanup.await())
        image.recycle()
    }

    @Test
    fun `custom image admission invalidates warm vision even after timeout`() = runBlocking {
        val gateway = readyGateway()
        val image = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888)
        val request = LiteRtVisionRequest("a".repeat(64) + ".litertlm", "read", LiteRtVisionReply.IMAGE_PROBE)
        coEvery { gateway.inferLiteRt(image, request, 123L, any()) } coAnswers {
            arg<suspend () -> Unit>(3).invoke()
            throw java.util.concurrent.TimeoutException()
        }
        markReady()
        val runtime = GemmaVisionRuntime(context, gateway)
        runtime.ensureCurrentProcessReady()
        var admitted = 0
        val failure = runCatching { runtime.inferLiteRt(image, request, 123L) { admitted++ } }
        assertTrue(failure.exceptionOrNull() is java.util.concurrent.TimeoutException)
        assertEquals(1, admitted)
        assertEquals(GemmaVisionRuntimeState.READY, runtime.ensureCurrentProcessReady().state)
        coVerify(exactly = 2) { gateway.infer(any(), any(), any(), any(), any(), any()) }
        coVerify(exactly = 1) { gateway.inferLiteRt(any(), any(), any(), any()) }
        image.recycle()
    }

    @Test
    fun `owner cancellation before dispatch keeps the current backend warm`() = runBlocking {
        val gateway = readyGateway()
        val image = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888)
        val request = LiteRtVisionRequest("a".repeat(64) + ".litertlm", "read", LiteRtVisionReply.OFFER_LINE)
        coEvery { gateway.inferLiteRt(any(), any(), any(), any()) } coAnswers {
            arg<suspend () -> Unit>(3).invoke()
            error("Unexpected dispatch")
        }
        markReady()
        val runtime = GemmaVisionRuntime(context, gateway)
        runtime.ensureCurrentProcessReady()
        val result = runCatching {
            runtime.inferLiteRt(image, request) { throw kotlinx.coroutines.CancellationException() }
        }
        assertTrue(result.exceptionOrNull() is kotlinx.coroutines.CancellationException)
        assertEquals(GemmaVisionRuntimeState.READY, runtime.ensureCurrentProcessReady().state)
        coVerify(exactly = 1) { gateway.infer(any(), any(), any(), any(), any(), any()) }
        image.recycle()
    }

    @Test
    fun `not tested state performs one non recovery current process health probe`() = runBlocking {
        val gateway = readyGateway(isReady = false)
        val runtime = GemmaVisionRuntime(context, gateway)

        val health = runtime.ensureCurrentProcessReady()

        assertEquals(GemmaVisionRuntimeState.READY, health.state)
        coVerify(exactly = 1) {
            gateway.prepare(
                "health_check_prepare",
                GemmaVisionRuntime.ENGINE_PREPARE_TIMEOUT_MS,
                GemmaVisionGenerationBudgetPolicy.health(),
                false
            )
        }
        coVerify(exactly = 1) {
            gateway.infer(
                match { it.width == 32 && it.height == 32 },
                "Reply with exactly READY.",
                match { it.stage == "health_check" },
                any(),
                any(),
                any()
            )
        }
    }

    @Test
    fun `recovery performs exactly one admitted reset prepare and inference`() = runBlocking {
        val gateway = readyGateway()
        val options = slot<GemmaVisionRuntime.VisionRequestOptions>()
        markRecoveryRequired()
        val runtime = GemmaVisionRuntime(context, gateway)

        val health = runtime.runHealthCheck()

        assertEquals(GemmaVisionRuntimeState.READY, health.state)
        verify(exactly = 0) { gateway.shutdown() }
        coVerify(exactly = 1) {
            gateway.prepare(
                "recovery_health_check_prepare",
                GemmaVisionRuntime.ENGINE_PREPARE_TIMEOUT_MS,
                GemmaVisionGenerationBudgetPolicy.health(),
                true
            )
        }
        coVerify(exactly = 1) { gateway.infer(any(), any(), capture(options), any(), any(), any()) }
        coVerifyOrder {
            gateway.prepare(
                "recovery_health_check_prepare",
                GemmaVisionRuntime.ENGINE_PREPARE_TIMEOUT_MS,
                GemmaVisionGenerationBudgetPolicy.health(),
                true
            )
            gateway.infer(any(), any(), any(), any(), any(), any())
        }
        assertEquals("recovery_health_check", options.captured.stage)
        assertEquals(
            VisionRuntimePolicy.default().fieldLabelResponseTimeoutMs,
            options.captured.responseTimeoutMs
        )
    }

    @Test
    fun `recovery prepare failure starts no inference and does not retry`() = runBlocking {
        val gateway = readyGateway()
        coEvery {
            gateway.prepare(
                "recovery_health_check_prepare",
                GemmaVisionRuntime.ENGINE_PREPARE_TIMEOUT_MS,
                GemmaVisionGenerationBudgetPolicy.health(),
                true
            )
        } throws IllegalStateException("prepare failed")
        markRecoveryRequired()
        val runtime = GemmaVisionRuntime(context, gateway)

        val health = runtime.runHealthCheck()

        assertEquals(GemmaVisionRuntimeState.FAILED, health.state)
        verify(exactly = 0) { gateway.shutdown() }
        coVerify(exactly = 1) {
            gateway.prepare(
                "recovery_health_check_prepare",
                GemmaVisionRuntime.ENGINE_PREPARE_TIMEOUT_MS,
                GemmaVisionGenerationBudgetPolicy.health(),
                true
            )
        }
        coVerify(exactly = 0) { gateway.infer(any(), any(), any(), any(), any(), any()) }
    }

    private fun readyGateway(isReady: Boolean = true) = mockk<GemmaVisionRemoteGateway>().also {
        every { it.isReady } returns isReady
        every { it.shutdown() } just Runs
        coEvery { it.prepare(any(), any(), any(), any()) } returns Unit
        coEvery { it.infer(any(), any(), any(), any(), any(), any()) } coAnswers {
            arg<() -> Unit>(4).invoke()
            "READY"
        }
    }

    private fun markRecoveryRequired() {
        context.getSharedPreferences(HEALTH_PREFERENCES, Context.MODE_PRIVATE).edit()
            .putString("model_signature", "${model.length()}:${model.lastModified()}")
            .putString("runtime_state", GemmaVisionRuntimeState.RECOVERY_REQUIRED.name)
            .putString("runtime_message", "recovery required")
            .putString("recovery_incident", GemmaVisionRecoveryIncident.TIMEOUT.name)
            .putInt("recovery_attempt", 0)
            .commit()
    }

    private fun markReady() {
        markHealth(GemmaVisionRuntimeState.READY)
    }

    private fun markHealth(state: GemmaVisionRuntimeState) {
        context.getSharedPreferences(HEALTH_PREFERENCES, Context.MODE_PRIVATE).edit()
            .putString("model_signature", "${model.length()}:${model.lastModified()}")
            .putString("runtime_state", state.name)
            .putString("runtime_message", "test state ${state.name}")
            .remove("recovery_incident")
            .remove("recovery_attempt")
            .commit()
    }

    private companion object {
        const val HEALTH_PREFERENCES = "gemma_vision_runtime_health"
    }

    @Test fun returningFieldsSharePreparationAndOnlyTheRealCropVerifiesThisProcess() = runBlocking {
        val gateway = readyGateway()
        var ready = false
        every { gateway.isReady } answers { ready }
        coEvery { gateway.prepare(any(), any(), any(), any()) } answers { ready = true }
        markReady()
        val runtime = GemmaVisionRuntime(context, gateway)
        List(12) { async { runtime.prepareOwnedField() } }.forEach { it.await() }
        coVerify(exactly = 1) { gateway.prepare("field_labels_prepare", any(), any(), false) }
        coVerify(exactly = 0) { gateway.infer(any(), any(), any(), any(), any(), any()) }
        val bitmap = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888)
        try {
            runtime.runVisionInferenceOrThrow(bitmap, "real request")
            runtime.ensureCurrentProcessReady()
            coVerify(exactly = 1) { gateway.infer(any(), any(), any(), any(), any(), any()) }
            coVerify { gateway.infer(bitmap, "real request", any(), any(), any(), any()) }
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun preparingAloneNeverSatisfiesTheOrdinaryProcessProbeEvenAfterAnEndpointChange() = runBlocking {
        markReady()
        var ready = true
        val gateway = readyGateway()
        every { gateway.isReady } answers { ready }
        coEvery { gateway.prepare(any(), any(), any(), any()) } answers { ready = true }
        val runtime = GemmaVisionRuntime(context, gateway)
        runtime.ensureCurrentProcessReady()
        ready = false
        runtime.prepareOwnedField()
        coVerify(exactly = 1) { gateway.infer(any(), any(), any(), any(), any(), any()) }
        runtime.ensureCurrentProcessReady()
        coVerify(exactly = 2) { gateway.infer(any(), "Reply with exactly READY.", any(), any(), any(), any()) }
    }

    @Test fun leasedPreparationRequiresAnUnchangedVerifiedFileAndDoesNotRetryDeath() = runBlocking {
        val gateway = readyGateway(isReady = false)
        val runtime = GemmaVisionRuntime(context, gateway)
        markReady()
        model.appendText("replacement")
        runtime.prepareOwnedField()
        assertEquals(GemmaVisionRuntimeState.NOT_TESTED, runtime.currentHealth().state)
        coVerify(exactly = 0) { gateway.prepare(any(), any(), any(), any()) }
        markReady()
        coEvery { gateway.prepare(any(), any(), any(), any()) } throws GemmaVisionServiceDiedException()
        assertTrue(runCatching { runtime.prepareOwnedField() }.exceptionOrNull() is GemmaVisionServiceDiedException)
        assertEquals(GemmaVisionRuntimeState.RECOVERY_REQUIRED, runtime.currentHealth().state)
        coVerify(exactly = 1) { gateway.prepare(any(), any(), any(), any()) }
        coVerify(exactly = 0) { gateway.infer(any(), any(), any(), any(), any(), any()) }
    }

    @Test fun cancelledPreparePropagatesWithoutDispatchOrRetry() = runBlocking {
        markReady()
        val gateway = readyGateway(isReady = false)
        coEvery { gateway.prepare(any(), any(), any(), any()) } throws kotlinx.coroutines.CancellationException()
        val runtime = GemmaVisionRuntime(context, gateway)
        assertTrue(runCatching { runtime.prepareOwnedField() }.exceptionOrNull() is kotlinx.coroutines.CancellationException)
        coVerify(exactly = 1) { gateway.prepare(any(), any(), any(), any()) }
        coVerify(exactly = 0) { gateway.infer(any(), any(), any(), any(), any(), any()) }
    }
}
