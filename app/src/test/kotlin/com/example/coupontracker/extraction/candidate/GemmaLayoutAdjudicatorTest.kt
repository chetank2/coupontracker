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
            // Real surrounding pixels on each side of the measured card.
            assertEquals(Color.BLUE, image.getPixel(200, 256))
            assertTrue((201..207).any { image.getPixel(it, 256) == Color.MAGENTA })
            assertEquals(Color.GREEN, image.getPixel(212, 256))
            assertEquals(Color.BLUE, image.getPixel(440, 256))
            assertEquals(Color.BLUE, image.getPixel(320, 36))
            assertEquals(Color.BLUE, image.getPixel(320, 500))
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
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `source clipping is preserved and multi proposal cells remain tight`() {
        val source = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.BLUE)
        Canvas(source).drawRect(50f, 0f, 150f, 200f, Paint().apply { color = Color.GREEN })
        val card = AdjudicationProposal("R1", "card", NormalizedBounds(0.25, 0.0, 0.75, 1.0),
            setOf(RegionProposalSource.VISUAL_SURFACE), CandidateCompleteness.PARTIAL_TOP)
        val renderer = MeasuredCropVerificationRenderer()
        val single = renderer.render(source, listOf(card))
        val pair = renderer.render(source, listOf(card, card.copy(proposalId = "R2")))
        try {
            assertEquals(Color.GREEN, single.getPixel(320, 33))
            assertEquals(Color.GREEN, single.getPixel(320, 502))
            assertEquals(Color.BLUE, single.getPixel(194, 256))
            assertEquals(Color.GREEN, pair.getPixel(140, 256))
            assertEquals(Color.GREEN, pair.getPixel(500, 256))
        } finally {
            single.recycle()
            pair.recycle()
            source.recycle()
        }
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
