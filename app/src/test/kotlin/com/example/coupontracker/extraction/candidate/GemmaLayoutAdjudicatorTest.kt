package com.example.coupontracker.extraction.candidate

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.extraction.model.GemmaVisionCouponModel
import com.example.coupontracker.extraction.model.ModelExtractionResult
import com.example.coupontracker.extraction.model.ModelMode
import com.example.coupontracker.extraction.model.ModelRole
import com.example.coupontracker.extraction.model.ModelSelector
import com.example.coupontracker.llm.gemma.GemmaVisionControl
import com.example.coupontracker.llm.gemma.GemmaVisionGateDecision
import com.example.coupontracker.llm.gemma.GemmaVisionRuntime.VisionRequestOptions
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
class GemmaLayoutAdjudicatorTest {
    @Test
    fun `layout session admission delegates exactly once to active preflight`() = runTest {
        val fixture = fixture("{}")
        coEvery { fixture.control.prepareSessionInference() } returns
            GemmaVisionGateDecision(requested = true, allowed = true)

        val decision = fixture.adjudicator.prepareLayoutSessionInference()

        assertTrue(decision.allowed)
        coVerify(exactly = 1) { fixture.control.prepareSessionInference() }
        coVerify(exactly = 0) { fixture.control.gateForInference() }
    }

    @Test
    fun `layout admission callback is owned by runtime request admission`() = runTest {
        val fixture = fixture(
            """{"v":3,"p":[{"id":"R1","r":true,"c":"COMPLETE","f":false,"m":false,"q":0.8}]}"""
        )
        val source = Bitmap.createBitmap(320, 640, Bitmap.Config.ARGB_8888)
        var callbackCount = 0
        coEvery {
            fixture.model.extractRawFromImage(any(), null, any(), any<VisionRequestOptions>())
        } coAnswers {
            val options = arg<VisionRequestOptions>(3)
            assertEquals(0, callbackCount)
            options.onAdmitted()
            ModelExtractionResult(fixture.response, 5L, false)
        }

        fixture.adjudicator.classifyMeasuredIdsAfterGate(
            LayoutAdjudicationRequest(
                sessionId = "session",
                verificationImage = source,
                proposals = listOf(
                    AdjudicationProposal(
                        proposalId = "R1",
                        candidateId = "candidate",
                        normalizedBounds = NormalizedBounds(0.1, 0.1, 0.9, 0.9),
                        directSources = setOf(RegionProposalSource.VISUAL_SURFACE),
                        edgeCompleteness = CandidateCompleteness.COMPLETE
                    )
                )
            ),
            onInferenceAdmitted = { callbackCount++ }
        )

        assertEquals(1, callbackCount)
        source.recycle()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `measured classification receives isolated source pixels with a separate context map`() = runTest {
        val fixture = fixture(
            """{"v":3,"p":[{"id":"R1","r":true,"c":"COMPLETE","f":false,"m":false}]}"""
        )
        val source = Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.BLUE)
        Canvas(source).drawRect(10f, 20f, 60f, 120f, Paint().apply { color = Color.GREEN })
        val proposal = AdjudicationProposal(
            proposalId = "R1",
            candidateId = "candidate",
            normalizedBounds = NormalizedBounds(0.1, 0.1, 0.6, 0.6),
            directSources = setOf(RegionProposalSource.VISUAL_SURFACE),
            edgeCompleteness = CandidateCompleteness.COMPLETE
        )
        val verificationImage = MeasuredCropVerificationRenderer().render(source, listOf(proposal))
        coEvery {
            fixture.model.extractRawFromImage(any(), null, any(), any<VisionRequestOptions>())
        } coAnswers {
            val image = firstArg<Bitmap>()
            assertTrueIdentity(verificationImage, image)
            assertEquals(512, arg<VisionRequestOptions>(3).maxImageEdge)
            assertEquals(Color.GREEN, image.getPixel(320, 256))
            assertEquals(Color.BLUE, image.getPixel(64, 360))
            assertEquals(Color.BLACK, image.getPixel(170, 256))
            ModelExtractionResult(fixture.response, 7L, false)
        }

        val response = fixture.adjudicator.classifyMeasuredIds(
            LayoutAdjudicationRequest("session", verificationImage, listOf(proposal))
        )

        assertEquals(VisualRole.COUPON, response.adjudication.proposals.single().visualRole)
        assertFalse(verificationImage.isRecycled)
        verificationImage.recycle()
        source.recycle()
    }

    @Test
    fun `rough seed operation uses supplied exact artifact and strict raw parser`() = runTest {
        val fixture = fixture(
            """{"v":2,"s":[[10,20,70,80]]}"""
        )
        val source = Bitmap.createBitmap(1000, 2000, Bitmap.Config.ARGB_8888)
        val artifact = LayoutInferenceArtifact.create(source, 512)
        var receivedBitmap: Bitmap? = null
        var receivedMaxEdge: Int? = null
        coEvery {
            fixture.model.extractRawFromImage(any(), null, any(), any<VisionRequestOptions>())
        } coAnswers {
            receivedBitmap = firstArg()
            assertEquals(
                """JSON only. Use {"v":2,"s":[[null,null,null,null]]} as the shape. Replace the four """ +
                    "nulls with left, top, right, bottom integer percentages of the image (0 to 100). " +
                    "Use up to 8 arrays, one per coupon offer and redemption area. Box rows are arrays, not objects. " +
                    "Use the visible outer edges in reading order. Ignore artwork, chrome and dialog background. " +
                    "Do not box the whole screen. Leave s empty if no coupon is visible.",
                arg<String>(2)
            )
            receivedMaxEdge = arg<VisionRequestOptions>(3).maxImageEdge
            ModelExtractionResult(
                canonicalJson = fixture.response,
                latencyMs = 11L,
                usedFallback = false
            )
        }

        val response = fixture.adjudicator.generateRoughSeeds(
            RoughLayoutSeedRequest("session", artifact)
        )

        assertTrueIdentity(artifact.bitmap, receivedBitmap)
        assertEquals(512, receivedMaxEdge)
        assertEquals(NormalizedBounds(0.1, 0.2, 0.7, 0.8), response.generation.seeds.single().normalizedBounds)
        assertEquals(11L, response.generation.latencyMs)
        artifact.close()
        source.recycle()
    }

    @Test
    fun `rough seed parse failure is propagated unchanged`() = runTest {
        val fixture = fixture("not-json")
        val source = Bitmap.createBitmap(320, 640, Bitmap.Config.ARGB_8888)
        val artifact = LayoutInferenceArtifact.create(source, 512)
        coEvery {
            fixture.model.extractRawFromImage(any(), null, any(), any<VisionRequestOptions>())
        } returns ModelExtractionResult(fixture.response, 9L, false)

        val failure = runCatching {
            fixture.adjudicator.generateRoughSeeds(
                RoughLayoutSeedRequest("session", artifact)
            )
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertTrue(failure is RoughLayoutSeedParseException)
        assertEquals(VisualDiagnosticOutcome.MALFORMED, (failure as RoughLayoutSeedParseException).code)
        artifact.close()
        source.recycle()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `rough request carries current markers through the single model call and strict parser`() = runTest {
        val fixture = fixture("""{"v":2,"s":[[20,30,80,70]]}""")
        val source = Bitmap.createBitmap(400, 800, Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.BLACK)
        Canvas(source).drawRect(80f, 240f, 320f, 560f, Paint().apply { color = Color.WHITE })
        val artifact = fixture.adjudicator.createLayoutInferenceArtifact(source)
        var admitted = 0
        coEvery { fixture.model.extractRawFromImage(any(), null, any(), any<VisionRequestOptions>()) } coAnswers {
            assertTrueIdentity(artifact.bitmap, firstArg())
            val prompt = arg<String>(2)
            assertTrue(prompt.contains("X (top or bottom): 20 80"))
            assertTrue(prompt.contains("Y (left or right): 30 70"))
            val options = arg<VisionRequestOptions>(3)
            assertEquals(384, options.maxImageEdge)
            options.onAdmitted()
            ModelExtractionResult(fixture.response, 5L, false)
        }
        val result = artifact.use {
            fixture.adjudicator.generateRoughSeedsAfterGate(RoughLayoutSeedRequest("session", it)) { admitted++ }
        }
        assertEquals(1, admitted)
        assertEquals(NormalizedBounds(0.2, 0.3, 0.8, 0.7), result.generation.seeds.single().normalizedBounds)
        coVerify(exactly = 1) { fixture.model.extractRawFromImage(any(), null, any(), any<VisionRequestOptions>()) }
        assertTrue(artifact.bitmap.isRecycled)
        assertFalse(source.isRecycled)
        source.recycle()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `unlisted box and cancellation never cause an unframed retry`() = runTest {
        val source = Bitmap.createBitmap(400, 800, Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.BLACK)
        Canvas(source).drawRect(80f, 240f, 320f, 560f, Paint().apply { color = Color.WHITE })
        for (cancel in listOf(false, true)) {
            val fixture = fixture("""{"v":2,"s":[[10,10,90,90]]}""")
            val artifact = fixture.adjudicator.createLayoutInferenceArtifact(source)
            coEvery { fixture.model.extractRawFromImage(any(), null, any(), any<VisionRequestOptions>()) } coAnswers {
                if (cancel) throw kotlinx.coroutines.CancellationException()
                ModelExtractionResult(fixture.response, 5L, false)
            }
            val failure = runCatching {
                artifact.use { fixture.adjudicator.generateRoughSeedsAfterGate(RoughLayoutSeedRequest("s", it)) }
            }.exceptionOrNull()
            if (cancel) assertTrue(failure is kotlinx.coroutines.CancellationException)
            else assertTrue(failure is RoughLayoutSeedParseException)
            coVerify(exactly = 1) { fixture.model.extractRawFromImage(any(), null, any(), any<VisionRequestOptions>()) }
            assertTrue(artifact.bitmap.isRecycled)
            assertFalse(source.isRecycled)
        }
        source.recycle()
    }

    private fun fixture(response: String): Fixture {
        val selector = mockk<ModelSelector>()
        val control = mockk<GemmaVisionControl>()
        val model = mockk<GemmaVisionCouponModel>()
        every { selector.select(ModelRole.LOW_CONFIDENCE_RETRY) } returns model
        every { model.mode } returns ModelMode.VLM_GEMMA
        coEvery { control.requireEnabledForInference() } returns mockk()
        coEvery { model.prepareVisionRuntime("layout", any()) } returns Unit
        return Fixture(GemmaLayoutAdjudicator(selector, control), model, control, response)
    }

    private fun assertTrueIdentity(expected: Bitmap, actual: Bitmap?) {
        if (expected !== actual) throw AssertionError("Expected the exact inference artifact bitmap")
    }

    private data class Fixture(
        val adjudicator: GemmaLayoutAdjudicator,
        val model: GemmaVisionCouponModel,
        val control: GemmaVisionControl,
        val response: String
    )
}
