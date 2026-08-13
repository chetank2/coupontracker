package com.example.coupontracker.extraction

import android.net.Uri
import android.util.Log
import androidx.hilt.work.HiltWorkerFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkManager
import com.example.coupontracker.data.local.CouponCandidateBoundaryEvidenceDao
import com.example.coupontracker.data.local.CouponCandidateFieldEvidenceDao
import com.example.coupontracker.data.local.CouponDao
import com.example.coupontracker.data.local.CouponProcessingCandidateDao
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.data.processing.RoomCouponProcessingCoordinator
import com.example.coupontracker.data.processing.WorkManagerCandidateProcessingScheduler
import com.example.coupontracker.data.preferences.SecurePreferencesManager
import com.example.coupontracker.domain.processing.CandidatePipelineMode
import com.example.coupontracker.domain.processing.CandidatePipelineModeProvider
import com.example.coupontracker.domain.processing.CouponProcessingRequest
import com.example.coupontracker.domain.processing.SourceType
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import java.io.File
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class ExternalCouponCorpusTest {
    @get:Rule
    val hiltRule = HiltAndroidRule(this)

    @Inject lateinit var modeProvider: CandidatePipelineModeProvider
    @Inject lateinit var sessionDao: CouponProcessingSessionDao
    @Inject lateinit var candidateDao: CouponProcessingCandidateDao
    @Inject lateinit var evidenceDao: CouponCandidateFieldEvidenceDao
    @Inject lateinit var boundaryEvidenceDao: CouponCandidateBoundaryEvidenceDao
    @Inject lateinit var couponDao: CouponDao
    @Inject lateinit var hiltWorkerFactory: HiltWorkerFactory
    @Inject lateinit var securePreferencesManager: SecurePreferencesManager

    @Test
    fun uploads_every_image_through_persisted_candidate_pipeline() = runBlocking {
        hiltRule.inject()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val targetContext = instrumentation.targetContext
        val arguments = InstrumentationRegistry.getArguments()
        val corpusDir = arguments.getString(ARG_CORPUS_DIR)?.let(::File)
            ?: File(targetContext.getExternalFilesDir(null), DEFAULT_CORPUS_DIR)
        val requestedMode = arguments.getString(ARG_MODE)
            ?.let { CandidatePipelineMode.valueOf(it) }
            ?: CandidatePipelineMode.SHADOW
        val runStartedAt = System.currentTimeMillis()
        val runLabel = arguments.getString(ARG_RUN_LABEL)
        val requestedGemmaEnabled = arguments.getString(ARG_GEMMA_ENABLED)
            ?.toBooleanStrictOrNull()
        val runId = ExternalCouponCorpusReportBuilder.newRunId(runLabel, UUID.randomUUID().toString())
        val reportDirectory = requireNotNull(targetContext.getExternalFilesDir(null))
        val latestReportFile = File(reportDirectory, REPORT_FILE)
        check(latestReportFile.delete() || !latestReportFile.exists()) {
            "Previous latest corpus report could not be cleared"
        }
        val images = corpusDir.listFiles().orEmpty()
            .filter { it.isFile && it.extension.lowercase() in SUPPORTED_EXTENSIONS }
            .sortedBy(File::getName)
        assertTrue("External coupon corpus is empty: ${corpusDir.absolutePath}", images.isNotEmpty())

        CandidatePipelineInstrumentationSupport.ensureWorkManagerInitialized(
            targetContext,
            hiltWorkerFactory
        )
        val coordinator = RoomCouponProcessingCoordinator(
            sessionDao = sessionDao,
            candidateDao = candidateDao,
            evidenceDao = evidenceDao,
            boundaryEvidenceDao = boundaryEvidenceDao,
            modeProvider = modeProvider,
            sourceArtifactStore = com.example.coupontracker.data.processing.CandidateSourceArtifactStore(
                targetContext
            ),
            scheduler = WorkManagerCandidateProcessingScheduler(WorkManager.getInstance(targetContext))
        )
        val previousMode = modeProvider.current()
        val previousGemmaEnabled = securePreferencesManager.isGemmaVisionVerifierEnabled()
        val couponsBefore = couponDao.getAllCoupons().first().map { it.id }.toSet()
        val rows = mutableListOf<org.json.JSONObject>()
        val freshSessionIds = mutableSetOf<String>()
        modeProvider.set(requestedMode)
        requestedGemmaEnabled?.let(securePreferencesManager::setGemmaVisionVerifierEnabled)
        try {
            images.forEach { image ->
                val result = coordinator.start(
                    CouponProcessingRequest(
                        sourceUri = Uri.fromFile(image),
                        sourceType = SourceType.GALLERY,
                        requestedMode = requestedMode
                    )
                )
                val (session, candidates) =
                    CandidatePipelineInstrumentationSupport.awaitSettledSession(
                        result.sessionId,
                        sessionDao,
                        candidateDao
                    )
                check(freshSessionIds.add(session.sessionId)) {
                    "Corpus run reused session ${session.sessionId}"
                }
                check(session.createdAt >= runStartedAt) {
                    "Corpus run observed stale session ${session.sessionId}"
                }
                val evidence = candidates.associate { candidate ->
                    candidate.candidateId to evidenceDao.getForCandidate(
                        session.sessionId,
                        candidate.candidateId
                    )
                }
                rows += ExternalCouponCorpusReportBuilder.imageRow(
                    image,
                    session,
                    candidates,
                    evidence
                )
            }
        } finally {
            modeProvider.set(previousMode)
            securePreferencesManager.setGemmaVisionVerifierEnabled(previousGemmaEnabled)
        }

        val couponsAfter = couponDao.getAllCoupons().first().map { it.id }.toSet()
        if (requestedMode == CandidatePipelineMode.SHADOW) {
            assertTrue("External shadow corpus wrote a Coupon", couponsAfter == couponsBefore)
        }
        val report = ExternalCouponCorpusReportBuilder.report(
            runId = runId,
            startedAt = runStartedAt,
            completedAt = System.currentTimeMillis(),
            corpusDir = corpusDir,
            requestedMode = requestedMode,
            gemmaEnabled = requestedGemmaEnabled ?: previousGemmaEnabled,
            imageRows = rows,
            couponWrites = couponsAfter.minus(couponsBefore).size
        )
        val reportFile = File(
            reportDirectory,
            ExternalCouponCorpusReportBuilder.reportFileName(runId)
        )
        reportFile.writeText(report.toString(2))
        latestReportFile.writeText(report.toString(2))
        Log.i(TAG, "EXTERNAL_COUPON_CORPUS_REPORT:$report")
        assertTrue("External corpus report was not written", reportFile.isFile)
        assertTrue("Latest corpus report was not written", latestReportFile.isFile)
    }

    private companion object {
        const val TAG = "ExternalCouponCorpus"
        const val ARG_CORPUS_DIR = "externalCorpusDir"
        const val ARG_MODE = "externalCorpusMode"
        const val ARG_RUN_LABEL = "externalCorpusRunLabel"
        const val ARG_GEMMA_ENABLED = "externalGemmaEnabled"
        const val DEFAULT_CORPUS_DIR = "coupon-corpus"
        const val REPORT_FILE = "external_coupon_corpus_report.json"
        val SUPPORTED_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp")
    }
}
