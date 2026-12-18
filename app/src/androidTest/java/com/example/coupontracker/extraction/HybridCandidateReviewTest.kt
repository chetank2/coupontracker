package com.example.coupontracker.extraction

import android.os.SystemClock
import androidx.work.Configuration
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.llm.gemma.GemmaVisionControl
import com.example.coupontracker.llm.gemma.GemmaVisionControlState
import com.example.coupontracker.llm.gemma.GemmaVisionRuntime
import com.example.coupontracker.llm.gemma.GemmaVisionRuntimeState
import kotlinx.coroutines.delay
import org.json.JSONArray
import com.example.coupontracker.util.ImageMetadataExtractor
import android.net.Uri
import com.example.coupontracker.domain.processing.GalleryAutoSavePolicy
import com.example.coupontracker.domain.usecase.UnresolvedGalleryArea
import com.example.coupontracker.ui.home.ProcessingHomeClassification
import com.example.coupontracker.ui.home.ProcessingHomePolicy
import com.example.coupontracker.extraction.candidate.CandidateBundleValidationInput
import com.example.coupontracker.extraction.candidate.CandidateFieldOwnershipPolicy
import com.example.coupontracker.extraction.candidate.CandidateExpiryResolutionPolicy
import com.example.coupontracker.extraction.candidate.CandidateLayoutResolution
import com.example.coupontracker.extraction.candidate.CandidateRepeatedSectionCounter
import com.example.coupontracker.extraction.ownership.CouponOwnershipConfig
import com.example.coupontracker.worker.CandidateCropExtractionService
import com.example.coupontracker.util.RedeemCodeSanitizer
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import com.example.couponprototype.AmountDisputeKind
import com.example.couponprototype.CodeDisputeRead
import com.example.couponprototype.DisputedAmount
import com.example.couponprototype.GlyphEvidence
import com.example.couponprototype.CouponPipeline
import com.example.couponprototype.CouponRegionDetector
import com.example.couponprototype.CropOcr
import com.example.couponprototype.OwnedCrop
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.worker.CandidateCropReadyAnalysis
import android.content.pm.ApplicationInfo
import android.provider.MediaStore
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.repository.CouponRepository
import com.example.coupontracker.domain.usecase.CandidateCodeReviewClass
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

    @Inject lateinit var remainingAreas: Provider<UnresolvedGalleryArea>
    @Inject lateinit var liveDatabase: Provider<CouponDatabase>
    @Inject lateinit var liveCoordinator: Provider<RoomCouponProcessingCoordinator>
    @Inject lateinit var liveRuntime: Provider<GemmaVisionRuntime>
    @Inject lateinit var liveControl: Provider<GemmaVisionControl>

    /** Explicitly opted-in, disposable user-0 install only. Uses the real WorkerFactory and model. */
    @Test fun liveGalleryFive() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("liveGalleryFive") == "true")
        check(args.getString("simulateRemainingAreaSkip") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fixtures = GalleryFivePhoneFixtures(context, args)
        hiltRule.inject()
        val db = liveDatabase.get()
        val sql = db.openHelper.readableDatabase
        sql.query("SELECT name FROM sqlite_master WHERE type='table'").use { tables ->
            while (tables.moveToNext()) {
                val name = tables.getString(0)
                if (name in setOf("android_metadata", "room_master_table", "sqlite_sequence")) continue
                check(name.matches(Regex("[a-zA-Z0-9_]+")))
                sql.query("SELECT 1 FROM `$name` LIMIT 1").use { check(!it.moveToFirst()) }
            }
        }
        if (!WorkManager.isInitialized()) {
            WorkManager.initialize(context, Configuration.Builder().setWorkerFactory(hiltWorkerFactory).build())
        }
        val coordinator = liveCoordinator.get()
        val control = liveControl.get()
        val healthStart = SystemClock.elapsedRealtime()
        fixtures.checkpoint("HEALTH_START")
        val health = liveRuntime.get().runHealthCheck()
        fixtures.health(health.state.name, SystemClock.elapsedRealtime() - healthStart)
        check(health.state == GemmaVisionRuntimeState.READY)
        val wasEnabled = control.current().state == GemmaVisionControlState.ENABLED
        val mode = CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY
        val previous = modeProvider.current()
        val completed = mutableMapOf<GalleryFivePhoneFixtures.Case, Pair<CouponProcessingRequest, List<GalleryReviewDraft>>>()
        try {
            check(control.setEnabled(true).state == GemmaVisionControlState.ENABLED)
            modeProvider.set(mode)
            for (case in fixtures.cases) {
                val start = SystemClock.elapsedRealtime()
                fixtures.checkpoint("INTAKE")
                fixtures.withPendingImage(case) { uri ->
                    val request = CouponProcessingRequest(uri, SourceType.GALLERY, mode, UUID.randomUUID().toString())
                    val result = coordinator.start(request)
                    val sid = result.sessionId
                    check(result.effectiveMode == mode && result.committedCouponIds.isEmpty())
                    case.row.put("intakeMs", SystemClock.elapsedRealtime() - start)
                    fixtures.checkpoint("WORKERS")
                    val session = awaitGalleryWorkers(sid, case, fixtures)
                    check(session.sourceContentHash == case.hash && session.sourceType == SourceType.GALLERY.name)
                    check(session.effectiveMode == mode.name && session.configuredMode == mode.name)
                    check(session.persistedCouponCount == 0 && couponDao.getAllCoupons().first().isEmpty())
                    val snapshot = coordinator.observe(sid).first()
                    val all = snapshot.candidates
                    check(all.none { it.autoSaveEligible || it.selectedCouponId != null })
                    val adapter = IntakePresentationAdapter()
                    val drafts = all.mapNotNull { c ->
                        adapter.candidate(snapshot, c.candidateId)?.let { GalleryReviewDraft(c, it) }
                    }
                    val crops = all.count { !it.cropArtifactUri.isNullOrBlank() }
                    val events = galleryEvents(sid)
                    val layout = events.filter { it.getString("stage") == "GEMMA_LAYOUT_DIAGNOSTIC" }
                    case.row.put("events", JSONArray(events)).put("totalMs", SystemClock.elapsedRealtime() - start)
                        .put("timestampSource", session.timestampSource).put("candidateCount", all.size)
                        .put("cropCount", crops).put("ownedReviews", drafts.size).put("writesBeforeReview", 0)
                        .put("reviews", JSONArray(drafts.map { it.report }))
                        .put("candidates", JSONArray(all.map { c ->
                            val evidence = snapshot.fieldEvidence.filter { it.candidateId == c.candidateId }
                            val fields = JSONObject()
                            for (key in listOf("STORE", "OFFER", "CODE", "EXPIRY")) {
                                val rows = evidence.filter { it.fieldType == key }
                                fields.put(key, JSONObject()
                                    .put("accepted", rows.count { it.status == "ACCEPTED" })
                                    .put("rejected", rows.count { it.status == "REJECTED" })
                                    .put("distinctValues", rows.mapNotNull { it.proposedValue }.distinct().size)
                                    .put("maxLength", rows.maxOfOrNull { it.proposedValue.orEmpty().length } ?: 0)
                                    .put("hasDigits", rows.any { it.proposedValue?.any(Char::isDigit) == true })
                                    .put("hasLetters", rows.any { it.proposedValue?.any(Char::isLetter) == true }))
                            }
                            JSONObject().put("status", c.status).put("validated", c.boundaryValidated)
                                .put("box", JSONArray(listOf(c.pixelLeft, c.pixelTop, c.pixelRight, c.pixelBottom)))
                                .put("type", c.regionType).put("complete", c.completeness)
                                .put("evidenceCount", evidence.size).put("fields", fields)
                                .put("boundaryCount", snapshot.boundaryEvidence.count { it.candidateId == c.candidateId })
                                .put("ambiguous", c.ownershipAmbiguous).put("decision", c.bundleValidationDecision)
                                .put("reason", c.bundleValidationReason?.takeIf { it.matches(Regex("[A-Z_]{1,80}")) })
                        }))
                    when {
                        session.status != "REVIEW_REQUIRED" -> case.fail(session.lastCompletedStage, session.failureCode ?: "SESSION_FAILED")
                        case.time != null && session.captureTimestamp != case.time -> case.fail("INTAKE", "TIMESTAMP_MISMATCH")
                        case.expected == 1 && layout.singleOrNull()?.optString("outcome") != "SUCCESS_WITH_RESULT" ->
                            case.fail("GEMMA_LAYOUT", layout.firstOrNull()?.optString("outcome") ?: "NO_EVENT")
                        case.expected == 0 && session.lastCompletedStage != "LAYOUT_UNRESOLVED" ->
                            case.fail("LAYOUT", "EXPECTED_UNRESOLVED")
                        crops != case.expected -> case.fail("LAYOUT", "CROP_COUNT")
                        drafts.size != case.expected -> case.fail("REVIEW", "REVIEW_COUNT")
                    }
                    completed[case] = request to drafts
                }
                fixtures.checkpoint("PROJECTED")
            }
            check(couponDao.getAllCoupons().first().isEmpty() && completed.size == 5)
            fixtures.checkpoint("FROZEN")
            val references = fixtures.openReferences()
            val ids = mutableSetOf<Long>()
            for ((case, pair) in completed) {
                val (request, drafts) = pair
                val answers = references.getValue(case)
                if (drafts.map { it.crop }.toSet() != answers.keys || drafts.size != answers.size) {
                    case.fail("GEOMETRY", "CROP_MISMATCH")
                }
                if (case.failure != null || drafts.isEmpty()) continue
                val simulated = drafts.map { it.simulate(answers.getValue(it.crop), requireNotNull(case.time)) }
                fixtures.checkpoint("SIMULATED_REVIEW", ids.size)
                for ((draft, command) in drafts.zip(simulated)) {
                    val reason = saveAndReplay(draft, command, ids)
                    case.row.put("writes", drafts.count { it.report.has("saved") })
                    if (reason != null) {
                        case.fail("REVIEW_SAVE", reason)
                        break
                    }
                    fixtures.checkpoint("REPLAYED", ids.size)
                }
                if (case.failure == null) {
                    val replay = coordinator.start(request)
                    val original = drafts.first().candidate.sessionId
                    check(replay.sessionId == original)
                    fixtures.approvedRemaining(case)?.let { approved ->
                        verifyRemainingArea(case, original, approved)
                        fixtures.checkpoint("REMAINING_AREA_CHECKED", ids.size)
                    }
                    val settled = requireNotNull(sessionDao.getById(original))
                    if (settled.status != "COMPLETED" || settled.persistedCouponCount != case.expected ||
                        settled.reviewCandidateCount != 0) case.fail("SETTLEMENT", "INCOMPLETE")
                }
                check(couponDao.getAllCoupons().first().map { it.id }.toSet() == ids)
            }
            val passed = ids.size == 7 && fixtures.cases.none { it.failure != null }
            fixtures.checkpoint(if (passed) "COMPLETE" else "FAILED", ids.size)
            check(passed) { "Gallery review incomplete. Inspect the private report." }
        } finally {
            modeProvider.set(previous)
            if (!wasEnabled) control.setEnabled(false)
        }
    }

    private suspend fun verifyRemainingArea(
        case: GalleryFivePhoneFixtures.Case, sid: String, approved: List<Int>
    ) {
        val session = requireNotNull(sessionDao.getById(sid))
        val areas = remainingAreas.get()
        val before = couponDao.getAllCoupons().first().associateBy { it.id }
        val display = areas.find(sid, session.layoutRevision)
        case.row.put("remainingAreaAvailable", display != null).put("beforeSkip", session.status)
            .put("beforeReviewCount", session.reviewCandidateCount).put("readyCount", session.readyCandidateCount)
            .put("stage", session.lastCompletedStage).put("processedItems", session.processedItems)
        if (display == null || display.source.contentHash != case.hash ||
            with(display.bounds) { listOf(left, top, right, bottom) } != approved ||
            ProcessingHomePolicy.classify(session) != ProcessingHomeClassification.ACTION_REQUIRED
        ) return case.fail("REMAINING_AREA", "UNEXPECTED_PROJECTION")
        val candidates = candidateDao.getForRevision(sid, session.layoutRevision)
        val saved = candidates.filter { it.status == "COMMITTED" }
        if (saved.size != case.expected || !areas.confirm(display)) return case.fail("REMAINING_AREA", "NOT_CONFIRMED")
        val after = requireNotNull(sessionDao.getById(sid))
        val skipped = requireNotNull(candidateDao.get(sid, display.candidateId))
        check(skipped.status == "REJECTED" && skipped.rejectionReason == "USER_REJECTED")
        check(saved.all { it == candidateDao.get(sid, it.candidateId) })
        check(couponDao.getAllCoupons().first().associateBy { it.id } == before)
        check(ProcessingHomePolicy.classify(after) == ProcessingHomeClassification.HIDDEN)
        check(after.rejectedCandidateCount == 1 && after.reviewCandidateCount == 0 && !areas.confirm(display))
        case.row.put("simulatedSkip", true).put("afterSkip", after.status)
            .put("remainingStatus", skipped.rejectionReason).put("savedUnchanged", true).put("queueHidden", true)
    }

    private suspend fun awaitGalleryWorkers(
        sid: String, case: GalleryFivePhoneFixtures.Case, fixtures: GalleryFivePhoneFixtures
    ): CouponProcessingSession {
        val start = SystemClock.elapsedRealtime()
        var previous = ""
        while (true) {
            val session = requireNotNull(sessionDao.getById(sid))
            val candidates = candidateDao.getForSession(sid)
            val state = session.status + "/" + session.lastCompletedStage
            if (state != previous) {
                case.row.put("status", session.status).put("workerStage", session.lastCompletedStage)
                fixtures.checkpoint("WORKERS")
                previous = state
            }
            if (CandidatePipelineInstrumentationSupport.isSettled(session.status, candidates.map { it.status })) return session
            if (SystemClock.elapsedRealtime() - start > 600_000L) {
                case.fail(session.lastCompletedStage, "WORKER_TIMEOUT")
                case.row.put("events", JSONArray(galleryEvents(sid)))
                fixtures.checkpoint("TIMEOUT")
                error("A worker may still be active")
            }
            delay(500)
        }
    }

    // Room reports stage attempts, not generated tokens. Do not infer native calls from elapsed time.
    private fun galleryEvents(sid: String): List<JSONObject> {
        val sql = liveDatabase.get().openHelper.readableDatabase
        return sql.query(
            "SELECT stage,attempt,outcome,latencyMs,failureCode FROM coupon_processing_stage_events " +
                "WHERE sessionId=? ORDER BY startedAt", arrayOf(sid)
        ).use { rows ->
            buildList {
                while (rows.moveToNext()) {
                    add(JSONObject().put("stage", rows.getString(0)).put("attempt", rows.getInt(1))
                        .put("outcome", rows.getString(2)).put("ms", if (rows.isNull(3)) JSONObject.NULL else rows.getLong(3))
                        .put("reason", rows.getString(4)?.takeIf { it.matches(Regex("[A-Z_]{1,80}")) }))
                }
            }
        }
    }

    private suspend fun saveAndReplay(
        draft: GalleryReviewDraft, command: CandidateReviewSaveCommand, ids: MutableSet<Long>
    ): String? {
        val sid = draft.candidate.sessionId
        val id = draft.candidate.candidateId
        val resolve = saveProvider.get()
        val repository = repositoryProvider.get()
        val saved = resolve.accept(sid, id, command)
        if (saved !is CandidateReviewResult.Accepted) {
            check(couponDao.getAllCoupons().first().map { it.id }.toSet() == ids)
            return (saved as? CandidateReviewResult.Invalid)?.reason ?: "REFUSED"
        }
        check(!saved.alreadyCommitted && ids.add(saved.couponId))
        draft.report.put("saved", true)
        val actual = requireNotNull(repository.getCouponById(saved.couponId))
        val expected = command.coupon
        if (actual.storeName != expected.storeName || actual.description != expected.description ||
            actual.redeemCode != expected.redeemCode || actual.expiryDate != expected.expiryDate ||
            actual.imageUri != expected.imageUri || actual.codeState != (command.codeAbsence?.persistedState ?: Coupon.CodeState.PRESENT) ||
            actual.expiryState != (if (expected.expiryDate == null) Coupon.ExpiryState.UNKNOWN else Coupon.ExpiryState.PRESENT)
        ) return "READBACK_MISMATCH"
        if (evidenceDao.getForCandidate(sid, id).count { it.source == "USER" && it.status == "ACCEPTED" } != 4)
            return "USER_EVIDENCE_MISSING"
        repository.updateCouponPriority(actual.id, true)
        val edited = requireNotNull(repository.getCouponById(actual.id))
        check(edited.isPriority)
        check(resolve.accept(sid, id, command) == saved.copy(alreadyCommitted = true))
        check(repository.getCouponById(actual.id) == edited)
        check(couponDao.getAllCoupons().first().map { it.id }.toSet() == ids)
        draft.report.put("stableReplay", true)
        return null
    }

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
            val failures = mutableListOf<String>()
            cases.keys().asSequence().forEach { label ->
                val before = couponDao.getAllCoupons().first().size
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
                    check(couponDao.getAllCoupons().first().size == before)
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
                    val review = picks.singleOrNull() ?: throw ReviewMismatch("review count " + picks.size)
                    val draft = requireNotNull(review.coupon)
                    val id = review.candidateId
                    val evidence = evidenceDao.getForCandidate(sid, id)
                    val wording = evidence.single { it.fieldType == "EXPIRY_WORDING" && it.status == "OBSERVED" }
                    val printed = requireNotNull(wording.proposedValue)
                    val fields = oracle.getJSONObject("fields")
                    if (digest(printed.toByteArray()) != fields.getString("expiry_info")) throw ReviewMismatch("printed expiry")
                    val window = Regex("""(?i)(\d+)\s+(day|hour)s?\b""").find(printed)!!.groupValues
                    val expiry = Calendar.getInstance().apply {
                        timeInMillis = requireNotNull(session.captureTimestamp)
                        add(if (window[2].equals("day", true)) Calendar.DAY_OF_YEAR else Calendar.HOUR_OF_DAY,
                            window[1].toInt())
                    }.time
                    val expectedCode = if (fields.isNull("redeem_code")) null else fields.getString("redeem_code")
                    fun matchesCode(value: String?) = value?.let { digest(it.toByteArray()) } == expectedCode
                    fun mismatch(coupon: Coupon): String? = when {
                        digest(coupon.storeName.toByteArray()) != fields.getString("store_name") -> "store"
                        digest(coupon.description.toByteArray()) != fields.getString("description") -> "offer"
                        coupon.expiryDate != expiry -> "expiry"
                        !matchesCode(coupon.redeemCode) -> "code"
                        else -> null
                    }

                    // Simulate a reviewer selecting an actual crop reading. Never generate a code.
                    val codeClass = review.reviewFields?.codeClass
                    val confirmed = if (draft.redeemCode.isNullOrBlank() && codeClass is CandidateCodeReviewClass.Disputed) {
                        val choice = codeClass.alternatives.map { it.value }.distinct().singleOrNull(::matchesCode)
                            ?: throw ReviewMismatch("no unique matching code choice")
                        Log.i(TAG, "$label simulated code confirmation")
                        draft.copy(redeemCode = choice)
                    } else draft
                    mismatch(confirmed)?.let { throw ReviewMismatch(it) }
                    check(confirmed.imageUri == review.cropUri)
                    val absence = if (expectedCode != null) null else when (codeClass) {
                        CandidateCodeReviewClass.ConfirmedNoCode -> CandidateReviewCodeAbsence.NO_CODE_NEEDED
                        CandidateCodeReviewClass.HiddenNotVisible -> CandidateReviewCodeAbsence.NOT_VISIBLE
                        CandidateCodeReviewClass.Unreadable -> {
                            val reviewed = InstrumentationRegistry.getArguments().getString("reviewerNotVisibleSha256")
                            if (reviewed != digest(image) || !confirmed.redeemCode.isNullOrBlank() ||
                                evidence.any { it.fieldType == "CODE" &&
                                    (it.status == "ACCEPTED" || !it.proposedValue.isNullOrBlank()) }
                            ) throw ReviewMismatch("unproven code absence")
                            Log.i(TAG, "$label explicit reviewer confirmation of no visible code")
                            CandidateReviewCodeAbsence.NOT_VISIBLE
                        }
                        else -> throw ReviewMismatch("unproven code absence")
                    }
                    val command = CandidateReviewSaveCommand(confirmed, absence)
                    val saved = save.accept(sid, id, command)
                    check(saved is CandidateReviewResult.Accepted && !saved.alreadyCommitted) { "$label save refused" }
                    val readback = requireNotNull(couponDao.getCouponById(saved.couponId))
                    check(mismatch(readback) == null && readback.imageUri == review.cropUri)
                    if (absence != null) check(readback.codeState == absence.persistedState)
                    check(repository.getAllCoupons().first().count { it.id == readback.id } == 1)
                    repository.updateCouponPriority(readback.id, true)
                    check(coordinator.start(request).sessionId == sid)
                    check(save.accept(sid, id, command) == CandidateReviewResult.Accepted(readback.id, true))
                    val replay = requireNotNull(repository.observeCouponById(readback.id).first())
                    check(replay.isPriority)
                    check(mismatch(replay) == null && replay.imageUri == review.cropUri)
                    if (absence != null) check(replay.codeState == absence.persistedState)
                    check(couponDao.getAllCoupons().first().size == before + 1)
                    val settled = requireNotNull(sessionDao.getById(sid))
                    check(settled.status == "COMPLETED" && settled.completedAt != null)
                    check(settled.persistedCouponCount == 1 && settled.reviewCandidateCount == 0)
                    check(sessionDao.observeAuthoritativeActionRequiredSessions().first().none { it.sessionId == sid })
                    Log.i(TAG, "$label exact reviewed save, replay preserved edit")
                } catch (failure: ReviewMismatch) {
                    check(couponDao.getAllCoupons().first().size == before)
                    failures += "$label pre-save: ${failure.message}"
                    Log.e(TAG, failures.last())
                } finally {
                    check(resolver.delete(uri, null, null) == 1)
                }
            }
            check(failures.isEmpty()) { failures.joinToString() }
        } finally {
            modeProvider.set(previousMode)
        }
    }

    private class ReviewMismatch(reason: String) : Exception(reason)

    @Test
    fun measuredGalleryFields() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("galleryProbe") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.filesDir, "gallery-probe")
        val bytes = File(root, "original.png").readBytes()
        val oracle = JSONObject(File(root, "expected.json").readText())
        check(digest(bytes) == oracle.getString("sha256"))
        val bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        val global = CropOcr(context).mlkit(bitmap)
        val proposals = CouponRegionDetector(bitmap).measured(global.lines)
        val session = measuredSession(context, File(root, "original.png"))
        check(session.captureTimestamp == oracle.getLong("capture"))
        val measured = requireNotNull(HybridCandidateAdapter.measure(context, bitmap, session.sessionId, 0))
        val selected = measured.regions.filter { it.boundaryValidated }.single()
        val results = proposals.filter { it.id == selected.candidateId }.map { region ->
            requireNotNull(OwnedCrop.create(bitmap, digest(bytes), region)).use { crop ->
                val result = CouponPipeline(context).analyze(crop)
                HybridCandidateAdapter.project(result, session, region.id, provePrice = {
                    CropOcr(context).confirmedAmount(crop.bitmap, it)
                }) { null }
            }
        }
        val draft = results.filterIsInstance<CandidateCropReadyAnalysis>().single()
        check(draft.storeSupported && digest(draft.info.storeName.toByteArray()) == oracle.getString("store"))
        val suggestion = draft.reviewReadings.single { it.field == "OFFER" && it.visualAmount }
        check(!draft.offerSupported && draft.offerText.isBlank() && draft.info.description.isNullOrBlank())
        check(digest(suggestion.text.toByteArray()) == oracle.getString("offer"))
        check(draft.codeSupported && digest(requireNotNull(draft.code).toByteArray()) == oracle.getString("code"))
        check(draft.expirySupported && draft.info.expiryDate?.time == oracle.getLong("expiry"))
        check(!dryRunEligible(measured, session, draft))
        bitmap.recycle()
    }

    /** No Room, preferences, WorkManager or MediaStore operations. Only test inputs under filesDir. */
    @Test
    fun measuredGalleryFiveWithoutWrites() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("galleryProbe") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
        val root = File(context.filesDir, "hybrid-review")
        val manifest = File(root, "five-reference-digests.json").readBytes()
        check(digest(manifest) == "41be4c3ecb6c940dabf01e3bf080e13bcce96324d81f801be38efe06de0eb0f8")
        val cases = JSONObject(manifest.decodeToString())
        check(cases.length() == 5)
        cases.keys().asSequence().forEach { label ->
            val oracle = cases.getJSONObject(label)
            val bytes = File(root, "$label.png").readBytes()
            check(digest(bytes) == oracle.getString("sha256"))
            val bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            try {
                val session = measuredSession(context, File(root, "$label.png"))
                val layout = requireNotNull(HybridCandidateAdapter.measure(context, bitmap, session.sessionId, 0))
                val expected = oracle.getJSONArray("bounds")
                val regions = CouponRegionDetector(bitmap).measured(CropOcr(context).mlkit(bitmap).lines)
                val ready = layout.regions.filter { it.boundaryValidated }.mapNotNull { selected ->
                    val region = regions.single { it.id == selected.candidateId }
                    requireNotNull(OwnedCrop.create(bitmap, digest(bytes), region)).use { crop ->
                        val projected = HybridCandidateAdapter.project(
                            CouponPipeline(context).analyze(crop), session, region.id, provePrice = {
                                CropOcr(context).confirmedAmount(crop.bitmap, it)
                            }
                        ) { null }
                        if (projected !is CandidateCropReadyAnalysis) return@use null
                        val bounds = listOf(region.bounds.left, region.bounds.top, region.bounds.right, region.bounds.bottom)
                        check(bounds.indices.all { kotlin.math.abs(bounds[it] - expected.getInt(it)) <= 2 }) { "$label bounds" }
                        projected
                    }
                }.single()
                val fields = oracle.getJSONObject("fields")
                check(ready.storeSupported && digest(ready.info.storeName.toByteArray()) == fields.getString("store_name"))
                val offer = if (ready.offerSupported) ready.offerText else {
                    check(ready.offerText.isBlank() && ready.info.description.isNullOrBlank())
                    ready.reviewReadings.single { it.field == "OFFER" && it.visualAmount }.text
                }
                check(digest(offer.toByteArray()) == fields.getString("description"))
                val printed = ready.reviewReadings.single { it.field == "EXPIRY_WORDING" }.text
                check(digest(printed.toByteArray()) == fields.getString("expiry_info"))
                val window = Regex("""(?i)(\d+)\s+(day|hour)s?\b""").find(printed)!!.groupValues
                val expiry = Calendar.getInstance().apply {
                    timeInMillis = requireNotNull(session.captureTimestamp)
                    add(if (window[2].equals("day", true)) Calendar.DAY_OF_YEAR else Calendar.HOUR_OF_DAY, window[1].toInt())
                }.time
                check(ready.expirySupported && ready.info.expiryDate == expiry)
                val hasCode = !fields.isNull("redeem_code")
                if (hasCode) {
                    check(ready.codeSupported && digest(requireNotNull(ready.code).toByteArray()) == fields.getString("redeem_code"))
                } else check(ready.code == null)
                val eligible = dryRunEligible(layout, session, ready)
                Log.i(TAG, "$label verifiedOffer=${ready.offerSupported} regions=" + layout.regions.size + " eligible=$eligible")
                check(eligible == (hasCode && ready.offerSupported && layout.regions.size == 1)) { "$label unexpected decision" }
            } finally {
                bitmap.recycle()
            }
        }
    }

    private fun measuredSession(context: android.content.Context, source: File): CouponProcessingSession {
        val capture = requireNotNull(ImageMetadataExtractor.extractCaptureTimestampEvidence(context, Uri.fromFile(source)))
        check(capture.source == "EXIF_HIGH" && capture.confidence == 1.0)
        return CouponProcessingSession(
            sessionId = UUID.randomUUID().toString(), sourceType = "GALLERY", status = "EXTRACTING",
            captureTimestamp = capture.timestamp.time, timestampSource = capture.source,
            timestampConfidence = capture.confidence
        )
    }

    private fun dryRunEligible(
        layout: CandidateLayoutResolution, session: CouponProcessingSession, draft: CandidateCropReadyAnalysis
    ): Boolean {
        val selected = layout.regions.singleOrNull { it.boundaryValidated } ?: return false
        val bounds = selected.bounds
        val count = CandidateRepeatedSectionCounter.count(draft.spans, bounds.right - bounds.left, bounds.bottom - bounds.top)
        val ownership = CandidateFieldOwnershipPolicy.evaluate(
            draft.spans, listOf(draft.info.storeName, draft.offerText), draft.code, draft.expirySupported
        )
        val validation = CandidateBundleValidationInput(
            mode = CandidatePipelineMode.AUTHORITATIVE_SINGLE,
            regionType = selected.regionType, completeness = selected.completeness,
            boundaryValidated = selected.boundaryValidated, ownershipAmbiguous = selected.ownershipAmbiguous,
            ownershipConfidence = selected.boundaryConfidence,
            configuredOwnershipThreshold = CouponOwnershipConfig.MIN_PROOF_CONFIDENCE.toDouble(),
            repeatedSectionCount = count,
            spatiallyConsistent = count <= 1 && CandidateCropExtractionService.codeReadings(draft.cropOcr).size <= 1 &&
                CandidateExpiryResolutionPolicy.signals(draft.cropOcr).count <= 1 &&
                ownership.primaryFieldsOwned && ownership.codeOwned && ownership.expiryOwned,
            fieldOwnershipConflictReason = draft.fieldConflictReasons.firstOrNull() ?: ownership.reason,
            storeSupportedByCrop = draft.storeSupported, offerSupportedByCrop = draft.offerSupported,
            codeState = if (draft.codeSupported) Coupon.CodeState.PRESENT else Coupon.CodeState.UNKNOWN,
            codeHasSingleCropOwnedOcrEvidence = draft.codeSupported && ownership.codeOwned,
            noCodeStateGroundedInCrop = draft.noCodeGrounded,
            expiryState = if (draft.expirySupported) Coupon.ExpiryState.PRESENT else Coupon.ExpiryState.UNKNOWN,
            expiryGroundedInCrop = draft.expirySupported && ownership.expiryOwned,
            relativeExpiry = draft.relativeExpiry, timestampConfidence = session.timestampConfidence,
            repositoryWouldDowngradeAcceptedField = draft.codeSupported && RedeemCodeSanitizer.sanitizePreserve(draft.code) == null,
            completePeerCandidateCount = layout.regions.count { it.boundaryValidated },
            visualStateRequired = draft.visualStateRequired
        )
        return GalleryAutoSavePolicy.eligible(
            validation, layout.regions.size == 1 && selected.measuredClosure != null && !layout.gemmaAttempted,
            draft.completeMeasuredFields
        )
    }

    @Test
    fun currencyProofRejectsForeignSignsAndDigitPrefixes() {
        val bitmap = Bitmap.createBitmap(200, 104, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 78f }
        val bounds = Rect(0, 0, bitmap.width, bitmap.height)
        try {
            for (symbol in "₹$£€¥7") {
                canvas.drawColor(Color.WHITE)
                canvas.drawText(symbol.toString(), 10f, 86f, paint)
                canvas.drawText("80", 90f, 86f, paint)
                val boxes = requireNotNull(GlyphEvidence.amountInkBoxes(bitmap, bounds, 3))
                val slot = DisputedAmount(
                    1, AmountDisputeKind.CURRENCY_UNPROVEN, bounds, bounds,
                    listOf(CodeDisputeRead("MLKIT", "780"), CodeDisputeRead("TESSERACT", "¥80")),
                    listOf("", "7", "¥", "₹"), "80", emptyList(), boxes.first()
                )
                check((GlyphEvidence.confirmedRupee(bitmap, slot) != null) == (symbol == '₹'))
                check((GlyphEvidence.confirmedRupee(bitmap, slot.copy(currencyGlyphBounds = null)) != null) ==
                    (symbol == '₹'))
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }

    private companion object { const val TAG = "HybridReviewFive" }
}
