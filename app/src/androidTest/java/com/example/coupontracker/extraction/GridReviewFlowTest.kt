package com.example.coupontracker.extraction

import android.app.Application
import android.content.ContentValues
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.provider.MediaStore
import androidx.hilt.work.HiltWorkerFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.coupontracker.data.local.CouponDao
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.processing.CandidateSourceArtifactStore
import com.example.coupontracker.data.repository.CouponRepository
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidatePipelineMode
import com.example.coupontracker.domain.processing.CandidatePipelineModeProvider
import com.example.coupontracker.domain.processing.CouponProcessingCoordinator
import com.example.coupontracker.domain.usecase.CandidateCodeReviewClass
import com.example.coupontracker.domain.usecase.FailCandidateSessionDeadlineUseCase
import com.example.coupontracker.domain.usecase.ResolveCandidateReviewUseCase
import com.example.coupontracker.extraction.candidate.GemmaLayoutAdjudicator
import com.example.coupontracker.extraction.candidate.LayoutAdjudication
import com.example.coupontracker.extraction.candidate.LayoutAdjudicationRequest
import com.example.coupontracker.extraction.candidate.PixelBounds
import com.example.coupontracker.extraction.candidate.ProposalAdjudication
import com.example.coupontracker.extraction.candidate.VisualRole
import com.example.coupontracker.llm.gemma.GemmaVisionGateDecision
import com.example.coupontracker.ui.intake.IntakePresentationAdapter
import com.example.coupontracker.ui.viewmodel.CandidateFormStage
import com.example.coupontracker.ui.viewmodel.CouponFormUiState
import com.example.coupontracker.ui.viewmodel.CouponFormViewModel
import com.example.coupontracker.ui.viewmodel.CouponSaveResult
import com.example.coupontracker.util.CouponInputManager
import com.example.coupontracker.worker.CouponVerificationScheduler
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import io.mockk.coEvery
import io.mockk.mockk
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import javax.inject.Inject
import javax.inject.Provider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class GridReviewFlowTest {
    @get:Rule
    val hiltRule = HiltAndroidRule(this)

    @Inject lateinit var modeProvider: CandidatePipelineModeProvider
    @Inject lateinit var couponDao: CouponDao
    @Inject lateinit var hiltWorkerFactory: HiltWorkerFactory

    @Inject lateinit var repository: Provider<CouponRepository>
    @Inject lateinit var inputs: Provider<CouponInputManager>
    @Inject lateinit var verification: Provider<CouponVerificationScheduler>
    @Inject lateinit var reviews: Provider<ResolveCandidateReviewUseCase>
    @Inject lateinit var deadlines: Provider<FailCandidateSessionDeadlineUseCase>
    @Inject lateinit var processing: Provider<CouponProcessingCoordinator>
    @Inject lateinit var artifacts: Provider<CandidateSourceArtifactStore>

    @dagger.hilt.android.testing.BindValue
    @JvmField val vision = mockk<GemmaLayoutAdjudicator>()

    @Test fun reviewedGrid() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("reviewGrid") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(android.os.Build.HARDWARE == "ranchu")
        check(context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
        hiltRule.inject()
        check(couponDao.getAllCoupons().first().isEmpty())
        verifyAmountRefusals(com.example.couponprototype.CropOcr(context))
        val root = File(context.filesDir, "grid-test")
        val image = File(root, "input.png")
        val sha = digest(image.readBytes())
        val report = JSONObject().put("sha", sha).put("simulatedLayout", true)
        val output = File(root, "result.json")
        check(output.createNewFile())
        val baseline = JSONObject(File(root, "phone.json").readText()).getJSONArray("cases").getJSONObject(0)
        check(sha == baseline.getString("sha256") && baseline.getInt("admissions") == 1)
        val regions = baseline.getJSONArray("regions")
        val size = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(image.path, size)
        val expected = (0 until regions.length()).map { index ->
            val region = regions.getJSONObject(index)
            check(region.getBoolean("selected") && region.getBoolean("owned") && region.getBoolean("viable"))
            check(region.getString("complete") == "COMPLETE")
            region.getJSONArray("box").let { PixelBounds(it.getInt(0), it.getInt(1), it.getInt(2), it.getInt(3)) }
        }
        check(expected.size > 1 && expected.distinct().size == expected.size)
        val admissions = java.util.concurrent.atomic.AtomicInteger()
        coEvery { vision.prepareLayoutSessionInference() } returns GemmaVisionGateDecision(true, true, null)
        coEvery { vision.adjudicateAfterGate(any(), any()) } coAnswers {
            val proposals = firstArg<LayoutAdjudicationRequest>().proposals
            check(proposals.size == expected.size && proposals.map { it.normalizedBounds }.toSet() ==
                expected.map { it.normalized(size.outWidth, size.outHeight) }.toSet())
            check(admissions.incrementAndGet() == 1)
            secondArg<suspend () -> Unit>().invoke()
            LayoutAdjudication(proposals.map {
                ProposalAdjudication(it.proposalId, VisualRole.COUPON, CandidateCompleteness.COMPLETE, false, false, null)
            })
        }
        CandidatePipelineInstrumentationSupport.ensureWorkManagerInitialized(context, hiltWorkerFactory)
        val previous = modeProvider.current()
        modeProvider.set(CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY)
        val resolver = context.contentResolver
        val fixtures = mutableListOf<Uri>()
        fun uri(): Uri {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "review-" + UUID.randomUUID() + ".png")
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
            fixtures.add(uri)
            requireNotNull(resolver.openOutputStream(uri)).use { it.write(image.readBytes()) }
            return uri
        }
        try {
            val form = newForm()
            val state = form.open(uri())
            val sid = requireNotNull(state.candidateSessionId)
            val snapshot = processing.get().observe(sid).first()
            check(snapshot.session.sourceContentHash == sha)
            val initial = snapshot.candidates.map { c ->
                val review = IntakePresentationAdapter().candidate(snapshot, c.candidateId)
                val fields = review?.reviewFields
                val readings = snapshot.fieldEvidence.filter { it.candidateId == c.candidateId }.map { field ->
                    JSONObject().put("type", field.fieldType).put("status", field.status)
                        .put("strategy", field.extractionStrategy).put("reason", field.reason)
                        .put("value", field.proposedValue).put("spans", field.ocrSpanIdsJson)
                }
                JSONObject().put("id", c.candidateId).put("status", c.status)
                    .put("reason", c.rejectionReason ?: c.bundleValidationReason)
                    .put("crop", c.cropArtifactUri).put("fields", JSONArray(readings))
                    .put("review", fields != null).put("codeClass", fields?.codeClass?.javaClass?.simpleName)
                    .put("offer", fields?.offer?.prefill).put("suggestion", fields?.offer?.suggestion)
                    .put("alternatives", (fields?.codeClass as? CandidateCodeReviewClass.Disputed)?.let { disputed ->
                        JSONArray(disputed.alternatives.map { it.value })
                    })
                    .put("store", fields?.store?.prefill).put("code", fields?.code?.prefill)
                    .put("box", JSONArray(listOf(c.pixelLeft, c.pixelTop, c.pixelRight, c.pixelBottom)))
            }
            val before = couponDao.getAllCoupons().first()
            report.put("session", sid).put("initial", JSONArray(initial)).put("writes", before.size)
                .put("capture", snapshot.session.captureTimestamp).put("source", snapshot.session.timestampSource)
                .put("mode", snapshot.session.effectiveMode).put("stage", state.candidateStage.name)
                .put("admissions", admissions.get())
            output.writeText(report.toString())
            check(admissions.get() == 1 && state.editableCandidateIds.size == expected.size)
            check(before.isEmpty() && snapshot.session.persistedCouponCount == 0)
            check(snapshot.session.effectiveMode == CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY.name)
            check(snapshot.candidates.size == expected.size && snapshot.candidates.all {
                !it.autoSaveEligible && it.selectedCouponId == null && it.layoutRevision == snapshot.session.layoutRevision
            })
            check(snapshot.candidates.map { requireNotNull(it.cropArtifactUri) }.distinct().size == expected.size)
            // No answer is read before the unsaved snapshot is recorded.
            val answers = JSONArray(File(root, "answers.json").readText())
            check(answers.length() == expected.size)
            val seen = mutableSetOf<String>()
            val saved = mutableListOf<Coupon>()
            val steps = JSONArray()
            report.put("simulatedReview", true).put("steps", steps)
            repeat(expected.size) {
                val draft = form.uiState.value
                val id = requireNotNull(draft.candidateId)
                check(draft.candidateStage == CandidateFormStage.REVIEW && seen.add(id))
                check(draft.selectedCodeAlternative == null && draft.reviewCodeAbsence == null)
                val row = snapshot.candidates.single { it.candidateId == id }
                check(row.cropArtifactUri == draft.persistedImageUri)
                val index = expected.indexOfFirst { b ->
                    b.left == row.pixelLeft && b.top == row.pixelTop && b.right == row.pixelRight && b.bottom == row.pixelBottom
                }
                check(index >= 0)
                val answer = answers.getJSONObject(index)
                val info = requireNotNull(draft.couponInfo)
                val offer = info.description.orEmpty()
                val code = info.redeemCode.orEmpty()
                check(info.storeName == answer.getString("store"))
                check(offer.isEmpty() || offer == answer.getString("offer"))
                check(code.isEmpty() || code == answer.getString("code"))
                if (code.isEmpty()) check(draft.reviewFields?.codeClass is CandidateCodeReviewClass.Disputed)
                val expiry = if (answer.has("days")) {
                    requireNotNull(snapshot.session.captureTimestamp) + answer.getLong("days") * 86_400_000L
                } else null
                check(info.expiryDate?.time == expiry)
                val suggestion = draft.reviewFields?.offer?.suggestion
                check(suggestion == null || suggestion == answer.getString("offer"))
                val description = offer.ifEmpty { requireNotNull(suggestion) }
                val expectedCode = answer.getString("code")
                val choices = (draft.reviewFields?.codeClass as? CandidateCodeReviewClass.Disputed)?.alternatives
                val choice = choices?.minByOrNull { option ->
                    if (option.value.length != expectedCode.length) Int.MAX_VALUE
                    else option.value.indices.count { option.value[it] != expectedCode[it] }
                }?.value
                val confirmedCode = if (choice == null) code else {
                    withContext(Dispatchers.Main) { form.selectReviewCodeAlternative(choice) }
                    val selected = requireNotNull(form.uiState.value.selectedCodeAlternative)
                    check(choice == selected)
                    if (selected == expectedCode) selected else {
                        // Simulate a single-character manual edit after choosing the closest OCR token.
                        val position = selected.indices.single { selected[it] != expectedCode[it] }
                        check(selected[position] in "O0" && expectedCode[position] in "O0")
                        withContext(Dispatchers.Main) { form.selectReviewCodeAlternative(null) }
                        check(form.uiState.value.selectedCodeAlternative == null)
                        selected.replaceRange(position, position + 1, expectedCode[position].toString())
                    }
                }
                check(confirmedCode == expectedCode)
                val step = JSONObject().put("candidate", id).put("index", index)
                    .put("offerTyped", offer.isEmpty() && suggestion == null).put("codeConfirmed", code.isEmpty())
                    .put("offerConfirmed", suggestion != null)
                    .put("codeChip", choice).put("codeEdited", choice != null && choice != confirmedCode)
                steps.put(step)
                output.writeText(report.toString())
                val next = form.submit(description, confirmedCode)
                step.put("next", next.candidateId).put("result", next.saveResult?.name)
                    .put("failure", next.error ?: next.reviewSaveError)
                output.writeText(report.toString())
                check(next.error == null && next.reviewSaveError == null)
                val current = processing.get().observe(sid).first()
                val committed = current.candidates.single { it.candidateId == id }
                val linked = requireNotNull(committed.selectedCouponId)
                check(committed.status == "COMMITTED" && saved.none { it.id == linked })
                val coupon = requireNotNull(repository.get().getCouponById(linked))
                check(coupon.imageUri == row.cropArtifactUri && coupon.storeName == info.storeName)
                check(coupon.redeemCode == confirmedCode && coupon.description == description && coupon.expiryDate?.time == expiry)
                saved.add(coupon)
                check(current.session.persistedCouponCount == saved.size)
                verifyReaders(saved)
                step.put("saved", coupon.record()).put("count", saved.size)
                output.writeText(report.toString())
                if (saved.size == expected.size) {
                    check(next.saveResult == CouponSaveResult.SAVED && current.session.status == "COMPLETED")
                } else {
                    check(next.saveResult == null && next.candidateId !in seen)
                }
            }
            val editor = newForm()
            val original = saved.first()
            withContext(Dispatchers.Main) { editor.loadCouponForEdit(original.id) }
            check(withTimeout(30_000) { editor.uiState.first { it.editingCoupon != null } }.editingCoupon == original)
            val edited = editor.submit(original.description + " (edited)", requireNotNull(original.redeemCode))
            check(edited.saveResult == CouponSaveResult.UPDATED)
            val changed = requireNotNull(edited.savedCoupon)
            check(changed.id == original.id && changed.description == original.description + " (edited)")
            saved[0] = changed
            verifyReaders(saved)
            val replay = newForm().open(uri())
            check(replay.candidateSessionId == sid && replay.saveResult == CouponSaveResult.ALREADY_SAVED)
            check(replay.candidateId == null && replay.couponInfo == null && admissions.get() == 1)
            verifyReaders(saved)
            output.writeText(report.put("afterReplay", saved.size).put("editIntact", true).toString())
        } finally {
            fixtures.forEach { resolver.delete(it, null, null) }
            modeProvider.set(previous)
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

    private suspend fun verifyAmountRefusals(reader: com.example.couponprototype.CropOcr) {
        val image = android.graphics.Bitmap.createBitmap(240, 80, android.graphics.Bitmap.Config.ARGB_8888)
        val bounds = android.graphics.Rect(0, 0, image.width, image.height)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 48f }
        try {
            for ((printed, primary) in listOf("7500" to "7500", "$500" to "500", "₹500" to "590", "500" to "500")) {
                image.eraseColor(android.graphics.Color.WHITE)
                android.graphics.Canvas(image).drawText(printed, 10f, 60f, paint)
                check(reader.reviewAmount(image, bounds, primary) == null)
            }
        } finally {
            image.recycle()
        }
    }

    private suspend fun CouponFormViewModel.submit(offer: String, code: String): CouponFormUiState {
        val state = uiState.value
        val info = requireNotNull(state.couponInfo)
        withContext(Dispatchers.Main) {
            val date = java.text.SimpleDateFormat("MM/dd/yyyy", java.util.Locale.getDefault())
            saveCoupon(info.storeName, offer, code, info.expiryDate?.let { date.parse(date.format(it)) },
                info.category.orEmpty(), state.persistedImageUri)
        }
        return withTimeout(30_000) {
            uiState.first { it.saveResult != null || it.error != null || it.reviewSaveError != null ||
                it.candidateId != state.candidateId }
        }
    }

    private suspend fun verifyReaders(expected: List<Coupon>) {
        val room = couponDao.getAllCoupons().first()
        check(room.size == expected.size && room.containsAll(expected))
        val collection = repository.get().getCouponCollectionSnapshot().first().visible
        expected.forEach { coupon ->
            check(collection.single { it.id == coupon.id } == coupon)
            check(repository.get().observeCouponById(coupon.id).first() == coupon)
        }
    }

    private fun Coupon.record() = JSONObject().put("id", id).put("store", storeName)
        .put("offer", description).put("code", redeemCode ?: JSONObject.NULL)
        .put("expiry", expiryDate?.time ?: JSONObject.NULL)

    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }
}
