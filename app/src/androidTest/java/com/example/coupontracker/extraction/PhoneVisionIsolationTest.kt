package com.example.coupontracker.extraction

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.example.coupontracker.worker.CandidateCropExtractionService
import com.example.coupontracker.worker.CandidateCropReadyAnalysis
import com.example.coupontracker.worker.CandidateCropReviewAnalysis
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.domain.usecase.CandidateFieldReviewPolicy
import java.io.ByteArrayOutputStream
import io.mockk.coEvery
import io.mockk.mockk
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

    @Test fun grid() = runProbe(single = true, grid = true)

    @Test fun review() = runProbe(single = false, review = true)

    private fun runProbe(single: Boolean, grid: Boolean = false, review: Boolean = false) = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val optIn = when {
            review -> "reviewVisionIsolation"
            grid -> "gridVisionIsolation"
            single -> "singleVisionIsolation"
            else -> "phoneVisionIsolation"
        }
        assumeTrue(args.getString(optIn) == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        if (review) check(context.packageName == "com.example.coupontracker.ctauto189")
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
        if (review) check(manifest.canonicalFile == File(dir.canonicalFile, "manifest.json"))
        check(manifest.digest() == args.getString("manifestSha256"))
        val expected = JSONArray(manifest.readText())
        check(expected.length() == if (single) 1 else 5)
        val files = List(expected.length()) { index ->
            File(dir, "${index + 1}.png").also {
                check(it.canonicalFile == File(dir.canonicalFile, it.name) && it.digest() == expected.getString(index))
            }
        }
        check(files.indices.map(expected::getString).distinct().size == files.size)
        if (review) {
            check(args.getString("manifestSha256") == "f843d8dd3224f2305a65d9167a1e6149150acb3c7cd25a9dbeaa8d6ce4f695d9")
            check(dir.listFiles()?.toSet() == files.toSet() + manifest + output)
        }
        if (grid) {
            check(expected.getString(0) == "6c567680b29fc7d2530c6dc63c5103a9745339ef96a7cdd7efe83d29e96f9353")
            hilt.inject()
            val row = JSONObject().put("sha256", expected.getString(0))
            cases.put(row)
            measureGrid(context, files.single(), row, ::checkpoint)
            checkpoint("COMPLETE")
            return@runBlocking
        }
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
            val healthStart = SystemClock.elapsedRealtime()
            val health = runtime.runHealthCheck()
            if (review) report.put("healthMs", SystemClock.elapsedRealtime() - healthStart)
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
                val layoutStart = SystemClock.elapsedRealtime()
                val layout = engine.resolve(
                    session, Uri.fromFile(image).toString(), hybridReview = true, allowUnownedRecovery = true,
                    allowReviewGrid = review, gemmaOneShot = reservation, onGemmaInferenceAdmitted = { admit() }
                )
                try {
                    val decisions = CandidateSelectionPolicy.decide(layout.regions)
                    val selected = decisions.filter { it.selected }
                    val bitmap = layout.bitmap
                    val pixels = if (single) IntArray(bitmap.width * bitmap.height).also {
                        bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                    } else null
                    val viewport = if (single) PixelContentViewportPolicy.derive(bitmap) else null
                    if (single || review) {
                        val submitted = layout.diagnostics.singleOrNull { it.startsWith("vlm_crop_verification_inputs=") }
                            ?.substringAfter('=')?.toInt() ?: 0
                        row.put("submitted", submitted)
                    }
                    if (review) {
                        row.put("layoutMs", SystemClock.elapsedRealtime() - layoutStart)
                            .put("reviewGrid", layout.corroboratedReviewGrid)
                            .put("measurements", JSONArray(layout.diagnostics.filter { REVIEW_DIAGNOSTIC.matches(it) }))
                    }
                    row.put("outcome", layout.gemmaDiagnostic.outcome.name)
                        .put("latencyMs", layout.gemmaDiagnostic.latencyMs)
                        .put("block", layout.gemmaDiagnostic.blockReason?.name)
                        .put("requested", layout.gemmaRequested)
                        .put("attempted", layout.gemmaAttempted)
                        .put("inferenceStarted", layout.gemmaInferenceStarted)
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
                                    if (review) {
                                        val reason = region.ownershipRejectionReason ?:
                                            decisions.single { it.candidateId == region.candidateId }.reason
                                        if (reason != null) put("reason", reason.takeIf { SAFE_REASON.matches(it) } ?: "OTHER")
                                    }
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
                    if (review) {
                        checkpoint("FIELDS")
                        val fieldStart = SystemClock.elapsedRealtime()
                        reviewCrops(context, session, layout, row)
                        row.put("fieldsMs", SystemClock.elapsedRealtime() - fieldStart)
                    }
                    // Separate diagnostics only for inputs that needed no recovery. Never feed
                    // this second opinion to the resolver or retry an attempted request.
                    if (!review && !single && !layout.gemmaRequested && !row.has("route") && selected.isNotEmpty()) {
                        check(control.gate().allowed)
                        row.put("route", "DIAGNOSTIC_ONLY")
                        checkpoint("DIAGNOSTIC")
                        try {
                            vision.createLayoutInferenceArtifact(layout.bitmap).use { artifact ->
                                val attemptStart = SystemClock.elapsedRealtime()
                                val generation = try {
                                    vision.generateRoughSeedsAfterGate(
                                        RoughLayoutSeedRequest(session, artifact)
                                    ) { admit() }.generation
                                } finally {
                                    row.put("diagnosticAttemptMs", SystemClock.elapsedRealtime() - attemptStart)
                                }
                                val refinementStart = SystemClock.elapsedRealtime()
                                val refined = RoughSeedSurfaceRefiner.refine(
                                    layout.bitmap, artifact.transform, generation.seeds, layout.globalOcrSpans
                                ) { OcrEvidenceId.global(session, 0, it) }
                                row.put("refinementMs", SystemClock.elapsedRealtime() - refinementStart)
                                    .put("seedCount", generation.seeds.size)
                                    .put("inputWidth", artifact.bitmap.width)
                                    .put("inputHeight", artifact.bitmap.height)
                                    .put("traces", traceSeeds(layout.bitmap, artifact.transform, generation.seeds))
                                    .put("diagnosticMs", generation.latencyMs)
                                    .put("refined", JSONArray(refined.proposals.map { it.bounds.box() }))
                                    .put("rejections", JSONArray(refined.rejections.map { it.reason.name }))
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            row.put("diagnosticError", failure.javaClass.simpleName)
                            if (failure is GemmaVisionGenerationException) row.put("generationCode", failure.code.name)
                            if (failure is RoughLayoutSeedParseException) {
                                val reason = when (failure.reason) {
                                    "ROOT_KEYS", "VERSION", "SEED_LIST_TYPE", "SEED_LIMIT", "SEED_ROW_TYPE",
                                    "COORDINATE_COUNT", "COORDINATE_TYPE", "COORDINATE_RANGE_OR_ORDER",
                                    "TOO_SMALL", "NEAR_FULL_IMAGE", "ASPECT", "DUPLICATE" -> failure.reason
                                    else -> "OTHER"
                                }
                                row.put("parseCode", failure.code.name)
                                    .put("parseStage", failure.stage.name)
                                    .put("parseEnvelope", failure.envelope.name)
                                    .put("parseReason", reason)
                            }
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

    // Natural layout routing only. Project review in memory without a second model call or a write.
    private suspend fun reviewCrops(
        context: Context, session: String, layout: CandidateLayoutResolution, row: JSONObject
    ) {
        val verifier = mockk<CandidateCropVisualStateVerifier>()
        coEvery { verifier.verify(any(), any(), any()) } returns
            CandidateVisualVerification.ReviewRequired("FIELD_MODEL_UNAVAILABLE")
        val service = CandidateCropExtractionService(ocr, verifier)
        row.put("fieldModel", "UNAVAILABLE")
        val regions = row.getJSONArray("regions")
        for ((index, region) in layout.regions.withIndex()) {
            val report = regions.getJSONObject(index)
            if (!report.getBoolean("selected")) continue
            val box = report.optJSONArray("crop")
            if (box == null || region.measuredClosure != null) {
                report.put("disposition", if (box == null) "NO_SAFE_CROP" else "HYBRID_OWNED")
                continue
            }
            val b = PixelBounds(box.getInt(0), box.getInt(1), box.getInt(2), box.getInt(3))
            val caption = layout.gridMerchantCaptions[region.bounds]?.takeIf { b.contains(it) }?.let {
                PixelBounds(it.left - b.left, it.top - b.top, it.right - b.left, it.bottom - b.top)
            }
            val crop = Bitmap.createBitmap(layout.bitmap, b.left, b.top, b.width, b.height)
            val bytes = ByteArrayOutputStream()
            try {
                check(crop.compress(Bitmap.CompressFormat.JPEG, 96, bytes))
            } finally {
                if (crop !== layout.bitmap) crop.recycle()
            }
            val jpeg = requireNotNull(BitmapFactory.decodeByteArray(bytes.toByteArray(), 0, bytes.size()))
            val analysis = try {
                service.analyze(jpeg, java.util.Date(), region.boundaryValidated, region.ownershipAmbiguous,
                    "MEDIASTORE_MEDIUM", 0.8, spanIdPrefix = region.candidateId, merchantCaptionBounds = caption,
                    reviewContext = context, reviewGrid = layout.corroboratedReviewGrid) { error("FIELD_INFERENCE") }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                report.put("disposition", "ANALYSIS_FAILURE").put("error", failure.javaClass.simpleName)
                continue
            } finally {
                jpeg.recycle()
            }
            report.put("spanCount", analysis.spans.size)
            if (analysis is CandidateCropReviewAnalysis) {
                report.put("disposition", "REVIEW_REQUIRED")
                    .put("boundary", analysis.boundaryDecision.reason.takeIf { SAFE_REASON.matches(it) } ?: "OTHER")
                continue
            }
            check(analysis is CandidateCropReadyAnalysis)
            val evidence = with(analysis) {
                val ownership = CandidateFieldOwnershipPolicy.evaluate(
                    spans, listOf(info.storeName, offerText).filter(String::isNotBlank),
                    code.takeIf { codeSupported }, expirySupported
                )
                val ownedCode = codeSupported && ownership.codeOwned
                service.buildEvidence(
                    session, region.candidateId, cropOcr, info.storeName.takeIf { storeSupported },
                    offerText.takeIf { offerSupported }, code.takeIf { ownedCode },
                    when {
                        ownedCode -> Coupon.CodeState.PRESENT
                        noCodeGrounded -> Coupon.CodeState.NO_CODE_NEEDED
                        else -> Coupon.CodeState.UNKNOWN
                    },
                    info.expiryDate?.time?.toString().takeIf { expirySupported && ownership.expiryOwned },
                    "MEDIASTORE_MEDIUM", 0.8,
                    spans, b.width, b.height, System.currentTimeMillis(), fieldProposals, ocrSpanIdPrefix,
                    acceptedSpanIdsByField, ocrSpanIds, expiryReviewReason, reviewReadings
                )
            }
            val fields = CandidateFieldReviewPolicy.derive(evidence)
            report.put("disposition", "CLEAN_CROP").put("fieldReview", JSONArray(
                listOf(fields.store, fields.offer, fields.code, fields.expiry).map {
                    JSONObject().put("field", it.field.name).put("label", it.label.name)
                        .put("prefilled", !it.prefill.isNullOrBlank())
                }
            ))
        }
    }

    private suspend fun measureGrid(context: Context, file: File, row: JSONObject, checkpoint: (String) -> Unit) {
        val vision = mockk<GemmaLayoutAdjudicator>()
        val verifier = mockk<CandidateCropVisualStateVerifier>()
        row.put("layoutEntries", 0).put("fieldEntries", 0).put("admissions", 0)
        fun unexpected(key: String): Nothing {
            row.put(key, row.getInt(key) + 1)
            checkpoint("UNEXPECTED_INFERENCE")
            error(key)
        }
        coEvery { vision.prepareLayoutSessionInference() } coAnswers { unexpected("layoutEntries") }
        coEvery { verifier.verify(any(), any(), any()) } coAnswers { unexpected("fieldEntries") }
        val engine = CandidateLayoutProposalEngine(context, ocr, vision, MeasuredCropVerificationRenderer())
        val service = CandidateCropExtractionService(ocr, verifier)
        val session = UUID.randomUUID().toString()
        checkpoint("GRID")
        val start = SystemClock.elapsedRealtime()
        val layout = engine.resolve(session, Uri.fromFile(file).toString(), hybridReview = true,
            allowUnownedRecovery = true, allowReviewGrid = true) { unexpected("admissions") }
        val fieldsStart = SystemClock.elapsedRealtime()
        row.put("layoutMs", fieldsStart - start).put("requested", layout.gemmaRequested)
        val bitmap = layout.bitmap
        try {
            check(layout.corroboratedReviewGrid && !layout.gemmaRequested && !layout.gemmaInferenceStarted)
            check(layout.regions.size == 4 && CandidateSelectionPolicy.decide(layout.regions).all { it.selected })
            val regions = JSONArray()
            row.put("regions", regions)
            checkpoint("FIELDS")
            for (region in layout.regions) {
                check(region.boundaryValidated && !region.ownershipAmbiguous && region.measuredClosure == null)
                val exclusion = region.cropExclusionBounds(layout.regions)
                val caption = layout.gridMerchantCaptions[region.bounds]?.takeIf { area ->
                    exclusion.none { it.intersection(region.bounds.copy(bottom = area.bottom)) != null }
                }
                val expanded = caption?.let { region.bounds.copy(bottom = it.bottom) } ?: region.bounds
                val crop = requireNotNull(CropPaddingPolicy.paddedOrNull(expanded, bitmap.width, bitmap.height, exclusion, 8))
                val source = Bitmap.createBitmap(bitmap, crop.left, crop.top, crop.width, crop.height)
                val bytes = ByteArrayOutputStream()
                try {
                    check(source.compress(Bitmap.CompressFormat.JPEG, 96, bytes))
                } finally {
                    source.recycle()
                }
                val jpeg = requireNotNull(BitmapFactory.decodeByteArray(bytes.toByteArray(), 0, bytes.size()))
                val fields = try {
                    service.analyze(jpeg, java.util.Date(), true, false, "MEDIASTORE_MEDIUM", 0.8,
                        spanIdPrefix = region.candidateId, merchantCaptionBounds = caption?.let {
                            PixelBounds(it.left - crop.left, it.top - crop.top, it.right - crop.left, it.bottom - crop.top)
                        }, reviewContext = context, reviewGrid = true) { unexpected("admissions") } as CandidateCropReadyAnalysis
                } finally {
                    jpeg.recycle()
                }
                val code = requireNotNull(fields.code)
                check(fields.storeSupported && fields.offerSupported && fields.codeSupported)
                check(!fields.visualStateRequired && fields.visualVerification == null)
                regions.put(JSONObject().put("box", region.bounds.box()).put("crop", crop.box())
                    .put("expirySupported", fields.expirySupported)
                    .put("codeReview", CandidateFieldReviewPolicy.hasLookalikes(code))
                    .put("amountReview", fields.reviewReadings.any { it.visualAmount }))
            }
            val end = SystemClock.elapsedRealtime()
            row.put("fieldsMs", end - fieldsStart).put("totalMs", end - start)
            checkpoint("MEASURED")
            val results = List(regions.length()) { regions.getJSONObject(it) }
            check(results.count { it.getBoolean("expirySupported") } == 2)
            check(results.count { it.getBoolean("amountReview") } == 2)
            check(results.any { it.getBoolean("codeReview") })
        } finally {
            bitmap.recycle()
        }
    }

    /** Replay the same generated hints through both scans without another model call. */
    private fun traceSeeds(
        bitmap: Bitmap,
        transform: LayoutInferenceTransform,
        seeds: List<RoughLayoutSeed>
    ): JSONArray {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        fun scan(seed: PixelBounds, outerHint: Boolean): JSONObject {
            val result = VisualSurfaceBoundaryDetector.detectWithDiagnostics(
                pixels, width, height, seed, approximateOuterBounds = outerHint
            )
            return JSONObject().apply {
                put("sides", JSONObject(result.sidePositions.mapKeys { it.key.name }))
                put("closure", result.closure.name)
                put("rejected", result.rejectionReason?.name)
                result.measurement?.bounds?.let { bounds ->
                    put("measured", bounds.box())
                    val peers = RepeatedPeerSurfaceDetector.detect(pixels, width, height, bounds)
                    put("composite", peers.compositeEvidence)
                    put("children", JSONArray(peers.children.map { it.bounds.box() }))
                }
            }
        }
        return JSONArray(seeds.map { seed ->
            val n = seed.normalizedBounds
            val source = transform.normalizedInferenceToSource(n)
            JSONObject().put("normalized", JSONArray(listOf(n.left, n.top, n.right, n.bottom)))
                .put("source", source.box())
                .put("outwardFirst", scan(source, false))
                .put("joint", scan(source, true))
        })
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
        private val SAFE_REASON = Regex("[A-Z_]+")
        private val REVIEW_DIAGNOSTIC = Regex(
            "review_role=[A-Z_]+:[A-Z_]+|review_measured=[0-9,]+|review_ticket=[A-Z_]+|" +
                "(?:review_anchors=|review_prior=(?:PRIMARY|FUSED),[A-Z_]+,(?:[0-9]+,){4}ambiguous=(?:true|false)," +
                "validated=(?:true|false),rejected=(?:true|false),eligible=(?:true|false),)" +
                "offer=(?:true|false),label=(?:true|false)"
        )

        val COUNT = Regex(
            "(?:vlm_crop_verification_inputs|vlm_adjudicated|vlm_rough_seeds|" +
                "vlm_measured|vlm_corroborated|recovery_[a-z_]+)=[0-9]+"
        )
    }
}
