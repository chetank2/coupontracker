package com.example.coupontracker.ui.viewmodel

import io.mockk.coEvery
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.model.FieldTrustSnapshot
import java.util.Date
import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.example.coupontracker.data.local.CouponCandidateBoundaryEvidence
import com.example.coupontracker.data.local.CouponCandidateFieldEvidence
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.repository.CouponRepository
import com.example.coupontracker.domain.processing.CouponProcessingCoordinator
import com.example.coupontracker.domain.processing.CouponProcessingSnapshot
import com.example.coupontracker.domain.processing.SourceType
import com.example.coupontracker.domain.usecase.CandidateCodeReviewClass
import com.example.coupontracker.domain.usecase.CandidateReviewCodeAbsence
import com.example.coupontracker.domain.usecase.CandidateReviewSaveCommand
import com.example.coupontracker.domain.usecase.CandidateReviewResult
import com.example.coupontracker.domain.usecase.FailCandidateSessionDeadlineUseCase
import com.example.coupontracker.domain.usecase.ResolveCandidateReviewUseCase
import com.example.coupontracker.ui.intake.IntakePresentationAdapter
import com.example.coupontracker.util.CouponInputManager
import com.example.coupontracker.worker.CouponVerificationScheduler
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class CouponFormReviewDraftZeroWriteTest {
    private val couponRepository = mockk<CouponRepository>(relaxed = true)
    private val couponInputManager = mockk<CouponInputManager>(relaxed = true)
    private val verificationScheduler = mockk<CouponVerificationScheduler>(relaxed = true)
    private val resolveCandidateReview = mockk<ResolveCandidateReviewUseCase>(relaxed = true)
    private val failDeadline = mockk<FailCandidateSessionDeadlineUseCase>(relaxed = true)
    private val coordinator = mockk<CouponProcessingCoordinator>(relaxed = true)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        every { coordinator.observe(any()) } returns flowOf(reviewRequiredSnapshot())
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `opening editing selecting and leaving a review draft writes nothing`() {
        val viewModel = CouponFormViewModel(
            ApplicationProvider.getApplicationContext<Application>(),
            couponRepository,
            couponInputManager,
            verificationScheduler,
            resolveCandidateReview,
            failDeadline,
            coordinator,
            IntakePresentationAdapter(),
            mockk()
        )
        val store = ViewModelStore()
        ViewModelProvider(store, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = viewModel as T
        })[CouponFormViewModel::class.java]

        viewModel.observeCandidateSession(SESSION, CANDIDATE)
        val opened = viewModel.uiState.value
        assertEquals(CandidateFormStage.REVIEW, opened.candidateStage)
        val review = assertNotNullReview(opened)
        assertTrue(review.codeClass is CandidateCodeReviewClass.Disputed)
        assertNull(opened.selectedCodeAlternative)
        assertNull(opened.reviewCodeAbsence)

        viewModel.selectReviewCodeAlternative(ZF7)
        assertEquals(ZF7, viewModel.uiState.value.selectedCodeAlternative)
        viewModel.selectReviewCodeAlternative(SEVEN_F7)
        viewModel.setReviewCodeAbsence(CandidateReviewCodeAbsence.NOT_VISIBLE)
        viewModel.selectReviewCodeAlternative(null)
        viewModel.setReviewCodeAbsence(null)
        assertEquals(CandidateFormStage.REVIEW, viewModel.uiState.value.candidateStage)
        assertNotNull(viewModel.uiState.value.reviewFields)

        store.clear()

        coVerify(exactly = 0) { couponRepository.saveOrMergeCoupon(any(), any(), any(), any()) }
        coVerify(exactly = 0) { couponRepository.insertCoupon(any()) }
        coVerify(exactly = 0) { couponRepository.updateCoupon(any()) }
        coVerify(exactly = 0) {
            resolveCandidateReview.accept(any(), any(), any<CandidateReviewSaveCommand>())
        }
        coVerify(exactly = 0) { resolveCandidateReview.reject(any(), any()) }
        verify(exactly = 1) { couponInputManager.cleanup() }
    }

    private fun form() = CouponFormViewModel(
        ApplicationProvider.getApplicationContext<Application>(), couponRepository, couponInputManager,
        verificationScheduler, resolveCandidateReview, failDeadline, coordinator, IntakePresentationAdapter(), mockk()
    )

    @Test fun linkedUploadShowsCurrentEditsWithoutNavigationOrDuplicateWrites() {
        val base = reviewRequiredSnapshot()
        val complete = base.copy(
            session = base.session.copy(status = "COMPLETED", persistedCouponCount = 1),
            candidates = listOf(base.candidates.single().copy(status = "AUTO_SAVED", selectedCouponId = 42L))
        )
        val saved = Coupon(
            id = 42, storeName = "Updated name", description = "Updated offer", redeemCode = "EDIT10",
            expiryDate = Date(1_746_714_999_648L), imageUri = "file://crop"
        )
        every { coordinator.observe(SESSION) } returns flowOf(complete)
        coEvery { couponRepository.getCouponById(42L) } returns saved
        val viewModel = form()
        viewModel.observeCandidateSession(SESSION)
        val state = viewModel.uiState.value
        assertTrue(state.isSaved)
        assertNull(state.saveResult)
        assertEquals(saved, state.editingCoupon)
        assertEquals(saved.storeName, state.couponInfo?.storeName)
        assertEquals(saved.description, state.couponInfo?.description)
        assertEquals(saved.expiryDate, state.couponInfo?.expiryDate)
        assertEquals(saved.redeemCode, state.couponInfo?.redeemCode)
        viewModel.saveCoupon(saved.storeName, saved.description, "EDIT10", saved.expiryDate, "", saved.imageUri)
        coVerify(exactly = 0) { couponRepository.updateCoupon(any()) }
        viewModel.saveCoupon("Changed again", saved.description, "EDIT10", saved.expiryDate, "", saved.imageUri)
        coVerify(exactly = 1) { couponRepository.updateCoupon(match {
            it.id == 42L && it.storeName == "Changed again" && it.expiryDate == saved.expiryDate
        }) }
        coVerify(exactly = 0) { couponRepository.saveOrMergeCoupon(any(), any(), any(), any()) }
    }

    @Test fun editUsesPersistedTrustAndVisibleFieldsWhenThereIsNoCode() {
        val original = Coupon(
            id = 37L, storeName = "Shop", description = "Offer", redeemCode = null,
            imageUri = null, codeState = Coupon.CodeState.NO_CODE_NEEDED, extractionSource = Coupon.ExtractionSource.OCR_FAST
        )
        var stored = original.copy(fieldTrustJson = FieldTrustSnapshot.initializeOcrGuess(original))
        coEvery { couponRepository.getCouponById(original.id) } answers { stored }
        coEvery { couponRepository.updateCoupon(any()) } answers {
            val update = firstArg<Coupon>()
            stored = update.copy(
                description = update.description.trim(),
                fieldTrustJson = FieldTrustSnapshot.markUserConfirmed(update.fieldTrustJson)
            )
        }

        val viewModel = form()
        viewModel.loadCouponForEdit(original.id)
        viewModel.saveCoupon(original.storeName, "Updated offer ", "", null, "", null)

        val state = viewModel.uiState.value
        assertEquals(CouponSaveResult.UPDATED, state.saveResult)
        assertTrue(FieldTrustSnapshot.hasUserConfirmedTrust(stored.fieldTrustJson))
        assertEquals(stored, state.savedCoupon)
        assertEquals(stored, state.editingCoupon)
        assertEquals("Updated offer", state.couponInfo?.description)
        assertNull(state.couponInfo?.redeemCode)
        assertEquals(Coupon.CodeState.NO_CODE_NEEDED, state.savedCoupon?.codeState)
        coVerify(exactly = 1) { couponRepository.updateCoupon(any()) }
        coVerify(exactly = 0) { couponRepository.saveOrMergeCoupon(any(), any(), any(), any()) }
    }

    @Test fun missingEditReadbackDoesNotPublishSuccessOrRepeatTheWrite() {
        val original = Coupon(id = 38L, storeName = "Shop", description = "Offer", redeemCode = null, imageUri = null)
        coEvery { couponRepository.getCouponById(original.id) } returnsMany listOf(original, null)
        val viewModel = form()
        viewModel.loadCouponForEdit(original.id)
        viewModel.saveCoupon(original.storeName, "Edited offer", "", null, "", null)

        val state = viewModel.uiState.value
        assertNotNull(state.error)
        assertTrue(!state.isSaving && !state.isSaved)
        assertNull(state.savedCoupon)
        assertNull(state.saveResult)
        coVerify(exactly = 1) { couponRepository.updateCoupon(any()) }
        coVerify(exactly = 0) { couponRepository.saveOrMergeCoupon(any(), any(), any(), any()) }
    }

    @Test fun unsafeBlankRecoveryCannotFallThroughToManualSave() {
        every { coordinator.observe(SESSION) } returns flowOf(reviewRequiredSnapshot().copy(fieldEvidence = emptyList()))
        val viewModel = form()
        viewModel.observeCandidateSession(SESSION)
        assertEquals(CandidateFormStage.REVIEW_REQUIRED, viewModel.uiState.value.candidateStage)
        viewModel.saveCoupon("Store", "Offer", "CODE", null, "", null)
        coVerify(exactly = 0) { couponRepository.updateCoupon(any()) }
        coVerify(exactly = 0) { couponRepository.saveOrMergeCoupon(any(), any(), any(), any()) }
        coVerify(exactly = 0) { resolveCandidateReview.accept(any(), any(), any<CandidateReviewSaveCommand>()) }
    }

    private fun multipleDrafts(): CouponProcessingSnapshot {
        val base = reviewRequiredSnapshot()
        return base.copy(
            candidates = base.candidates + base.candidates.single().copy(candidateId = "second") +
                base.candidates.single().copy(candidateId = "diagnostic", ownershipAmbiguous = true),
            fieldEvidence = base.fieldEvidence + base.fieldEvidence.map {
                it.copy(candidateId = "second", proposedValue = if (it.fieldType == "STORE") "Other" else it.proposedValue)
            },
            boundaryEvidence = base.boundaryEvidence + base.boundaryEvidence.single().copy(candidateId = "second")
        )
    }

    @Test fun multipleDraftsOpenFirstAndOnlySwitchToAnotherEditableId() {
        every { coordinator.observe(SESSION) } returns flowOf(multipleDrafts())
        val viewModel = form()
        viewModel.observeCandidateSession(SESSION)
        assertEquals(CANDIDATE, viewModel.uiState.value.candidateId)
        assertEquals(listOf(CANDIDATE, "second"), viewModel.uiState.value.editableCandidateIds)
        viewModel.reviewCandidate("diagnostic")
        assertEquals(CANDIDATE, viewModel.uiState.value.candidateId)
        viewModel.reviewCandidate("second")
        assertEquals("Other", viewModel.uiState.value.couponInfo?.storeName)
        coVerify(exactly = 0) { couponRepository.saveOrMergeCoupon(any(), any(), any(), any()) }
    }

    @Test fun failedSaveKeepsDraftAndCommittedSaveAdvancesWithoutCarryingChoices() {
        val before = multipleDrafts()
        val committed = before.copy(
            session = before.session.copy(persistedCouponCount = 1),
            candidates = before.candidates.map {
                if (it.candidateId == CANDIDATE) it.copy(status = "COMMITTED", selectedCouponId = 61L) else it
            }
        )
        every { coordinator.observe(SESSION) } returnsMany listOf(flowOf(before), flowOf(committed))
        coEvery { resolveCandidateReview.accept(SESSION, CANDIDATE, any<CandidateReviewSaveCommand>()) } returnsMany
            listOf(CandidateReviewResult.Invalid("Check code"), CandidateReviewResult.Accepted(61L, false))
        val model = form()
        model.observeCandidateSession(SESSION)
        model.selectReviewCodeAlternative(SEVEN_F7)
        model.saveCoupon("Shop", "Offer", SEVEN_F7, null, "", "file://crop")
        assertEquals(CANDIDATE, model.uiState.value.candidateId)
        assertEquals("Check code", model.uiState.value.reviewSaveError)
        assertEquals(SEVEN_F7, model.uiState.value.selectedCodeAlternative)
        model.saveCoupon("Shop", "Offer", SEVEN_F7, null, "", "file://crop")
        model.reviewCandidate(CANDIDATE)
        val next = model.uiState.value
        assertEquals("second", next.candidateId)
        assertEquals("Other", next.couponInfo?.storeName)
        assertTrue(!next.isSaving && !next.isSaved)
        assertNull(next.reviewSaveError)
        assertNull(next.selectedCodeAlternative)
        assertNull(next.saveResult)
        coVerify(exactly = 0) { resolveCandidateReview.accept(SESSION, "second", any<CandidateReviewSaveCommand>()) }
    }

    private fun assertNotNullReview(state: CouponFormUiState) =
        requireNotNull(state.reviewFields) { "review fields missing" }

    private fun reviewRequiredSnapshot(): CouponProcessingSnapshot {
        val candidate = CouponProcessingCandidate(
            sessionId = SESSION,
            candidateId = CANDIDATE,
            status = "REVIEW_REQUIRED",
            regionType = "CARD",
            completeness = "COMPLETE",
            boundaryValidated = true,
            ownershipAmbiguous = false,
            cropArtifactUri = "file://crop",
            pixelLeft = 10,
            pixelTop = 10,
            pixelRight = 90,
            pixelBottom = 90,
            cropPixelLeft = 5,
            cropPixelTop = 5,
            cropPixelRight = 95,
            cropPixelBottom = 95
        )
        return CouponProcessingSnapshot(
            session = CouponProcessingSession(
                sessionId = SESSION,
                sourceUri = "file://source",
                originalSourceUri = "file://original",
                normalizedSourceUri = "file://normalized",
                sourceType = SourceType.GALLERY.name,
                status = "REVIEW_REQUIRED",
                configuredMode = "AUTHORITATIVE_REVIEW_ONLY",
                effectiveMode = "AUTHORITATIVE_REVIEW_ONLY",
                rolloutMode = "AUTHORITATIVE_REVIEW_ONLY",
                sourceWidth = 100,
                sourceHeight = 100,
                sourceContentHash = "hash"
            ),
            candidates = listOf(candidate),
            fieldEvidence = listOf(
                evidence("STORE", "bbnow"),
                evidence("EXPIRY", "1746714999648"),
                evidence("CODE", ZF7, status = "REJECTED", strategy = "OCR_PRIMARY"),
                evidence("CODE", SEVEN_F7, status = "REJECTED", strategy = "OCR_ALTERNATE"),
                evidence("RAW_CROP_OCR", "bbnow BBNOWCRED3")
            ),
            boundaryEvidence = listOf(
                CouponCandidateBoundaryEvidence(
                    evidenceId = "boundary",
                    sessionId = SESSION,
                    candidateId = CANDIDATE,
                    layoutRevision = 0,
                    source = "VISUAL_SURFACE",
                    normalizedLeft = 0.1,
                    normalizedTop = 0.1,
                    normalizedRight = 0.9,
                    normalizedBottom = 0.9,
                    pixelLeft = 10,
                    pixelTop = 10,
                    pixelRight = 90,
                    pixelBottom = 90,
                    confidence = 0.9,
                    status = "ACCEPTED"
                )
            )
        )
    }

    private fun evidence(
        field: String,
        value: String,
        status: String = "ACCEPTED",
        strategy: String = "PARSER"
    ) = CouponCandidateFieldEvidence(
        evidenceId = "$field:$value",
        sessionId = SESSION,
        candidateId = CANDIDATE,
        fieldType = field,
        proposedValue = value,
        source = "OCR",
        confidence = 0.8,
        extractionStrategy = strategy,
        status = status,
        reason = if (status == "REJECTED") "CODE_OCR_AMBIGUOUS_AFTER_ALTERNATE" else null
    )

    private companion object {
        const val SESSION = "session-d002"
        const val CANDIDATE = "m2"
        const val SEVEN_F7 = "BBNOWCRED3-GZGE7F7BAHEXFY"
        const val ZF7 = "BBNOWCRED3-GZGEZF7BAHEXFY"
    }
}
