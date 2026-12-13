package com.example.coupontracker.extraction

import android.content.ContentValues
import android.content.pm.ApplicationInfo
import android.provider.MediaStore
import com.example.coupontracker.ui.intake.IntakePresentationAdapter
import java.security.MessageDigest
import org.json.JSONObject
import org.json.JSONArray
import com.example.coupontracker.model.CouponModelStore
import com.example.coupontracker.data.local.CouponProcessingStageEventDao
import com.example.coupontracker.data.local.CouponProcessingStageLeaseDao
import com.example.coupontracker.data.processing.CandidateStageScope
import org.junit.Assume.assumeTrue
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class MultiCouponHarnessTest {
    @get:Rule
    val hiltRule = HiltAndroidRule(this)

    @Inject lateinit var modeProvider: CandidatePipelineModeProvider
    @Inject lateinit var sessionDao: CouponProcessingSessionDao
    @Inject lateinit var candidateDao: CouponProcessingCandidateDao
    @Inject lateinit var evidenceDao: CouponCandidateFieldEvidenceDao
    @Inject lateinit var boundaryEvidenceDao: CouponCandidateBoundaryEvidenceDao
    @Inject lateinit var couponDao: CouponDao
    @Inject lateinit var hiltWorkerFactory: HiltWorkerFactory

    @Inject lateinit var events: CouponProcessingStageEventDao
    @Inject lateinit var leases: CouponProcessingStageLeaseDao
    @Inject lateinit var models: CouponModelStore

    /** Opt in only on an empty isolated debug install. No reference value is fed into a field. */
    @Test
    fun fiveRealScreens() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("multiCouponHarness") == "true")
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        check(targetContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
        hiltRule.inject()
        check(couponDao.getAllCoupons().first().isEmpty())
        check(models.installed == null)
        val modelDir = File(targetContext.filesDir, "model-test").canonicalFile
        val model = File(modelDir, requireNotNull(args.getString("couponModelFile"))).canonicalFile
        check(model.parentFile == modelDir && model.isFile)
        val checksum = requireNotNull(args.getString("couponModelSha256"))
        check(checksum.matches(Regex("[0-9a-f]{64}")))
        val root = File(targetContext.filesDir, "harness-test")
        val cases = JSONArray(File(root, "manifest.json").readText())
        check(cases.length() == 5 && (0..4).map { cases.getString(it) }.distinct().size == 5)
        val mode = CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY
        val resolver = targetContext.contentResolver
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
        modeProvider.set(mode)
        try {
            model.inputStream().use { models.install(it, model.length(), model.name, checksum) {} }
            check(models.installed?.selected == true)
            for (index in 1..5) {
                val image = File(root, "$index.png").readBytes()
                check(digest(image) == cases.getString(index - 1))
                check(couponDao.getAllCoupons().first().isEmpty())
                // A pending fixture exercises real MediaStore metadata without publishing a gallery item.
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, "review-" + UUID.randomUUID() + ".png")
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.DATE_TAKEN, System.currentTimeMillis() - 600_000L)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
                try {
                    requireNotNull(resolver.openOutputStream(uri)).use { it.write(image) }
                    val request = CouponProcessingRequest(uri, SourceType.GALLERY, mode, UUID.randomUUID().toString())
                    val result = coordinator.start(request)
                    val sid = result.sessionId
                    check(result.effectiveMode == mode)
                    val (session, candidates) = CandidatePipelineInstrumentationSupport.awaitSettledSession(
                        sid, sessionDao, candidateDao
                    )
                    check(session.sourceContentHash == digest(image))
                    val writes = couponDao.getAllCoupons().first().size
                    check(writes == 0 && session.persistedCouponCount == 0)
                    val snapshot = coordinator.observe(sid).first()
                    val rows = candidates.map { c ->
                        check(!c.autoSaveEligible && c.selectedCouponId == null)
                        val id = c.candidateId
                        val review = IntakePresentationAdapter().candidate(snapshot, id)
                        val scope = CandidateStageScope(sid, id, session.layoutRevision, "HYBRID_FIELD_GEMMA")
                        val lease = leases.get(scope.scopeKey, scope.layoutRevision, scope.stage)
                        val attempts = events.getForStage(scope.scopeKey, scope.layoutRevision, scope.stage)
                        check(attempts.size <= 1 && attempts.all { it.candidateId == id && it.attempt == 1 })
                        val readings = evidenceDao.getForCandidate(sid, id).filter {
                            it.fieldType in setOf("STORE", "OFFER", "EXPIRY", "EXPIRY_WORDING", "CODE")
                        }.map { field ->
                            if (field.extractionStrategy == "VISUAL_AMOUNT_REREAD") {
                                check(field.fieldType == "OFFER" && field.status == "REJECTED" && field.source == "OCR")
                                check(field.reason == "CONFIRM_CROP_READING" && JSONArray(field.ocrSpanIdsJson).length() > 0)
                                val offer = requireNotNull(review?.reviewFields?.offer)
                                check(offer.prefill == null && offer.label.name == "CHECK_THIS")
                                check(offer.suggestion != null && offer.suggestion == field.proposedValue)
                            }
                            if (field.extractionStrategy == "MODEL_OCR_POINTER") {
                                check(field.status == "REJECTED" && field.source == "OCR" && attempts.size == 1)
                                check(JSONArray(field.ocrSpanIdsJson).length() > 0)
                            }
                            JSONObject().put("field", field.fieldType).put("status", field.status)
                                .put("strategy", field.extractionStrategy).put("value", field.proposedValue)
                                .put("absence", field.absenceState).put("reason", field.reason)
                                .put("spans", JSONArray(field.ocrSpanIdsJson))
                        }
                        val form = review?.reviewFields?.let {
                            listOf(it.store, it.offer, it.expiry, it.code).map { f ->
                                JSONObject().put("field", f.field.name).put("label", f.label.name)
                                    .put("prefill", f.prefill).put("suggestion", f.suggestion)
                            }
                        }.orEmpty()
                        JSONObject().put("id", id).put("status", c.status).put("review", review != null)
                            .put("bounds", JSONArray(listOf(c.pixelLeft, c.pixelTop, c.pixelRight, c.pixelBottom)))
                            .put("reason", c.rejectionReason ?: c.bundleValidationReason)
                            .put("lease", lease?.state).put("attempts", attempts.size)
                            .put("outcome", attempts.singleOrNull()?.outcome)
                            .put("ms", attempts.singleOrNull()?.latencyMs)
                            .put("fields", JSONArray(form)).put("evidence", JSONArray(readings))
                    }
                    // Sensitive readings stay in private debug storage for local scoring only.
                    val report = JSONObject().put("sha256", session.sourceContentHash).put("session", sid)
                        .put("configured", session.configuredMode).put("effective", session.effectiveMode)
                        .put("rollout", session.rolloutMode).put("revision", session.layoutRevision)
                        .put("status", session.status).put("writes", writes).put("candidates", JSONArray(rows))
                    File(root, "$index.json").writeText(report.toString())
                } finally {
                    check(resolver.delete(uri, null, null) == 1)
                }
            }
        } finally {
            modeProvider.set(previousMode)
            models.remove()
        }
    }

    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }
}
