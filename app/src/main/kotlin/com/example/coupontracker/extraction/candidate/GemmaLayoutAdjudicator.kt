package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.data.preferences.SecurePreferencesManager
import com.example.coupontracker.extraction.model.GemmaVisionCouponModel
import com.example.coupontracker.extraction.model.ModelRole
import com.example.coupontracker.extraction.model.ModelSelector
import com.example.coupontracker.extraction.vision.GemmaVisionPrompts
import com.example.coupontracker.extraction.vision.VisionRuntimePolicy
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Gemma classifies only the supplied, rendered proposal IDs. It never receives
 * authority to create or alter geometry and never returns coupon text.
 */
@Singleton
class GemmaLayoutAdjudicator @Inject constructor(
    private val modelSelector: ModelSelector,
    private val securePreferencesManager: SecurePreferencesManager
) : LayoutAdjudicator {
    private val parser = LayoutAdjudicationJsonParser()
    private val runtimePolicy = VisionRuntimePolicy.default()
    override suspend fun adjudicate(request: LayoutAdjudicationRequest): LayoutAdjudication {
        require(request.proposals.isNotEmpty()) { "Gemma adjudication requires measured proposals" }
        require(request.proposals.size <= MAX_PROPOSALS) {
            "Too many proposals for bounded Gemma adjudication"
        }
        require(request.proposals.none { it.directSources.isEmpty() }) {
            "Gemma adjudication requires direct geometry provenance"
        }
        check(securePreferencesManager.isGemmaVisionVerifierEnabled()) {
            "Gemma vision verification is disabled"
        }

        val adapter = modelSelector.select(ModelRole.LOW_CONFIDENCE_RETRY)
        val gemmaAdapter = adapter as? GemmaVisionCouponModel
            ?: error("Layout adjudication requires the configured Gemma vision adapter")
        val prompt = GemmaVisionPrompts.layoutAdjudication(
            request.proposals.map { it.proposalId }
        )
        val result = gemmaAdapter.extractLayoutFromImage(
            image = request.annotatedImage,
            prompt = prompt,
            ocrText = null,
            policy = runtimePolicy
        )
        val parsed = parser.parse(
            raw = result.canonicalJson,
            expectedProposalIds = request.proposals.mapTo(linkedSetOf()) { it.proposalId }
        )
        val classifications = parsed.proposals.joinToString(",") { proposal ->
            "${proposal.proposalId}:${proposal.visualRole.name}:" +
                "${"%.2f".format(java.util.Locale.ROOT, proposal.confidence)}"
        }
        return parsed.copy(
            latencyMs = result.latencyMs,
            diagnostics = listOf(
                "model=${adapter.mode.name}",
                "contract=layout-adjudication-v1",
                "classifications=$classifications"
            )
        )
    }

    private companion object {
        const val MAX_PROPOSALS = 12
    }
}
