package com.example.coupontracker.extraction.candidate

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.extraction.layout.HeuristicCouponLayoutDetector
import com.example.coupontracker.extraction.layout.LayoutDetectionContext
import com.example.coupontracker.extraction.region.CouponRegionizer
import com.example.coupontracker.extraction.region.CouponRegionizerConfig
import com.example.coupontracker.ml.HybridCouponDetector
import com.example.coupontracker.ml.OcrAnchorSegmenter
import com.example.coupontracker.ml.ScreenshotClassifier
import com.example.coupontracker.ocr.OcrEngine
import com.example.coupontracker.ocr.OcrTextSpan
import com.example.coupontracker.ocr.OcrAttempt
import com.example.coupontracker.ocr.BoundedOcrTextReconstructor
import com.example.coupontracker.llm.gemma.GemmaVisionRuntime
import com.example.coupontracker.llm.gemma.GemmaVisionRuntimeState
import com.example.coupontracker.util.MultiEngineOCR
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException

internal fun PixelBounds.isNearFullImage(sourceWidth: Int, sourceHeight: Int): Boolean =
    area.toDouble() / (sourceWidth.toLong() * sourceHeight) >= 0.92

internal fun FusedCandidateRegion.isGemmaOuterAdjudicationEligible(): Boolean =
    regionType != CandidateRegionType.FULL_IMAGE_SENTINEL &&
        regionType != CandidateRegionType.NON_COUPON &&
        surfaceComposition == CouponSurfaceComposition.OUTER_SURFACE &&
        completeness == CandidateCompleteness.COMPLETE &&
        boundaryOrigins.isNotEmpty()

internal fun FusedCandidateRegion.isSafeMeasuredGemmaSearchWindow(
    sourceWidth: Int,
    sourceHeight: Int
): Boolean = regionType in setOf(CandidateRegionType.CARD, CandidateRegionType.MODAL) &&
    surfaceComposition != CouponSurfaceComposition.MIXED &&
    boundaryOrigins.isNotEmpty() &&
    !bounds.isNearFullImage(sourceWidth, sourceHeight)

internal fun List<FusedCandidateRegion>.toGemmaAdjudicationProposals(
    sourceWidth: Int,
    sourceHeight: Int
): List<AdjudicationProposal> {
    val outer = filter(FusedCandidateRegion::isGemmaOuterAdjudicationEligible)
    // If fast validation produced no trusted outer surface, Gemma may still
    // classify bounded pixel-measured windows. It never receives OCR-only,
    // near-full-image, or mixed geometry and cannot change their bounds.
    val measured = outer.ifEmpty {
        filter { it.isSafeMeasuredGemmaSearchWindow(sourceWidth, sourceHeight) }
    }.sortedBy { it.candidateId }
        .take(MAX_GEMMA_ADJUDICATION_PROPOSALS)
    val ids = StableAdjudicationProposalIds.fromCandidateIds(
        measured.map { it.candidateId }
    )
    return measured.map { region ->
        AdjudicationProposal(
            proposalId = requireNotNull(ids[region.candidateId]),
            candidateId = region.candidateId,
            normalizedBounds = region.bounds.normalized(sourceWidth, sourceHeight),
            directSources = region.boundaryOrigins,
            edgeCompleteness = region.completeness
        )
    }
}

private const val MAX_GEMMA_ADJUDICATION_PROPOSALS = 12

data class CandidateLayoutResolution(
    val bitmap: Bitmap,
    val globalOcrText: String,
    val globalOcrSpans: List<OcrTextSpan>,
    val ocrEngineIdentity: String,
    val ocrAttempt: OcrAttempt,
    val regions: List<FusedCandidateRegion>,
    val gemmaAttempted: Boolean,
    val gemmaDiagnostic: VisualDiagnostic,
    val diagnostics: List<String>
)

class CandidateLayoutCancellationException(
    val ocrAttempt: OcrAttempt,
    val gemmaDiagnostic: VisualDiagnostic,
    cause: CancellationException
) : CancellationException(cause.message) {
    init { initCause(cause) }
}

internal object CandidateMeasuredRetryPolicy {
    fun shouldRunRefined(regions: List<FusedCandidateRegion>): Boolean =
        CandidateLayoutResolutionPolicy.isUnresolved(regions)
}

/**
 * Runs proposal sources independently and fuses only their geometry. No
 * detector in this class produces or authorizes Coupon fields.
 */
@Singleton
class CandidateLayoutProposalEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val ocrEngine: OcrEngine,
    private val gemmaVisionRuntime: GemmaVisionRuntime,
    private val layoutAdjudicator: GemmaLayoutAdjudicator,
    private val annotationRenderer: DefaultProposalAnnotationRenderer
) {
    private val fuser = CandidateSceneGraphFuser()
    private val proposalGenerators: List<RegionProposalGenerator> = listOf(
        HybridDetectorProposalGenerator(),
        VisualSurfaceProposalGenerator(),
        RepeatedLayoutProposalGenerator()
    )

    suspend fun resolve(sessionId: String, sourceUri: String): CandidateLayoutResolution {
        val bitmap = decode(sourceUri)
        val boxedOcr = ocrEngine.recognizeBoxed(bitmap)
        val ocrSpans = boxedOcr.spans
        val ocrText = boxedOcr.text
        val classifier = ScreenshotClassifier().classify(bitmap, ocrText)
        val hybridDetector = HybridCouponDetector(context, ocrEngine)
        val hybridRegions = runCatching {
            hybridDetector.detectCoupons(
                bitmap,
                MultiEngineOCR.OCRResult.Success(ocrText, emptyMap()),
                boundedOcrSpans = ocrSpans
            )
        }.getOrDefault(emptyList())

        val layoutContext = LayoutDetectionContext(
            screenshotType = classifier.type,
            ocrText = ocrText,
            fallbackRegions = hybridRegions.filter {
                it.source != HybridCouponDetector.DetectionSource.FALLBACK
            }
        )
        val heuristic = HeuristicCouponLayoutDetector(
            CouponRegionizer(CouponRegionizerConfig.load(context))
        )
        val heuristicDetection = runCatching {
            heuristic.detectLayout(bitmap, layoutContext)
        }.getOrNull()

        val isolatedFieldCluster = IsolatedFieldClusterProposer().propose(
            sourceWidth = bitmap.width,
            sourceHeight = bitmap.height,
            spans = ocrSpans
        )
        val bundleSeeds = CouponBundleSeedGenerator.generate(
            spans = ocrSpans,
            sourceWidth = bitmap.width,
            sourceHeight = bitmap.height
        )
        val boundedOcrSeeds = OcrAnchorSegmenter(ocrEngine)
            .segmentByBounds(bitmap, ocrSpans)
            .mapNotNull { segment ->
                segment.boundingBox?.let { bounds ->
                    SurfaceSearchSeed(
                        bounds = PixelBounds(bounds.left, bounds.top, bounds.right, bounds.bottom),
                        ocrSpanIds = segment.spanIndexes.mapTo(linkedSetOf()) { "global-$it" }
                    )
                }
            }
        val isolatedSeed = isolatedFieldCluster?.let { proposal ->
            SurfaceSearchSeed(proposal.bounds, proposal.ocrSpanIds)
        }
        val bundleSearchSeeds = bundleSeeds.map { seed ->
            SurfaceSearchSeed(
                bounds = seed.bounds,
                ocrSpanIds = seed.spanIndexes.mapTo(linkedSetOf()) { "global-$it" }
            )
        }
        val proposalContext = ProposalContext(
            sessionId = sessionId,
            bitmap = bitmap,
            globalOcrSpans = ocrSpans,
            hybridRegions = hybridRegions,
            heuristicDetection = heuristicDetection,
            // One bounded pixel-refinement pass runs in VisualSurfaceProposalGenerator.
            ocrOwnershipSeeds = (bundleSearchSeeds + boundedOcrSeeds + listOfNotNull(isolatedSeed))
                .distinctBy { it.bounds }
        )
        val baseProposals = proposalGenerators.flatMap { generator ->
            runCatching { generator.propose(proposalContext) }.getOrDefault(emptyList())
        }
        val composedProposals = CouponSurfaceCompositionPolicy.compose(
            proposals = baseProposals,
            spans = ocrSpans,
            sourceWidth = bitmap.width,
            sourceHeight = bitmap.height,
            bundleSeeds = bundleSeeds
        )
        val fastProposals = composedProposals + PartialSurfaceContinuityPolicy.infer(
            proposals = composedProposals,
            sourceHeight = bitmap.height
        )
        val diagnostics = mutableListOf<String>()
        diagnostics += "fast_proposals=${fastProposals.size}"
        diagnostics += "ocr_bundle_seeds=${bundleSeeds.size}"
        diagnostics += "fast_inputs=" + fastProposals.take(MAX_DIAGNOSTIC_PROPOSALS)
            .joinToString(",") { proposal ->
                "${proposal.source.name}:${proposal.bounds.left}-${proposal.bounds.top}-" +
                    "${proposal.bounds.right}-${proposal.bounds.bottom}:" +
                    "${"%.2f".format(java.util.Locale.US, proposal.confidence)}:" +
                    proposal.boundarySupported
            }
        val fastFused = fuser.fuse(fastProposals)
        val unresolvedIds = CandidateLayoutResolutionPolicy.unresolvedCandidateIds(fastFused)
        diagnostics += "fast_regions=" + fastFused.joinToString(",") { region ->
            "${region.candidateId}:${region.boundaryValidated}:${region.ownershipAmbiguous}:" +
                region.sources.joinToString("+") { it.name }
        }
        diagnostics += "fast_unresolved=${unresolvedIds.joinToString(",")}"

        if (!CandidateMeasuredRetryPolicy.shouldRunRefined(fastFused)) {
            return CandidateLayoutResolution(
                bitmap = bitmap,
                globalOcrText = ocrText,
                globalOcrSpans = ocrSpans,
                ocrEngineIdentity = boxedOcr.engineIdentity,
                ocrAttempt = boxedOcr.attempt,
                regions = fastFused,
                gemmaAttempted = false,
                gemmaDiagnostic = VisualDiagnostic(VisualDiagnosticOutcome.NOT_NEEDED),
                diagnostics = diagnostics
            )
        }

        val refinedRaw = runCatching {
            RefinedVisualSurfaceProposalGenerator().propose(proposalContext)
        }.getOrDefault(emptyList())
        val refinedComposed = CouponSurfaceCompositionPolicy.compose(
            proposals = refinedRaw,
            spans = ocrSpans,
            sourceWidth = bitmap.width,
            sourceHeight = bitmap.height,
            bundleSeeds = bundleSeeds
        )
        diagnostics += "refined_passes=1"
        diagnostics += "refined_proposals=${refinedComposed.size}"
        val fused = fuser.fuse(fastProposals + refinedComposed)
        val refinedUnresolved = CandidateLayoutResolutionPolicy.unresolvedCandidateIds(fused)
        diagnostics += "refined_unresolved=${refinedUnresolved.joinToString(",")}"
        if (refinedUnresolved.isEmpty()) {
            return CandidateLayoutResolution(
                bitmap = bitmap,
                globalOcrText = ocrText,
                globalOcrSpans = ocrSpans,
                ocrEngineIdentity = boxedOcr.engineIdentity,
                ocrAttempt = boxedOcr.attempt,
                regions = fused,
                gemmaAttempted = false,
                gemmaDiagnostic = VisualDiagnostic(VisualDiagnosticOutcome.NOT_NEEDED),
                diagnostics = diagnostics
            )
        }

        if (gemmaVisionRuntime.currentHealth().state ==
            GemmaVisionRuntimeState.INCOMPATIBLE_RUNTIME
        ) {
            diagnostics += "vlm_skipped=incompatible_runtime"
            return CandidateLayoutResolution(
                bitmap = bitmap,
                globalOcrText = ocrText,
                globalOcrSpans = ocrSpans,
                ocrEngineIdentity = boxedOcr.engineIdentity,
                ocrAttempt = boxedOcr.attempt,
                regions = fused.ifEmpty { fullImageSentinel(bitmap) },
                gemmaAttempted = false,
                gemmaDiagnostic = VisualDiagnostic(
                    VisualDiagnosticOutcome.UNAVAILABLE,
                    failureCode = "INCOMPATIBLE_RUNTIME"
                ),
                diagnostics = diagnostics
            )
        }

        val adjudicationProposals = fused.toGemmaAdjudicationProposals(
            bitmap.width,
            bitmap.height
        )
        if (adjudicationProposals.isEmpty()) {
            diagnostics += if (fused.any {
                    it.surfaceComposition == CouponSurfaceComposition.MIXED
                }) {
                "vlm_blocked=mixed_measured_surface"
            } else {
                "vlm_blocked=no_eligible_outer_surface"
            }
            return CandidateLayoutResolution(
                bitmap = bitmap,
                globalOcrText = ocrText,
                globalOcrSpans = ocrSpans,
                ocrEngineIdentity = boxedOcr.engineIdentity,
                ocrAttempt = boxedOcr.attempt,
                regions = fused.ifEmpty { fullImageSentinel(bitmap) },
                gemmaAttempted = false,
                gemmaDiagnostic = VisualDiagnostic(
                    VisualDiagnosticOutcome.POLICY_SKIPPED,
                    failureCode = diagnostics.last()
                ),
                diagnostics = diagnostics
            )
        }

        val annotated = annotationRenderer.render(bitmap, adjudicationProposals)
        val gemmaStartedAt = System.currentTimeMillis()
        var gemmaFailure: Throwable? = null
        val adjudication = try {
            runCatching {
                layoutAdjudicator.adjudicate(
                    LayoutAdjudicationRequest(
                        sessionId = sessionId,
                        annotatedImage = annotated,
                        proposals = adjudicationProposals
                    )
                )
            }.onFailure { error ->
                if (error is CancellationException) {
                    throw CandidateLayoutCancellationException(
                        boxedOcr.attempt,
                        VisualDiagnostic(
                            VisualDiagnosticOutcome.CANCELLED,
                            System.currentTimeMillis() - gemmaStartedAt,
                            failureCode = "VLM_CANCELLED"
                        ),
                        error
                    )
                }
                gemmaFailure = error
                val reason = error.message
                    ?.replace(Regex("[^A-Za-z0-9 _.'-]"), "_")
                    ?.take(160)
                    .orEmpty()
                diagnostics += "vlm_adjudication_failure=${error.javaClass.simpleName}:$reason"
            }.getOrNull()
        } finally {
            if (!annotated.isRecycled) annotated.recycle()
        }
        val adjudicatedRegions = adjudication?.let { result ->
            diagnostics += "vlm_adjudicated=${result.proposals.size}"
            diagnostics += "vlm_latency_ms=${result.latencyMs}"
            diagnostics += result.diagnostics
            ProposalAdjudicationPolicy.apply(fused, adjudicationProposals, result)
        } ?: fused
        val gemmaDiagnostic = when {
            adjudication != null && adjudication.proposals.isNotEmpty() -> VisualDiagnostic(
                VisualDiagnosticOutcome.SUCCESS_WITH_RESULT,
                adjudication.latencyMs
            )
            adjudication != null -> VisualDiagnostic(
                VisualDiagnosticOutcome.SUCCESS_EMPTY,
                adjudication.latencyMs
            )
            gemmaFailure is kotlinx.coroutines.TimeoutCancellationException ||
                gemmaFailure is java.util.concurrent.TimeoutException -> VisualDiagnostic(
                VisualDiagnosticOutcome.TIMEOUT,
                System.currentTimeMillis() - gemmaStartedAt,
                failureCode = "VLM_TIMEOUT"
            )
            gemmaFailure?.message?.contains("disabled", ignoreCase = true) == true -> VisualDiagnostic(
                VisualDiagnosticOutcome.DISABLED,
                System.currentTimeMillis() - gemmaStartedAt,
                failureCode = "VLM_DISABLED"
            )
            gemmaFailure?.message?.let { message ->
                message.contains("not installed", ignoreCase = true) ||
                    message.contains("unavailable", ignoreCase = true) ||
                    message.contains("missing", ignoreCase = true)
            } == true -> VisualDiagnostic(
                VisualDiagnosticOutcome.UNAVAILABLE,
                System.currentTimeMillis() - gemmaStartedAt,
                failureCode = "VLM_MODEL_UNAVAILABLE"
            )
            gemmaFailure is org.json.JSONException ||
                gemmaFailure?.message?.contains("json", ignoreCase = true) == true -> VisualDiagnostic(
                VisualDiagnosticOutcome.MALFORMED,
                System.currentTimeMillis() - gemmaStartedAt,
                failureCode = "VLM_MALFORMED_RESPONSE"
            )
            else -> VisualDiagnostic(
                VisualDiagnosticOutcome.FAILED,
                System.currentTimeMillis() - gemmaStartedAt,
                failureCode = "VLM_INFERENCE_FAILED:${gemmaFailure?.javaClass?.simpleName ?: "Unknown"}"
            )
        }
        return CandidateLayoutResolution(
            bitmap = bitmap,
            globalOcrText = ocrText,
            globalOcrSpans = ocrSpans,
            ocrEngineIdentity = boxedOcr.engineIdentity,
            ocrAttempt = boxedOcr.attempt,
            regions = adjudicatedRegions.ifEmpty { fullImageSentinel(bitmap) },
            gemmaAttempted = true,
            gemmaDiagnostic = gemmaDiagnostic,
            diagnostics = diagnostics
        )
    }

    private suspend fun decode(sourceUri: String): Bitmap = withContext(Dispatchers.IO) {
        context.contentResolver.openInputStream(Uri.parse(sourceUri)).use { input ->
            requireNotNull(input) { "Persisted source image is unavailable" }
            requireNotNull(BitmapFactory.decodeStream(input)) { "Persisted source image cannot be decoded" }
        }
    }

    private fun fullImageSentinel(bitmap: Bitmap): List<FusedCandidateRegion> = listOf(
        FusedCandidateRegion(
            candidateId = "full-image-sentinel",
            bounds = PixelBounds(0, 0, bitmap.width, bitmap.height),
            regionType = CandidateRegionType.FULL_IMAGE_SENTINEL,
            completeness = CandidateCompleteness.OCCLUDED,
            sources = setOf(RegionProposalSource.FULL_IMAGE_FALLBACK),
            boundaryOrigins = emptySet(),
            ocrSpanIds = emptySet(),
            foregroundRank = 0,
            boundaryConfidence = 0.0,
            boundaryValidated = false,
            ownershipAmbiguous = true
        )
    )

    private companion object {
        const val MAX_DIAGNOSTIC_PROPOSALS = 16
    }

}

internal object CandidateLayoutResolutionPolicy {
    fun isUnresolved(regions: List<FusedCandidateRegion>): Boolean =
        unresolvedCandidateIds(regions).isNotEmpty()

    fun unresolvedCandidateIds(regions: List<FusedCandidateRegion>): List<String> {
        if (regions.isEmpty()) return listOf("EMPTY")
        val trusted = regions.filter { region ->
            region.regionType in setOf(CandidateRegionType.CARD, CandidateRegionType.MODAL) &&
                region.surfaceComposition == CouponSurfaceComposition.OUTER_SURFACE &&
                region.completeness == CandidateCompleteness.COMPLETE &&
                region.boundaryValidated &&
                !region.ownershipAmbiguous
        }
        if (trusted.isEmpty()) return listOf("NO_TRUSTED")
        return regions.filter { region ->
            if (region.regionType == CandidateRegionType.FULL_IMAGE_SENTINEL) return@filter true
            val unresolved = region.ownershipAmbiguous || !region.boundaryValidated
            val standalonePartialExclusion =
                region.completeness != CandidateCompleteness.COMPLETE &&
                    trusted.none { owner -> owner.bounds.iou(region.bounds) > 0.0 }
            if (standalonePartialExclusion) return@filter false
            unresolved && trusted.none { enclosing ->
                enclosing.candidateId != region.candidateId &&
                    isSubordinateRegion(enclosing, region)
            }
        }.map { it.candidateId }
    }
}
