package com.example.coupontracker.extraction

import android.content.pm.ApplicationInfo
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.coupontracker.extraction.candidate.GemmaLayoutAdjudicator
import com.example.coupontracker.extraction.candidate.HybridCandidateAdapter
import com.example.coupontracker.extraction.candidate.OcrEvidenceId
import com.example.coupontracker.extraction.candidate.PixelBounds
import com.example.coupontracker.extraction.candidate.RoughLayoutSeedParseException
import com.example.coupontracker.extraction.candidate.RoughLayoutSeedRequest
import com.example.coupontracker.extraction.candidate.RoughSeedSurfaceRefiner
import com.example.coupontracker.data.preferences.SecurePreferencesManager
import com.example.coupontracker.llm.gemma.GemmaVisionControl
import com.example.coupontracker.llm.gemma.GemmaVisionControlReason
import com.example.coupontracker.llm.gemma.GemmaVisionControlState
import com.example.coupontracker.llm.gemma.GemmaVisionRuntime
import com.example.coupontracker.llm.gemma.GemmaVisionRuntimeState
import com.example.coupontracker.model.ImportResult
import com.example.coupontracker.model.ModelImportManager
import com.example.coupontracker.model.ModelPaths
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Disposable emulator only. Rough boxes are search hints, never authority to save. */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class RoughCouponIsolationTest {
    @get:Rule val hilt = HiltAndroidRule(this)
    @Inject lateinit var models: ModelImportManager
    @Inject lateinit var layout: GemmaLayoutAdjudicator
    @Inject lateinit var runtime: GemmaVisionRuntime
    @Inject lateinit var control: GemmaVisionControl
    @Inject lateinit var settings: SecurePreferencesManager

    @Test fun probe() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("roughIsolation") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        check(context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
        check(Build.HARDWARE == "ranchu")
        val avd = ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand("getprop ro.boot.qemu.avd_name")
        ).bufferedReader().use { it.readText().trim() }
        check(avd == "CT_Flow_Harness_1214" && avd == args.getString("avdName"))

        val root = File(context.filesDir, "harness-test")
        val activate = args.getString("enableVisionForProbe") == "true"
        val baseline = File(root, "rough-isolation.json")
        val output = if (activate) File(root, "rough-isolation-enabled.json") else baseline
        check(output.createNewFile()) // A prior admission or interrupted attempt must never be retried.
        val start = SystemClock.elapsedRealtime()
        val report = JSONObject().put("admissions", 0)
        fun checkpoint(stage: String) {
            report.put("stage", stage).put("elapsedMs", SystemClock.elapsedRealtime() - start)
            output.writeText(report.toString())
        }
        fun fixture(dir: File, key: String, sha: String): File {
            val file = File(dir, requireNotNull(args.getString(key))).canonicalFile
            check(file.parentFile == dir.canonicalFile && file.isFile && file.digest() == sha)
            return file
        }
        try {
            checkpoint("VERIFY_INPUTS")
            val imageSha = requireNotNull(args.getString("imageSha256"))
            val modelSha = requireNotNull(args.getString("couponModelSha256"))
            val image = fixture(root, "image", imageSha)
            val selected = fixture(File(context.filesDir, "model-test"), "couponModelFile", modelSha)
            report.put("imageSha256", imageSha).put("modelSha256", modelSha)
            hilt.inject()
            if (activate) {
                checkpoint("VERIFY_DISABLED_BASELINE")
                val prior = JSONObject(baseline.readText())
                check(prior.getString("stage") == "FAILED" && prior.getString("failureAt") == "HEALTH")
                check(!prior.getBoolean("allowed") && prior.getString("blockReason") == "USER_DISABLED")
                check(prior.getInt("admissions") == 0 && prior.getString("imageSha256") == imageSha &&
                    prior.getString("modelSha256") == modelSha)
                check(!settings.isGemmaVisionVerifierEnabled())
            }
            val bitmap = requireNotNull(BitmapFactory.decodeFile(image.path))
            var enabledHere = false
            try {
                val sid = UUID.randomUUID().toString()
                checkpoint("MEASURE")
                val measured = HybridCandidateAdapter.measure(context, bitmap, sid, 0)
                report.put("measured", JSONArray(measured?.regions.orEmpty().map {
                    JSONObject().put("box", it.bounds.box()).put("owned", it.boundaryValidated)
                }))
                if (!activate && !ModelPaths.isGemmaVisionInstalled(context)) {
                    checkpoint("CHECK_EMPTY_SLOT")
                    val slot = ModelPaths.gemmaDir(context)
                    check(!slot.exists() || slot.list()?.isEmpty() == true)
                    check(context.filesDir.usableSpace > selected.length() + 512L * 1024 * 1024)
                    checkpoint("IMPORT")
                    val result = models.importGemmaVisionModel(Uri.fromFile(selected)) {}
                    if (result is ImportResult.Failed) report.put("importError", result.error?.javaClass?.simpleName)
                    check(result is ImportResult.Success)
                }
                checkpoint("VERIFY_VISION")
                check(ModelPaths.isGemmaVisionInstalled(context))
                check(ModelPaths.getGemmaVisionModelFile(context).digest() == modelSha)
                checkpoint("HEALTH")
                val gate = if (activate) {
                    val health = runtime.runHealthCheck()
                    report.put("health", health.state.name)
                    check(health.state == GemmaVisionRuntimeState.READY)
                    checkpoint("ENABLE")
                    check(!settings.isGemmaVisionVerifierEnabled())
                    val activation = try {
                        control.setEnabled(true)
                    } finally {
                        enabledHere = settings.isGemmaVisionVerifierEnabled()
                    }
                    report.put("activation", activation.state.name).put("activationReason", activation.reason.name)
                    check(enabledHere && activation.state == GemmaVisionControlState.ENABLED)
                    control.gate()
                } else layout.prepareLayoutSessionInference()
                report.put("allowed", gate.allowed).put("blockReason", gate.blockReason?.name)
                check(gate.allowed)
                checkpoint("GENERATE")
                layout.createLayoutInferenceArtifact(bitmap).use { artifact ->
                    val generation = layout.generateRoughSeedsAfterGate(
                        RoughLayoutSeedRequest(sid, artifact)
                    ) {
                        check(report.getInt("admissions") == 0)
                        report.put("admissions", 1)
                        checkpoint("ADMITTED")
                    }.generation
                    report.put("latencyMs", generation.latencyMs).put("seedCount", generation.seeds.size)
                    report.put("seeds", JSONArray(generation.seeds.map { seed ->
                        val b = seed.normalizedBounds
                        JSONArray(listOf(b.left, b.top, b.right, b.bottom))
                    }))
                    check(report.getInt("admissions") == 1)
                    checkpoint("REFINE")
                    val refined = RoughSeedSurfaceRefiner.refine(
                        bitmap, artifact.transform, generation.seeds, measured?.globalOcrSpans.orEmpty()
                    ) { OcrEvidenceId.global(sid, 0, it) }
                    report.put("proposalCount", refined.proposals.size)
                        .put("boxes", JSONArray(refined.proposals.map { it.bounds.box() }))
                        .put("rejections", JSONArray(refined.rejections.map { it.reason.name }))
                        .put("ocrSpanCount", measured?.globalOcrSpans?.size ?: 0)
                }
            } finally {
                bitmap.recycle()
                if (enabledHere) {
                    val result = control.setEnabled(false)
                    val restored = result.reason != GemmaVisionControlReason.SECURE_SETTING_WRITE_FAILED &&
                        !settings.isGemmaVisionVerifierEnabled()
                    report.put("restored", restored).put("restoreReason", result.reason.name)
                    checkpoint(if (restored) report.getString("stage") else "RESTORE")
                    check(restored)
                }
            }
            checkpoint("COMPLETE")
        } catch (failure: Throwable) {
            val stage = report.optString("stage")
            report.put("failureAt", stage).put("error", failure.javaClass.simpleName)
            if (failure is RoughLayoutSeedParseException) report.put("parseCode", failure.code.name)
            checkpoint("FAILED")
            throw AssertionError("Rough isolation failed at $stage (${failure.javaClass.simpleName})")
        }
    }

    private fun PixelBounds.box() = JSONArray(listOf(left, top, right, bottom))

    private fun File.digest(): String {
        val hash = MessageDigest.getInstance("SHA-256")
        inputStream().use { stream ->
            val buffer = ByteArray(1024 * 1024)
            while (true) hash.update(buffer, 0, stream.read(buffer).takeIf { it > 0 } ?: break)
        }
        return hash.digest().joinToString("") { "%02x".format(it) }
    }
}
