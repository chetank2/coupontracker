package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.extraction.model.SelectedCouponVision
import com.example.coupontracker.model.VisionCapability
import android.util.Log
import android.os.SystemClock
import com.example.coupontracker.extraction.model.ModelExtractionResult
import com.example.coupontracker.llm.gemma.GemmaVisionControl
import com.example.coupontracker.llm.gemma.GemmaVisionGateDecision
import com.example.coupontracker.extraction.model.GemmaVisionCouponModel
import com.example.coupontracker.extraction.model.ModelRole
import com.example.coupontracker.extraction.model.ModelSelector
import com.example.coupontracker.extraction.vision.GemmaVisionPrompts
import com.example.coupontracker.extraction.vision.VisionRuntimePolicy
import com.example.coupontracker.llm.gemma.GemmaVisionRuntime.VisionRequestOptions
import com.example.coupontracker.llm.gemma.GemmaVisionGenerationBudget
import com.example.coupontracker.llm.gemma.GemmaVisionGenerationBudgetPolicy
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Gemma classifies only the supplied, rendered proposal IDs. It never receives
 * authority to create or alter geometry and never returns coupon text.
 */
@Singleton
class GemmaLayoutAdjudicator @Inject constructor(
    private val modelSelector: ModelSelector,
    private val gemmaVisionControl: GemmaVisionControl,
    private val vision: SelectedCouponVision? = null
) : LayoutAdjudicator {
    private val parser = LayoutAdjudicationJsonParser()
    private val roughSeedParser = RoughLayoutSeedJsonParser()
    private val runtimePolicy = VisionRuntimePolicy.default()
    override suspend fun adjudicate(request: LayoutAdjudicationRequest): LayoutAdjudication {
        return classifyMeasuredIds(request).adjudication
    }

    suspend fun prepareLayoutSessionInference(): GemmaVisionGateDecision =
        vision?.selection?.takeIf { it.custom }?.let { vision.gate(it, VisionCapability.LAYOUT) }
            ?: gemmaVisionControl.prepareSessionInference()

    fun createLayoutInferenceArtifact(source: android.graphics.Bitmap): LayoutInferenceArtifact =
        LayoutInferenceArtifact.create(source, runtimePolicy.layoutMaxImageEdge)

    suspend fun classifyMeasuredIds(
        request: LayoutAdjudicationRequest,
        onInferenceAdmitted: suspend () -> Unit = {}
    ): LayoutGemmaResponse.MeasuredClassification {
        val pinned = request.copy(vision = request.vision ?: vision?.selection)
        if (pinned.vision?.custom != true) gemmaVisionControl.requireEnabledForInference()
        return classifyMeasuredIdsAfterGate(pinned, onInferenceAdmitted)
    }

    suspend fun adjudicateAfterGate(
        request: LayoutAdjudicationRequest,
        onInferenceAdmitted: suspend () -> Unit = {}
    ): LayoutAdjudication = classifyMeasuredIdsAfterGate(request, onInferenceAdmitted).adjudication

    suspend fun classifyMeasuredIdsAfterGate(
        request: LayoutAdjudicationRequest,
        onInferenceAdmitted: suspend () -> Unit = {}
    ): LayoutGemmaResponse.MeasuredClassification {
        require(request.proposals.isNotEmpty()) { "Gemma adjudication requires measured proposals" }
        require(request.proposals.size <= MAX_PROPOSALS) {
            "Too many proposals for bounded Gemma adjudication"
        }
        require(request.proposals.none { it.directSources.isEmpty() }) {
            "Gemma adjudication requires direct geometry provenance"
        }
        val choice = request.vision ?: vision?.selection
        check(choice == vision?.selection)
        val custom = choice?.custom == true
        val prompt = GemmaVisionPrompts.layoutAdjudication(
            request.proposals.map { it.proposalId },
            request.offerEvidenceIds
        )
        val result = LayoutInferenceArtifact.create(
            request.verificationImage,
            MeasuredCropVerificationRenderer.MAX_IMAGE_EDGE
        ).use { artifact ->
            val budget = GemmaVisionGenerationBudgetPolicy.measuredClassification(
                request.proposals.size
            )
            if (custom) {
                val start = SystemClock.elapsedRealtime()
                val raw = requireNotNull(vision).infer(
                    requireNotNull(choice), VisionCapability.LAYOUT, artifact.bitmap, prompt,
                    VisionRequestOptions(
                        stage = "layout", maxImageEdge = artifact.maxImageEdge,
                        responseTimeoutMs = runtimePolicy.layoutResponseTimeoutMs,
                        generationBudget = budget, onAdmitted = onInferenceAdmitted
                    )
                )
                ModelExtractionResult(raw, SystemClock.elapsedRealtime() - start, false)
            } else {
                val adapter = modelSelector.select(ModelRole.LOW_CONFIDENCE_RETRY) as? GemmaVisionCouponModel
                    ?: error("Layout adjudication requires the configured Gemma vision adapter")
                adapter.prepareVisionRuntime("layout", budget)
                rawLayoutInference(adapter, artifact, prompt, budget) {
                    check(choice == vision?.selection)
                    onInferenceAdmitted()
                }
            }
        }
        check(choice == vision?.selection)
        val parsed = parser.parse(
            raw = result.canonicalJson,
            expectedProposalIds = request.proposals.mapTo(linkedSetOf()) { it.proposalId }
        )
        val classifications = parsed.proposals.joinToString(",") { proposal ->
            "${proposal.proposalId}:${proposal.visualRole.name}:" +
                (proposal.confidence?.let { "%.2f".format(java.util.Locale.ROOT, it) } ?: "UNREPORTED")
        }
        return LayoutGemmaResponse.MeasuredClassification(
            parsed.copy(
                latencyMs = result.latencyMs,
                diagnostics = listOf(
                    if (custom) "model=LITERT_VISION" else "model=VLM_GEMMA",
                    "contract=layout-adjudication-v3",
                    "classifications=$classifications"
                )
            )
        )
    }

    suspend fun generateRoughSeeds(
        request: RoughLayoutSeedRequest,
        onInferenceAdmitted: suspend () -> Unit = {}
    ): LayoutGemmaResponse.RoughSeeds {
        gemmaVisionControl.requireEnabledForInference()
        return generateRoughSeedsAfterGate(request, onInferenceAdmitted)
    }

    suspend fun generateRoughSeedsAfterGate(
        request: RoughLayoutSeedRequest,
        onInferenceAdmitted: suspend () -> Unit = {}
    ): LayoutGemmaResponse.RoughSeeds {
        val adapter = modelSelector.select(ModelRole.LOW_CONFIDENCE_RETRY)
        val gemmaAdapter = adapter as? GemmaVisionCouponModel
            ?: error("Rough layout seeds require the configured Gemma vision adapter")
        val budget = GemmaVisionGenerationBudgetPolicy.roughLayout(MAX_ROUGH_SEEDS)
        gemmaAdapter.prepareVisionRuntime("layout", budget)
        val result = rawLayoutInference(
            gemmaAdapter,
            request.inferenceArtifact,
            GemmaVisionPrompts.roughLayoutSeeds(MAX_ROUGH_SEEDS),
            budget,
            onInferenceAdmitted
        )
        val parsed = try {
            roughSeedParser.parse(result.canonicalJson)
        } catch (error: IllegalArgumentException) {
            val failure = error as? RoughLayoutSeedParseException
            Log.w(
                TAG,
                "GEMMA_ROUGH_LAYOUT_PARSE_FAILED error=${error.javaClass.simpleName} " +
                    "code=${failure?.code?.name ?: VisualDiagnosticOutcome.MALFORMED.name} " +
                    "envelope=${failure?.envelope?.name ?: RoughLayoutSeedEnvelope.INVALID.name} " +
                    "bytes=${failure?.byteCount ?: result.canonicalJson.toByteArray().size} " +
                    "stage=${failure?.stage?.name ?: RoughLayoutSeedParseStage.SCHEMA.name} " +
                    "reason=${failure?.reason ?: "NONE"}"
            )
            throw error
        }
        return LayoutGemmaResponse.RoughSeeds(
            parsed.copy(
                latencyMs = result.latencyMs,
                diagnostics = parsed.diagnostics + "model=${adapter.mode.name}"
            )
        )
    }

    private suspend fun rawLayoutInference(
        adapter: GemmaVisionCouponModel,
        artifact: LayoutInferenceArtifact,
        prompt: String,
        budget: GemmaVisionGenerationBudget,
        onInferenceAdmitted: suspend () -> Unit
    ) = adapter.extractRawFromImage(
        image = artifact.bitmap,
        ocrText = null,
        prompt = prompt,
        options = VisionRequestOptions(
            stage = "layout",
            maxImageEdge = artifact.maxImageEdge,
            responseTimeoutMs = runtimePolicy.layoutResponseTimeoutMs,
            generationBudget = budget,
            onAdmitted = onInferenceAdmitted
        )
    )

    private companion object {
        const val TAG = "GemmaLayoutAdjudicator"
        const val MAX_PROPOSALS = 12
        const val MAX_ROUGH_SEEDS = 8
    }
}
