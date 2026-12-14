package com.example.coupontracker.extraction

import android.app.Application
import android.content.ContentValues
import android.net.Uri
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.processing.CandidateSourceArtifactStore
import com.example.coupontracker.data.repository.CouponRepository
import com.example.coupontracker.domain.processing.CouponProcessingCoordinator
import com.example.coupontracker.domain.usecase.CandidateReviewCodeAbsence
import com.example.coupontracker.domain.usecase.FailCandidateSessionDeadlineUseCase
import com.example.coupontracker.domain.usecase.ResolveCandidateReviewUseCase
import com.example.coupontracker.ui.viewmodel.CandidateFormStage
import com.example.coupontracker.ui.viewmodel.CouponFormUiState
import com.example.coupontracker.ui.viewmodel.CouponFormViewModel
import com.example.coupontracker.ui.viewmodel.CouponSaveResult
import com.example.coupontracker.util.CouponInputManager
import com.example.coupontracker.worker.CouponVerificationScheduler
import javax.inject.Provider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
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

    @Inject lateinit var repository: Provider<CouponRepository>
    @Inject lateinit var inputs: Provider<CouponInputManager>
    @Inject lateinit var verification: Provider<CouponVerificationScheduler>
    @Inject lateinit var reviews: Provider<ResolveCandidateReviewUseCase>
    @Inject lateinit var deadlines: Provider<FailCandidateSessionDeadlineUseCase>
    @Inject lateinit var processing: Provider<CouponProcessingCoordinator>
    @Inject lateinit var artifacts: Provider<CandidateSourceArtifactStore>

    /** Opt in only on an empty isolated debug install. No reference value is fed into a field. */
    @Test
    fun fiveRealScreens() = runScreens(edit = false)

    /** Simulated edits go through the actual form only after the unsaved extraction is recorded. */
    @Test
    fun fiveEditableScreens() = runScreens(edit = true)

    private fun runScreens(edit: Boolean) = runBlocking {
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
            val answers = if (edit) JSONArray(File(root, "answers.json").readText()) else null
            if (edit) check(answers?.length() == cases.length())
            var expectedWrites = 0
            for (index in 1..5) {
                val image = File(root, "$index.png").readBytes()
                check(digest(image) == cases.getString(index - 1))
                val before = couponDao.getAllCoupons().first()
                check(before.size == expectedWrites)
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
                    val formVm = if (edit) newForm() else null
                    val sid = if (formVm != null) {
                        requireNotNull(formVm.open(uri).candidateSessionId)
                    } else {
                        val request = CouponProcessingRequest(uri, SourceType.GALLERY, mode, UUID.randomUUID().toString())
                        val result = coordinator.start(request)
                        check(result.effectiveMode == mode)
                        result.sessionId
                    }
                    val (session, candidates) = CandidatePipelineInstrumentationSupport.awaitSettledSession(
                        sid, sessionDao, candidateDao
                    )
                    check(session.sourceContentHash == digest(image))
                    check(session.effectiveMode == mode.name)
                    val after = couponDao.getAllCoupons().first()
                    check(after == before)
                    val writes = after.size - before.size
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
                    report.put("capture", session.captureTimestamp).put("captureSource", session.timestampSource)
                    File(root, "$index.json").writeText(report.toString())
                    if (formVm != null) {
                        val answer = requireNotNull(answers).getJSONObject(index - 1)
                        check(answer.getString("sha256") == digest(image))
                        val output = File(root, "flow-$index.json")
                        val replayUri = values.apply {
                            put(MediaStore.Images.Media.DISPLAY_NAME, "replay-" + UUID.randomUUID() + ".png")
                        }.let { requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, it)) }
                        check(replayUri != uri)
                        try {
                            requireNotNull(resolver.openOutputStream(replayUri)).use { it.write(image) }
                            expectedWrites += exerciseForm(formVm, answer, replayUri, report, output, before)
                        } finally {
                            check(resolver.delete(replayUri, null, null) == 1)
                        }
                    }
                } finally {
                    check(resolver.delete(uri, null, null) == 1)
                }
            }
        } finally {
            modeProvider.set(previousMode)
            models.remove()
        }
    }

    private fun newForm() = CouponFormViewModel(
        InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application,
        repository.get(), inputs.get(), verification.get(), reviews.get(), deadlines.get(),
        processing.get(), IntakePresentationAdapter(), artifacts.get()
    )

    private suspend fun CouponFormViewModel.open(uri: Uri): CouponFormUiState {
        withContext(Dispatchers.Main) { processImageUri(uri) }
        return withTimeout(600_000) { uiState.first { !it.isProcessing && it.candidateStage != CandidateFormStage.PROCESSING_CONTINUES } }
    }

    private suspend fun CouponFormViewModel.submit(offer: String, code: String): Coupon {
        val state = uiState.value
        val info = requireNotNull(state.couponInfo)
        withContext(Dispatchers.Main) {
            if (code.isNotBlank()) setReviewCodeAbsence(null)
            val date = java.text.SimpleDateFormat("MM/dd/yyyy", java.util.Locale.getDefault())
            val shownDate = info.expiryDate?.let { date.parse(date.format(it)) }
            saveCoupon(info.storeName, offer, code, shownDate, info.category.orEmpty(), state.persistedImageUri)
        }
        val result = withTimeout(30_000) {
            uiState.first { it.saveResult != null || it.error != null || it.reviewSaveError != null }
        }
        check(result.saveResult == if (state.editingCoupon == null) CouponSaveResult.SAVED else CouponSaveResult.UPDATED)
        return requireNotNull(result.savedCoupon)
    }

    private suspend fun exerciseForm(
        form: CouponFormViewModel, answer: JSONObject, replayUri: Uri, report: JSONObject, output: File,
        before: List<Coupon>
    ): Int {
        val state = form.uiState.value
        val info = state.couponInfo
        report.put("stage", state.candidateStage.name).put("candidateId", state.candidateId)
            .put("initial", JSONObject().put("store", info?.storeName).put("offer", info?.description)
                .put("suggestion", state.reviewFields?.offer?.suggestion)
                .put("code", info?.redeemCode).put("expiry", info?.expiryDate?.time))
        output.writeText(report.toString())
        if (answer.optBoolean("refuse")) {
            check(state.candidateStage == CandidateFormStage.REVIEW_REQUIRED && info == null && state.candidateId == null)
            val replay = newForm().open(replayUri)
            check(replay.candidateStage == state.candidateStage && replay.couponInfo == null)
            check(couponDao.getAllCoupons().first() == before)
            output.writeText(report.put("refused", true).put("afterReplay", before.size).toString())
            return 0
        }
        check(state.candidateStage == CandidateFormStage.REVIEW && state.candidateId != null)
        requireNotNull(info)
        val offer = info.description.orEmpty().ifBlank { requireNotNull(state.reviewFields?.offer?.suggestion) }
        val code = if (answer.has("code")) answer.getString("code") else info.redeemCode.orEmpty()
        if (answer.optBoolean("noCode")) {
            check(code.isBlank())
            withContext(Dispatchers.Main) { form.setReviewCodeAbsence(CandidateReviewCodeAbsence.NO_CODE_NEEDED) }
        }
        check(couponDao.getAllCoupons().first() == before)
        val saved = form.submit(offer, code)
        check(saved.description == offer && saved.redeemCode.orEmpty() == code && saved.storeName == info.storeName)
        check(saved.expiryDate == info.expiryDate && saved.imageUri == state.persistedImageUri)
        check(before.none { it.id == saved.id })
        verifyReaders(saved, before)
        output.writeText(report.put("saved", saved.record()).put("simulated", true).toString())

        val editor = newForm()
        withContext(Dispatchers.Main) { editor.loadCouponForEdit(saved.id) }
        check(withTimeout(30_000) { editor.uiState.first { it.editingCoupon != null } }.editingCoupon == saved)
        val editedOffer = "$offer (edited)"
        val edited = editor.submit(editedOffer, code)
        check(edited.id == saved.id && edited.description == editedOffer)
        verifyReaders(edited, before)
        output.writeText(report.put("edited", edited.record()).toString())

        val replay = newForm().open(replayUri)
        output.writeText(report.put("replaySession", replay.candidateSessionId)
            .put("replayStage", replay.candidateStage.name).put("replay", replay.editingCoupon?.record()).toString())
        check(replay.candidateSessionId == state.candidateSessionId && replay.editingCoupon == edited)
        verifyReaders(edited, before)
        output.writeText(report.put("afterReplay", before.size + 1).toString())
        return 1
    }

    private suspend fun verifyReaders(expected: Coupon, previous: List<Coupon>) {
        val room = couponDao.getAllCoupons().first()
        check(room.size == previous.size + 1 && room.containsAll(previous) && expected in room)
        check(repository.get().getCouponCollectionSnapshot().first().visible.single { it.id == expected.id } == expected)
        check(repository.get().observeCouponById(expected.id).first() == expected)
    }

    private fun Coupon.record() = JSONObject().put("id", id).put("store", storeName)
        .put("offer", description).put("code", redeemCode ?: JSONObject.NULL)
        .put("expiry", expiryDate?.time ?: JSONObject.NULL).put("codeState", codeState)

    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }
}
