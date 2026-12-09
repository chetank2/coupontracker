package com.example.coupontracker.ui.review

import androidx.lifecycle.SavedStateHandle
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.domain.usecase.SubmitUserCropOutcome
import com.example.coupontracker.domain.usecase.SubmitUserCropResult
import com.example.coupontracker.domain.usecase.SubmitUserCropUseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UserCropViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val sessionDao = mockk<CouponProcessingSessionDao>()
    private val submitUserCrop = mockk<SubmitUserCropUseCase>()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `stale route error survives crop updates and blocks submission`() = runTest(dispatcher) {
        coEvery { sessionDao.getById(SESSION_ID) } returns session(layoutRevision = 8)
        val viewModel = viewModel(expectedRevision = 7)
        advanceUntilIdle()

        val originalError = viewModel.uiState.value.error
        viewModel.update(0.1f, 0.1f, 0.8f, 0.8f)
        viewModel.submit()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.routeValid)
        assertTrue(originalError?.contains("stale") == true)
        assertTrue(viewModel.uiState.value.error == originalError)
        coVerify(exactly = 0) { submitUserCrop(any(), any(), any(), any()) }
    }

    @Test
    fun `only created and existing outcomes navigate`() = runTest(dispatcher) {
        listOf(SubmitUserCropOutcome.CREATED, SubmitUserCropOutcome.EXISTING).forEach { outcome ->
            coEvery { sessionDao.getById(SESSION_ID) } returns session()
            coEvery { submitUserCrop(any(), any(), any(), any()) } returns
                SubmitUserCropResult("candidate", outcome)
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.submit()
            advanceUntilIdle()

            assertTrue("$outcome should navigate", viewModel.uiState.value.submitted)
        }
    }

    @Test
    fun `typed rejection outcomes remain on crop screen`() = runTest(dispatcher) {
        listOf(
            SubmitUserCropOutcome.INVALID,
            SubmitUserCropOutcome.SUPERSEDED,
            SubmitUserCropOutcome.LEGACY_UNSUPPORTED
        ).forEach { outcome ->
            coEvery { sessionDao.getById(SESSION_ID) } returns session()
            coEvery { submitUserCrop(any(), any(), any(), any()) } returns
                SubmitUserCropResult(null, outcome, "$outcome reason")
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.submit()
            advanceUntilIdle()

            assertFalse("$outcome must not navigate", viewModel.uiState.value.submitted)
            assertTrue(viewModel.uiState.value.error?.contains("$outcome reason") == true)
        }
    }

    private fun viewModel(expectedRevision: Int = REVISION) = UserCropViewModel(
        SavedStateHandle(mapOf("sessionId" to SESSION_ID, "expectedRevision" to expectedRevision)),
        sessionDao,
        submitUserCrop
    )

    private fun session(layoutRevision: Int = REVISION) = CouponProcessingSession(
        sessionId = SESSION_ID,
        sourceUri = "file://legacy",
        originalSourceUri = "file://original",
        normalizedSourceUri = "file://normalized",
        sourceContentHash = "hash",
        sourceType = "GALLERY",
        status = "REVIEW_REQUIRED",
        sourceWidth = 100,
        sourceHeight = 100,
        layoutRevision = layoutRevision
    )

    private companion object {
        const val SESSION_ID = "session"
        const val REVISION = 7
    }
}
