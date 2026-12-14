package com.example.coupontracker.extraction

import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Process
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.coupontracker.data.preferences.SecurePreferencesManager
import com.example.coupontracker.data.preferences.SecureStoreRecoveryOperations
import com.example.coupontracker.extraction.candidate.*
import com.example.coupontracker.extraction.model.GemmaVisionCouponModel
import com.example.coupontracker.extraction.model.ModelSelector
import com.example.coupontracker.extraction.model.ModelStrategyConfig
import com.example.coupontracker.llm.gemma.GemmaVisionGenerationException
import com.example.coupontracker.llm.gemma.GemmaVisionControl
import com.example.coupontracker.llm.gemma.GemmaVisionControlState
import com.example.coupontracker.llm.gemma.GemmaVisionRuntime
import com.example.coupontracker.llm.gemma.GemmaVisionRuntimeState
import com.example.coupontracker.model.ModelPaths
import com.example.coupontracker.ocr.OcrEngine
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Opt-in layout only. No intake session, database, model installation or persistent selection. */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class PhoneVisionIsolationTest {
    @get:Rule val hilt = HiltAndroidRule(this)
    @Inject lateinit var ocr: OcrEngine

    @Test fun five() = runProbe(single = false)

    @Test fun single() = runProbe(single = true)

    private fun runProbe(single: Boolean) = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString(if (single) "singleVisionIsolation" else "phoneVisionIsolation") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
        check(Process.myUserHandle() == android.os.UserHandle.getUserHandleForUid(0))
        val name = requireNotNull(args.getString("runDir"))
        check(name == "vision-probe-" + UUID.fromString(name.removePrefix("vision-probe-")))
        val dir = File(context.filesDir, name)
        check(dir.canonicalFile == File(context.filesDir.canonicalFile, name) && dir.isDirectory)
        val output = File(dir, "report.json")
        check(output.createNewFile())
        val cases = JSONArray()
        val report = JSONObject().put("cases", cases)
        val start = SystemClock.elapsedRealtime()
        fun checkpoint(stage: String) {
            report.put("stage", stage).put("elapsedMs", SystemClock.elapsedRealtime() - start)
            output.writeText(report.toString())
        }
        checkpoint("VERIFY")
        val manifest = File(dir, "manifest.json")
        check(manifest.digest() == args.getString("manifestSha256"))
        val expected = JSONArray(manifest.readText())
        check(expected.length() == if (single) 1 else 5)
        val files = List(expected.length()) { index ->
            File(dir, "${index + 1}.png").also {
                check(it.canonicalFile == File(dir.canonicalFile, it.name) && it.digest() == expected.getString(index))
            }
        }
        check(files.indices.map(expected::getString).distinct().size == files.size)
        check(ModelPaths.isGemmaVisionInstalled(context))
        val model = ModelPaths.getGemmaVisionModelFile(context)
        check(model.canonicalFile == File(File(context.filesDir.canonicalFile, "gemma"), model.name) && model.digest() == args.getString("couponModelSha256"))
        report.put("modelSha256", args.getString("couponModelSha256"))
        hilt.inject()
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        check(prefs.all.isEmpty())
        val isolated = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String?, mode: Int) = prefs
        }
        val settings = SecurePreferencesManager(isolated, { prefs }, NoRecovery)
        val runtime = GemmaVisionRuntime(isolated)
        val control = GemmaVisionControl(runtime, settings)
        val selector = ModelSelector(setOf(GemmaVisionCouponModel(runtime)), ModelStrategyConfig(prefs))
        val vision = GemmaLayoutAdjudicator(selector, control)
        val engine = CandidateLayoutProposalEngine(isolated, ocr, vision, MeasuredCropVerificationRenderer())
        try {
            checkpoint("HEALTH")
            val health = runtime.runHealthCheck()
            report.put("health", health.state.name)
            check(health.state == GemmaVisionRuntimeState.READY)
            check(control.setEnabled(true).state == GemmaVisionControlState.ENABLED)
            files.forEachIndexed { index, image ->
                val row = JSONObject().put("sha256", expected.getString(index)).put("admissions", 0)
                cases.put(row)
                val session = UUID.randomUUID().toString()
                val reservation = object : LayoutGemmaOneShot {
                    override suspend fun reserve(kind: LayoutGemmaRequestKind): Boolean {
                        check(!row.has("route"))
                        row.put("route", kind.name)
                        checkpoint("RESERVED")
                        return true
                    }

                    override suspend fun settle(
                        kind: LayoutGemmaRequestKind, outcome: LayoutGemmaRequestOutcome, failureCode: String?
                    ) {
                        check(row.getString("route") == kind.name && !row.has("settled"))
                        row.put("settled", outcome.name)
                        checkpoint("SETTLED")
                    }
                }
                fun admit() {
                    check(row.getInt("admissions") == 0)
                    row.put("admissions", 1)
                    checkpoint("ADMITTED")
                }
                checkpoint("RESOLVE")
                val layout = engine.resolve(
                    session, Uri.fromFile(image).toString(), hybridReview = true, allowUnownedRecovery = true,
                    gemmaOneShot = reservation, onGemmaInferenceAdmitted = { admit() }
                )
                try {
                    val decisions = CandidateSelectionPolicy.decide(layout.regions)
                    val selected = decisions.filter { it.selected }
                    val bitmap = layout.bitmap
                    val pixels = if (single) IntArray(bitmap.width * bitmap.height).also {
                        bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                    } else null
                    val viewport = if (single) PixelContentViewportPolicy.derive(bitmap) else null
                    if (single) {
                        val submitted = layout.diagnostics.singleOrNull { it.startsWith("vlm_crop_verification_inputs=") }
                            ?.substringAfter('=')?.toInt() ?: 0
                        row.put("submitted", submitted)
                    }
                    row.put("outcome", layout.gemmaDiagnostic.outcome.name)
                        .put("latencyMs", layout.gemmaDiagnostic.latencyMs)
                        .put("block", layout.gemmaDiagnostic.blockReason?.name)
                        .put("requested", layout.gemmaRequested)
                        .put("selected", selected.size)
                        .put("counts", JSONArray(layout.diagnostics.filter { COUNT.matches(it) }))
                        .put("regions", JSONArray(layout.regions.map { region ->
                            val chosen = selected.any { it.candidateId == region.candidateId }
                            val exclusion = region.cropExclusionBounds(layout.regions)
                            val expanded = layout.gridMerchantCaptions[region.bounds]
                                ?.let { region.bounds.copy(bottom = it.bottom) }
                                ?.takeIf { b -> exclusion.none { it.intersection(b) != null } }
                            val padded = if (chosen) CropPaddingPolicy.paddedOrNull(
                                expanded ?: region.bounds, layout.bitmap.width, layout.bitmap.height,
                                exclusion, if (region.measuredClosure != null) 0 else 8
                            ) else null
                            JSONObject().put("box", region.bounds.box()).put("selected", chosen)
                                .put("crop", padded?.box()).put("complete", region.completeness.name)
                                .put("owned", region.boundaryValidated && !region.ownershipAmbiguous)
                                .apply {
                                    if (pixels != null) {
                                        put("closure", FullSurfaceClosurePolicy.classify(
                                            pixels, bitmap.width, bitmap.height, region.bounds, requireNotNull(viewport)
                                        ).name)
                                        put("viable", padded != null)
                                        put("reason", region.ownershipRejectionReason ?:
                                            decisions.single { it.candidateId == region.candidateId }.reason ?:
                                            if (padded == null) "NO_SAFE_CROP" else JSONObject.NULL)
                                    }
                                }
                        }))
                    layout.gemmaDiagnostic.failureCode?.takeIf { it.matches(Regex("[A-Z_:a-z0-9]+")) }
                        ?.let { row.put("failureCode", it) }
                    checkpoint("RESOLVED")
                    // Separate diagnostics only for inputs that needed no recovery. Never feed
                    // this second opinion to the resolver or retry an attempted request.
                    if (!single && !layout.gemmaRequested && !row.has("route") && selected.isNotEmpty()) {
                        check(control.gate().allowed)
                        row.put("route", "DIAGNOSTIC_ONLY")
                        checkpoint("DIAGNOSTIC")
                        try {
                            vision.createLayoutInferenceArtifact(layout.bitmap).use { artifact ->
                                val generation = vision.generateRoughSeedsAfterGate(
                                    RoughLayoutSeedRequest(session, artifact)
                                ) { admit() }.generation
                                val refined = RoughSeedSurfaceRefiner.refine(
                                    layout.bitmap, artifact.transform, generation.seeds, layout.globalOcrSpans
                                ) { OcrEvidenceId.global(session, 0, it) }
                                row.put("seedCount", generation.seeds.size)
                                    .put("diagnosticMs", generation.latencyMs)
                                    .put("refined", JSONArray(refined.proposals.map { it.bounds.box() }))
                                    .put("rejections", JSONArray(refined.rejections.map { it.reason.name }))
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            row.put("diagnosticError", failure.javaClass.simpleName)
                            if (failure is GemmaVisionGenerationException) row.put("generationCode", failure.code.name)
                            if (failure is RoughLayoutSeedParseException) row.put("parseCode", failure.code.name)
                        }
                    }
                    checkpoint("CASE_DONE")
                } finally {
                    layout.bitmap.recycle()
                }
            }
            checkpoint("COMPLETE")
        } catch (failure: Throwable) {
            report.put("failureAt", report.getString("stage")).put("error", failure.javaClass.simpleName)
            checkpoint("FAILED")
            throw AssertionError("Phone layout check failed at " + report.getString("failureAt"))
        } finally {
            prefs.edit().clear().commit()
            context.deleteSharedPreferences(name)
        }
    }

    private object NoRecovery : SecureStoreRecoveryOperations {
        override fun quarantine(preferencesFileName: String, timestampMillis: Long) = false
        override fun clearCanonicalPreferences(preferencesFileName: String) = false
        override fun deleteMasterKeyAlias(alias: String) = false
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

    private companion object {
        val COUNT = Regex("(?:vlm_crop_verification_inputs|vlm_adjudicated|vlm_rough_seeds|recovery_[a-z_]+)=[0-9]+")
    }
}
