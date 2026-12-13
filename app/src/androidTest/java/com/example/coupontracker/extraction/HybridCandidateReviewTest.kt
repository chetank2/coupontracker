package com.example.coupontracker.extraction

import android.content.ContentValues
import android.content.pm.ApplicationInfo
import android.provider.MediaStore
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.repository.CouponRepository
import com.example.coupontracker.domain.usecase.CandidateReviewCodeAbsence
import com.example.coupontracker.domain.usecase.CandidateReviewResult
import com.example.coupontracker.domain.usecase.CandidateReviewSaveCommand
import com.example.coupontracker.domain.usecase.ResolveCandidateReviewUseCase
import com.example.coupontracker.extraction.candidate.HybridCandidateAdapter
import com.example.coupontracker.ui.intake.IntakePresentationAdapter
import java.security.MessageDigest
import java.util.Calendar
import org.json.JSONObject
import org.junit.Assume.assumeTrue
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
import com.example.coupontracker.domain.processing.CandidatePipelineMode
import com.example.coupontracker.domain.processing.CandidatePipelineModeProvider
import com.example.coupontracker.domain.processing.CouponProcessingRequest
import com.example.coupontracker.domain.processing.SourceType
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Provider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class HybridCandidateReviewTest {
    @get:Rule
    val hiltRule = HiltAndroidRule(this)

    @Inject lateinit var modeProvider: CandidatePipelineModeProvider
    @Inject lateinit var sessionDao: CouponProcessingSessionDao
    @Inject lateinit var candidateDao: CouponProcessingCandidateDao
    @Inject lateinit var evidenceDao: CouponCandidateFieldEvidenceDao
    @Inject lateinit var boundaryEvidenceDao: CouponCandidateBoundaryEvidenceDao
    @Inject lateinit var couponDao: CouponDao
    @Inject lateinit var hiltWorkerFactory: HiltWorkerFactory
    @Inject lateinit var saveProvider: Provider<ResolveCandidateReviewUseCase>
    @Inject lateinit var repositoryProvider: Provider<CouponRepository>

    /** Opt in only on an empty isolated debug install. No reference value is fed into a field. */
    @Test
    fun fiveThroughIntakeReviewAndReplay() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("hybridReviewFive") == "true")
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        check(targetContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
        hiltRule.inject()
        check(couponDao.getAllCoupons().first().isEmpty())
        val root = File(targetContext.filesDir, "hybrid-review")
        val manifest = File(root, "five-reference-digests.json").readBytes()
        check(digest(manifest) == "41be4c3ecb6c940dabf01e3bf080e13bcce96324d81f801be38efe06de0eb0f8")
        val cases = JSONObject(manifest.decodeToString())
        check(cases.length() == 5)
        val mode = CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY
        val resolver = targetContext.contentResolver
        CandidatePipelineInstrumentationSupport.ensureWorkManagerInitialized(
            targetContext,
            hiltWorkerFactory
        )
        val save = saveProvider.get()
        val repository = repositoryProvider.get()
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
            cases.keys().asSequence().forEachIndexed { index, label ->
                val oracle = cases.getJSONObject(label)
                val image = File(root, "$label.png").readBytes()
                check(digest(image) == oracle.getString("sha256"))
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
                    check(session.timestampSource in setOf("MEDIASTORE_MEDIUM", "EXIF_HIGH"))
                    Log.i(TAG, "$label expiry anchor=" + session.timestampSource)
                    check(couponDao.getAllCoupons().first().size == index)
                    val snapshot = coordinator.observe(sid).first()
                    val presentation = IntakePresentationAdapter()
                    val bounds = oracle.getJSONArray("bounds")
                    val expected = List(4) { bounds.getInt(it) }
                    val picks = candidates.mapNotNull { c ->
                        val row = presentation.candidate(snapshot, c.candidateId)
                        Log.i(TAG, "$label status=" + c.status + " selected=" + (row != null) +
                            " fields=" + row?.acceptedFields?.keys + " measured=" +
                            (c.ownershipSource == HybridCandidateAdapter.SOURCE))
                        check(!c.autoSaveEligible && c.selectedCouponId == null)
                        if (row != null) {
                            check(c.ownershipSource == HybridCandidateAdapter.SOURCE && c.boundaryValidated)
                            val measured = listOf(c.pixelLeft, c.pixelTop, c.pixelRight, c.pixelBottom)
                            check(measured.indices.all { kotlin.math.abs(requireNotNull(measured[it]) - expected[it]) <= 2 })
                            check(listOf(c.cropPixelLeft, c.cropPixelTop, c.cropPixelRight, c.cropPixelBottom) == measured)
                            check(c.cropArtifactUri?.endsWith(".png") == true)
                        }
                        row
                    }
                    val review = requireNotNull(picks.singleOrNull()) { "$label unexpected review count " + picks.size }
                    val draft = requireNotNull(review.coupon)
                    val id = review.candidateId
                    val evidence = evidenceDao.getForCandidate(sid, id)
                    val wording = evidence.single { it.fieldType == "EXPIRY_WORDING" && it.status == "OBSERVED" }
                    val printed = requireNotNull(wording.proposedValue)
                    val fields = oracle.getJSONObject("fields")
                    check(digest(printed.toByteArray()) == fields.getString("expiry_info")) { "$label printed expiry" }
                    val window = Regex("""(?i)(\d+)\s+(day|hour)s?\b""").find(printed)!!.groupValues
                    val expiry = Calendar.getInstance().apply {
                        timeInMillis = requireNotNull(session.captureTimestamp)
                        add(if (window[2].equals("day", true)) Calendar.DAY_OF_YEAR else Calendar.HOUR_OF_DAY,
                            window[1].toInt())
                    }.time
                    fun verify(coupon: Coupon) {
                        check(digest(coupon.storeName.toByteArray()) == fields.getString("store_name")) { "$label store" }
                        check(digest(coupon.description.toByteArray()) == fields.getString("description")) { "$label offer" }
                        check(coupon.expiryDate == expiry) { "$label expiry" }
                        if (fields.isNull("redeem_code")) {
                            check(coupon.redeemCode == null)
                        } else {
                            check(coupon.redeemCode?.let { digest(it.toByteArray()) } == fields.getString("redeem_code")) {
                                "$label code"
                            }
                        }
                        check(coupon.imageUri == review.cropUri)
                    }
                    verify(draft)
                    val absence = if (draft.redeemCode == null) CandidateReviewCodeAbsence.NOT_VISIBLE else null
                    val command = CandidateReviewSaveCommand(draft, absence)
                    val saved = save.accept(sid, id, command)
                    check(saved is CandidateReviewResult.Accepted && !saved.alreadyCommitted) { "$label save refused" }
                    val readback = requireNotNull(couponDao.getCouponById(saved.couponId))
                    verify(readback)
                    if (absence != null) check(readback.codeState == absence.persistedState)
                    check(repository.getAllCoupons().first().count { it.id == readback.id } == 1)
                    repository.updateCouponPriority(readback.id, true)
                    check(coordinator.start(request).sessionId == sid)
                    check(save.accept(sid, id, command) == CandidateReviewResult.Accepted(readback.id, true))
                    val replay = requireNotNull(repository.observeCouponById(readback.id).first())
                    check(replay.isPriority)
                    verify(replay)
                    check(couponDao.getAllCoupons().first().size == index + 1)
                    val settled = requireNotNull(sessionDao.getById(sid))
                    check(settled.status == "COMPLETED" && settled.completedAt != null)
                    check(settled.persistedCouponCount == 1 && settled.reviewCandidateCount == 0)
                    check(sessionDao.observeAuthoritativeActionRequiredSessions().first().none { it.sessionId == sid })
                    Log.i(TAG, "$label exact reviewed save, replay preserved edit")
                } finally {
                    check(resolver.delete(uri, null, null) == 1)
                }
            }
        } finally {
            modeProvider.set(previousMode)
        }
    }

    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }

    private companion object { const val TAG = "HybridReviewFive" }
}
