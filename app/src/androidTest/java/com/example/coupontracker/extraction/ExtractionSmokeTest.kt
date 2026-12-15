package com.example.coupontracker.extraction

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.coupontracker.BuildConfig
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.local.CouponCandidateBoundaryEvidenceDao
import com.example.coupontracker.data.local.CouponCandidateFieldEvidenceDao
import com.example.coupontracker.data.local.CouponDao
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingCandidateDao
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.data.processing.RoomCouponProcessingCoordinator
import com.example.coupontracker.data.processing.WorkManagerCandidateProcessingScheduler
import com.example.coupontracker.domain.processing.CandidatePipelineMode
import com.example.coupontracker.domain.processing.CandidatePipelineModeProvider
import com.example.coupontracker.domain.processing.CouponProcessingRequest
import com.example.coupontracker.domain.processing.SourceType
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class ExtractionSmokeTest {

    @get:Rule
    val hiltRule = HiltAndroidRule(this)

    @Inject
    lateinit var extractionService: MultiCouponExtractionService

    @Inject
    lateinit var modeProvider: CandidatePipelineModeProvider

    @Inject
    lateinit var sessionDao: CouponProcessingSessionDao

    @Inject
    lateinit var candidateDao: CouponProcessingCandidateDao

    @Inject
    lateinit var evidenceDao: CouponCandidateFieldEvidenceDao

    @Inject
    lateinit var boundaryEvidenceDao: CouponCandidateBoundaryEvidenceDao

    @Inject
    lateinit var couponDao: CouponDao

    @Inject
    lateinit var hiltWorkerFactory: HiltWorkerFactory

    @Test
    fun canary_samples_write_extraction_report() = runBlocking {
        hiltRule.inject()

        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val testContext = instrumentation.context
        val targetContext = instrumentation.targetContext
        val expectedJson = testContext.assets.open("canary_expected.json")
            .bufferedReader()
            .use { it.readText() }
        val expected = JSONObject(expectedJson)
        val results = JSONArray()

        appendResults(results, expected.optJSONArray("samples"), "canary")
        appendResults(results, expected.optJSONArray("failures"), "failure")
        appendResults(results, expected.optJSONArray("changed"), "changed")

        val report = JSONObject()
            .put("llmBackend", BuildConfig.LLM_BACKEND)
            .put("buildConfig", JSONObject().put("LLM_BACKEND", BuildConfig.LLM_BACKEND))
            .put("samples", results)
            .put("total", results.length())
        val reportFile = File(targetContext.getExternalFilesDir(null), "extraction_smoke_report.json")
        reportFile.writeText(report.toString(2))
        emitReportToLogcat(report)

        assertTrue("Report was not written", reportFile.exists())
        assertTrue("Expected at least one smoke sample", results.length() > 0)
    }

    @Test
    fun registered_regression_assets_are_present_and_decodable() {
        val testContext = InstrumentationRegistry.getInstrumentation().context
        val manifest = testContext.assets.open("regression_expected.json")
            .bufferedReader()
            .use { JSONObject(it.readText()) }
        val required = manifest.optJSONArray("pending") ?: JSONArray()
        val missing = mutableListOf<String>()
        for (index in 0 until required.length()) {
            val sample = required.getJSONObject(index)
            val imagePath = sample.getString("image")
            val bitmap = runCatching {
                testContext.assets.open(imagePath).use { input -> BitmapFactory.decodeStream(input) }
            }.getOrNull()
            if (bitmap == null) {
                missing += "${sample.getString("id")}:$imagePath"
            } else {
                bitmap.recycle()
            }
        }
        assertTrue(
            "Required external regression assets are missing: ${missing.joinToString()}",
            missing.isEmpty()
        )
    }

    @Test
    fun candidate_first_fixtures_persist_shadow_evidence_without_coupon_writes() {
        runBlocking {
            hiltRule.inject()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val testContext = instrumentation.context
        val targetContext = instrumentation.targetContext
        val manifest = testContext.assets.open("candidate_regression_manifest.json")
            .bufferedReader()
            .use { JSONObject(it.readText()) }
        val allFixtures = manifest.getJSONArray("fixtures")
        val requestedId = InstrumentationRegistry.getArguments().getString("candidateFixtureId")
        val reports = JSONArray()
        val previousMode = modeProvider.current()
        CandidatePipelineInstrumentationSupport.ensureWorkManagerInitialized(
            targetContext,
            hiltWorkerFactory
        )
        val processingCoordinator = RoomCouponProcessingCoordinator(
            sessionDao = sessionDao,
            candidateDao = candidateDao,
            evidenceDao = evidenceDao,
            boundaryEvidenceDao = boundaryEvidenceDao,
            modeProvider = modeProvider,
            sourceArtifactStore = com.example.coupontracker.data.processing.CandidateSourceArtifactStore(
                targetContext
            ),
            scheduler = WorkManagerCandidateProcessingScheduler(
                WorkManager.getInstance(targetContext)
            )
        )
        modeProvider.set(CandidatePipelineMode.SHADOW)
        try {
            for (index in 0 until allFixtures.length()) {
                val fixture = allFixtures.getJSONObject(index)
                if (requestedId != null && fixture.getString("id") != requestedId) continue
                reports.put(runCandidateFixture(fixture, processingCoordinator))
            }
        } finally {
            modeProvider.set(previousMode)
        }
        assertTrue("No candidate fixture matched candidateFixtureId=$requestedId", reports.length() > 0)
        val report = JSONObject().put("fixtures", reports)
        File(targetContext.getExternalFilesDir(null), "candidate_processing_report.json")
            .writeText(report.toString(2))
            Log.i(TAG, "CANDIDATE_PROCESSING_REPORT:${report}")
        }
    }

    @Test
    fun single_detail_kapiva_shadow_constraint_transition() {
        runBlocking {
        hiltRule.inject()
        assertTrue(!BuildConfig.CANDIDATE_SINGLE_AUTO_SAVE_ENABLED)
        assertTrue(!BuildConfig.CANDIDATE_MULTI_AUTO_SAVE_ENABLED)
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val testContext = InstrumentationRegistry.getInstrumentation().context
        CandidatePipelineInstrumentationSupport.ensureWorkManagerInitialized(targetContext, hiltWorkerFactory)
        requireNotNull(WorkManagerTestInitHelper.getTestDriver(targetContext))
        val fixtures = testContext.assets.open("candidate_regression_manifest.json")
            .bufferedReader().use { JSONObject(it.readText()).getJSONArray("fixtures") }
        val matching = (0 until fixtures.length()).map { fixtures.getJSONObject(it) }
            .filter { it.getString("id") == "single_detail_kapiva" }
        require(matching.size == 1) { "Expected exactly one diagnostic fixture" }
        val coordinator = RoomCouponProcessingCoordinator(
            sessionDao = sessionDao,
            candidateDao = candidateDao,
            evidenceDao = evidenceDao,
            boundaryEvidenceDao = boundaryEvidenceDao,
            modeProvider = modeProvider,
            sourceArtifactStore = com.example.coupontracker.data.processing.CandidateSourceArtifactStore(targetContext),
            scheduler = WorkManagerCandidateProcessingScheduler(WorkManager.getInstance(targetContext))
        )
        val previousMode = modeProvider.current()
        modeProvider.set(CandidatePipelineMode.SHADOW)
        try {
            runCandidateFixture(matching.single(), coordinator, transitionOnly = true)
        } finally {
            modeProvider.set(previousMode)
        }
        }
    }

    private suspend fun runCandidateFixture(
        fixture: JSONObject,
        processingCoordinator: RoomCouponProcessingCoordinator,
        transitionOnly: Boolean = false
    ): JSONObject {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val testContext = instrumentation.context
        val targetContext = instrumentation.targetContext
        val id = fixture.getString("id")
        val assetPath = fixture.getString("image")
        val bytes = testContext.assets.open(assetPath).use { it.readBytes() }
        val actualHash = MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
        assertTrue("Fixture hash drift for $id", actualHash == fixture.getString("sha256"))
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: error("Registered candidate fixture is not decodable: $id:$assetPath")
        try {
            assertTrue("Fixture width drift for $id", bitmap.width == fixture.getInt("width"))
            assertTrue("Fixture height drift for $id", bitmap.height == fixture.getInt("height"))
            assertNonBlankFixture(id, bitmap)
        } finally {
            bitmap.recycle()
        }

        val sourceDir = File(targetContext.cacheDir, "candidate_regression_sources").apply { mkdirs() }
        val sourceFile = File(sourceDir, "$id.png").apply { writeBytes(bytes) }
        val couponsBefore = couponDao.getAllCoupons().first().map { it.id }.toSet()
        val result = processingCoordinator.start(
            CouponProcessingRequest(
                sourceUri = Uri.fromFile(sourceFile),
                sourceType = SourceType.GALLERY,
                requestedMode = CandidatePipelineMode.SHADOW
            )
        )
        if (transitionOnly) {
            val state = CandidatePipelineInstrumentationSupport.releaseShadowConstraintsOnce(
                targetContext, result.sessionId
            )
            val couponsAfterTransition = couponDao.getAllCoupons().first().map { it.id }.toSet()
            assertTrue("Shadow diagnostic wrote a Coupon", couponsAfterTransition == couponsBefore)
            Log.i(TAG, "SHADOW_CONSTRAINT_TRANSITION state=${state.name} couponDelta=0 autoSave=false")
            return JSONObject().put("state", state.name).put("couponDelta", 0)
        }
        val settled = CandidatePipelineInstrumentationSupport.awaitSettledSession(
            result.sessionId,
            sessionDao,
            candidateDao
        )
        val session = settled.first
        val candidates = settled.second
        assertTrue("Source was not made durable for $id", session.sourceContentHash == actualHash)
        assertTrue("Source dimensions were not persisted for $id", session.sourceWidth == fixture.getInt("width"))
        assertTrue("Candidate count below manifest minimum for $id", candidates.size >= fixture.getInt("minimumCandidateCount"))
        assertExpectedSurfaces(id, fixture.getJSONArray("expectedSurfaces"), candidates)

        val cropped = candidates.filter { !it.cropArtifactUri.isNullOrBlank() }
        if (fixture.optBoolean("requireCrop")) {
            assertTrue("No durable candidate crop was persisted for $id", cropped.isNotEmpty())
            cropped.forEach { candidate ->
                assertTrue("Candidate crop reused the full source for $id", candidate.cropArtifactUri != session.sourceUri)
                val cropFile = requireNotNull(candidate.cropArtifactUri).removePrefix("file://")
                assertTrue("Candidate crop file is missing for $id", File(cropFile).isFile)
            }
        }
        val evidence = candidates.flatMap { candidate ->
            evidenceDao.getForCandidate(result.sessionId, candidate.candidateId)
        }
        if (fixture.optBoolean("requireCandidateEvidence")) {
            assertTrue("No crop-scoped field evidence was persisted for $id", evidence.isNotEmpty())
            assertTrue("Evidence escaped candidate scope for $id", evidence.all { it.sessionId == result.sessionId })
        }

        val couponsAfter = couponDao.getAllCoupons().first().map { it.id }.toSet()
        assertTrue("Shadow fixture wrote a Coupon for $id", couponsAfter == couponsBefore)
        assertTrue("Shadow fixture linked a Coupon for $id", candidates.none { it.selectedCouponId != null })
        assertTrue("Session persisted Coupon count for shadow fixture $id", session.persistedCouponCount == 0)
        assertTrue(
            "Fixture did not settle in shadow for $id: ${session.status}",
            session.status == "COMPLETED" && candidates.all {
                it.status in setOf("VALIDATED", "PARTIAL_ONLY", "REJECTED", "FAILED")
            }
        )

        return JSONObject()
            .put("id", id)
            .put("sessionId", result.sessionId)
            .put("status", session.status)
            .put("candidateCount", candidates.size)
            .put("cropCount", cropped.size)
            .put("evidenceCount", evidence.size)
            .put("couponWrites", couponsAfter.minus(couponsBefore).size)
    }

    private fun assertExpectedSurfaces(
        fixtureId: String,
        expected: JSONArray,
        candidates: List<CouponProcessingCandidate>
    ) {
        for (index in 0 until expected.length()) {
            val surface = expected.getJSONObject(index)
            val bounds = surface.getJSONObject("bounds")
            val best = candidates
                .filter { candidate ->
                    candidate.regionType == surface.getString("regionType") &&
                        candidate.completeness == surface.getString("completeness")
                }
                .maxOfOrNull { candidate -> normalizedIoU(bounds, candidate) }
                ?: 0.0
            val candidateSummary = candidates.joinToString { candidate ->
                "${candidate.regionType}/${candidate.completeness}:" +
                    "${candidate.normalizedBoundsJson}:" +
                    "validated=${candidate.boundaryValidated}:" +
                    "ambiguous=${candidate.ownershipAmbiguous}"
            }
            assertTrue(
                "No structural match for $fixtureId surface[$index], bestIoU=$best, " +
                    "candidates=$candidateSummary",
                best >= surface.getDouble("minimumIoU")
            )
        }
    }

    private fun normalizedIoU(expected: JSONObject, candidate: CouponProcessingCandidate): Double {
        val left = maxOf(expected.getDouble("left"), candidate.normalizedLeft ?: return 0.0)
        val top = maxOf(expected.getDouble("top"), candidate.normalizedTop ?: return 0.0)
        val right = minOf(expected.getDouble("right"), candidate.normalizedRight ?: return 0.0)
        val bottom = minOf(expected.getDouble("bottom"), candidate.normalizedBottom ?: return 0.0)
        val intersection = maxOf(0.0, right - left) * maxOf(0.0, bottom - top)
        val expectedArea = (expected.getDouble("right") - expected.getDouble("left")) *
            (expected.getDouble("bottom") - expected.getDouble("top"))
        val candidateArea = ((candidate.normalizedRight ?: return 0.0) - (candidate.normalizedLeft ?: return 0.0)) *
            ((candidate.normalizedBottom ?: return 0.0) - (candidate.normalizedTop ?: return 0.0))
        return intersection / (expectedArea + candidateArea - intersection).coerceAtLeast(0.000001)
    }

    private fun assertNonBlankFixture(id: String, bitmap: Bitmap) {
        var minLuminance = 255
        var maxLuminance = 0
        val stepX = maxOf(1, bitmap.width / 32)
        val stepY = maxOf(1, bitmap.height / 32)
        for (y in 0 until bitmap.height step stepY) {
            for (x in 0 until bitmap.width step stepX) {
                val color = bitmap.getPixel(x, y)
                val luminance = (Color.red(color) * 299 + Color.green(color) * 587 + Color.blue(color) * 114) / 1000
                minLuminance = minOf(minLuminance, luminance)
                maxLuminance = maxOf(maxLuminance, luminance)
            }
        }
        assertTrue(
            "Fixture is blank or low-variance placeholder: $id (range=${maxLuminance - minLuminance})",
            maxLuminance - minLuminance >= MIN_FIXTURE_LUMINANCE_RANGE
        )
    }

    private fun emitReportToLogcat(report: JSONObject) {
        val compact = report.toString()
        val chunks = compact.chunked(LOGCAT_CHUNK_SIZE)
        chunks.forEachIndexed { index, chunk ->
            Log.i(TAG, "$REPORT_CHUNK_PREFIX ${index + 1}/${chunks.size}:$chunk")
        }
    }

    private suspend fun appendResults(results: JSONArray, samples: JSONArray?, source: String) {
        if (samples == null) return
        for (index in 0 until samples.length()) {
            val sample = samples.getJSONObject(index)
            results.put(runSample(sample, source))
        }
    }

    private suspend fun runSample(sample: JSONObject, source: String): JSONObject {
        val started = System.currentTimeMillis()
        val bitmap = loadBitmap(sample)
        val result = runCatching {
            extractionService.extractMultipleCoupons(bitmap)
        }
        val latencyMs = System.currentTimeMillis() - started
        val row = JSONObject()
            .put("id", sample.getString("id"))
            .put("source", source)
            .put("latency_ms", latencyMs)

        result.fold(
            onSuccess = { extraction ->
                row.put("parsed", firstCouponJson(extraction))
                row.put("coupons", couponsJson(extraction.coupons))
                row.put("total_detected", extraction.totalDetected)
                row.put("total_extracted", extraction.totalExtracted)
                row.put("total_filtered", extraction.totalFiltered)
            },
            onFailure = { error ->
                row.put("parsed", JSONObject())
                row.put("error", error.message ?: error::class.java.name)
            }
        )
        return row
    }

    private fun loadBitmap(sample: JSONObject): Bitmap {
        val imagePath = sample.getString("image")
        val assetPath = when {
            imagePath.startsWith("canary/") -> imagePath
            imagePath.startsWith("failures/") -> imagePath
            imagePath.startsWith("changed/") -> imagePath
            else -> "canary/${imagePath.substringAfterLast('/')}"
        }
        val stream = InstrumentationRegistry.getInstrumentation()
            .context
            .assets
            .open(assetPath)
        return BitmapFactory.decodeStream(stream)
            ?: error("Could not decode $assetPath")
    }

    private fun firstCouponJson(result: MultiCouponExtractionService.MultiCouponResult): JSONObject {
        val first = result.coupons.firstOrNull()?.coupon ?: return JSONObject()
        return couponJson(first)
    }

    private fun couponsJson(coupons: List<MultiCouponExtractionService.CouponWithConfidence>): JSONArray {
        val array = JSONArray()
        coupons.forEach { couponWithConfidence ->
            array.put(
                couponJson(couponWithConfidence.coupon)
                    .put("confidence", couponWithConfidence.confidence.toDouble())
            )
        }
        return array
    }

    private fun couponJson(coupon: Coupon): JSONObject =
        JSONObject()
            .put("storeName", coupon.storeName)
            .put("description", coupon.description)
            .put("redeemCode", coupon.redeemCode ?: "unknown")
            .put("expiryDate", coupon.expiryDate?.time ?: "unknown")
            .put("storeNameSource", coupon.storeNameSource ?: "unknown")
            .put("storeNameEvidence", JSONArray(coupon.storeNameEvidence))
            .put("needsAttention", coupon.needsAttention)

    private companion object {
        private const val TAG = "ExtractionSmokeTest"
        private const val REPORT_CHUNK_PREFIX = "EXTRACTION_SMOKE_REPORT_CHUNK"
        private const val LOGCAT_CHUNK_SIZE = 3000
        private const val MIN_FIXTURE_LUMINANCE_RANGE = 24
    }
}
