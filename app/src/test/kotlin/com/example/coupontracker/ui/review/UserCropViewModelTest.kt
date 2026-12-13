package com.example.coupontracker.ui.review

import androidx.lifecycle.SavedStateHandle
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.local.CouponProcessingSessionDao
import com.example.coupontracker.domain.usecase.SubmitUserCropOutcome
import com.example.coupontracker.domain.usecase.SubmitUserCropResult
import com.example.coupontracker.domain.usecase.SubmitUserCropUseCase
import com.example.coupontracker.extraction.candidate.PixelBounds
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
import org.junit.Assert.assertEquals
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
        viewModel.update(CropEdge.BOTTOM, 0f)
        viewModel.submit()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.routeValid)
        assertTrue(originalError?.contains("stale") == true)
        assertTrue(viewModel.uiState.value.error == originalError)
        coVerify(exactly = 0) { submitUserCrop(any(), any(), any(), any()) }
    }

    @Test
    fun `moving bottom to zero clamps bottom and leaves top in place`() = runTest(dispatcher) {
        coEvery { sessionDao.getById(SESSION_ID) } returns session()
        val viewModel = viewModel()
        advanceUntilIdle()
        val before = viewModel.uiState.value

        viewModel.update(CropEdge.BOTTOM, 0f)

        val after = viewModel.uiState.value
        assertEquals(before.copy(bottom = before.top + 0.05f), after)
    }

    @Test
    fun `alternating slider extremes preserve opposing edges and submit bounded pixels`() =
        runTest(dispatcher) {
            coEvery { sessionDao.getById(SESSION_ID) } returns session()
            coEvery { submitUserCrop(any(), any(), any(), any()) } returns
                SubmitUserCropResult("candidate", SubmitUserCropOutcome.CREATED)
            val viewModel = viewModel()
            advanceUntilIdle()

            val extremes = listOf(
                CropEdge.LEFT to 1f,
                CropEdge.RIGHT to 0f,
                CropEdge.TOP to 1f,
                CropEdge.BOTTOM to 0f,
                CropEdge.RIGHT to 1f,
                CropEdge.LEFT to 0f,
                CropEdge.BOTTOM to 1f,
                CropEdge.TOP to 0f,
            )
            for ((edge, value) in extremes) {
                val before = viewModel.uiState.value
                viewModel.update(edge, value)
                val after = viewModel.uiState.value
                val changedEdgeOnly = when (edge) {
                    CropEdge.LEFT -> before.copy(left = after.left)
                    CropEdge.TOP -> before.copy(top = after.top)
                    CropEdge.RIGHT -> before.copy(right = after.right)
                    CropEdge.BOTTOM -> before.copy(bottom = after.bottom)
                }
                assertEquals(changedEdgeOnly, after)
                assertTrue(after.left >= 0f && after.right <= 1f && after.right - after.left >= 0.049999f)
                assertTrue(after.top >= 0f && after.bottom <= 1f && after.bottom - after.top >= 0.049999f)
            }

            viewModel.update(CropEdge.LEFT, 0.25f)
            viewModel.update(CropEdge.TOP, 0.20f)
            viewModel.update(CropEdge.RIGHT, 0.75f)
            viewModel.update(CropEdge.BOTTOM, 0.80f)
            val beforeNonFinite = viewModel.uiState.value
            viewModel.update(CropEdge.LEFT, Float.NaN)
            viewModel.update(CropEdge.TOP, Float.NEGATIVE_INFINITY)
            viewModel.update(CropEdge.RIGHT, Float.POSITIVE_INFINITY)
            assertEquals(beforeNonFinite, viewModel.uiState.value)

            viewModel.submit()
            advanceUntilIdle()

            coVerify(exactly = 1) {
                submitUserCrop(SESSION_ID, REVISION, PixelBounds(25, 20, 75, 80), null)
            }
            assertTrue(viewModel.uiState.value.submitted)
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
