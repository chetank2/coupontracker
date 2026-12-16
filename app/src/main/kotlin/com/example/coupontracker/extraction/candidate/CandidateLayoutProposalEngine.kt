package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.extraction.model.SelectedCouponVision
import com.example.coupontracker.model.VisionCapability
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
import com.example.coupontracker.llm.gemma.GemmaVisionBlockReason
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
        boundaryOrigins.isNotEmpty() &&
        ownershipRejectionReason == null

internal fun List<FusedCandidateRegion>.toGemmaAdjudicationProposals(
    sourceWidth: Int,
    sourceHeight: Int
): List<AdjudicationProposal> {
    // Only complete measured surfaces can be classified. An overlapping
    // modal also needs independent coupon or foreground evidence.
    val measured = filter {
        it.isGemmaOuterAdjudicationEligible() &&
            (it.hasIsolatedBounds(this) || it.visualRoleSupported || it.foregroundRank > 0) &&
            !it.bounds.isNearFullImage(sourceWidth, sourceHeight)
    }
        .sortedWith(compareBy<FusedCandidateRegion> { it.bounds.top }.thenBy { it.bounds.left })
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

internal const val REVIEW_PADDING_PX = 8
private const val MAX_GEMMA_ADJUDICATION_PROPOSALS = 12
private const val OFFER_OCR_MAX_EDGE = 1024

private fun Throwable?.layoutFailureCode(): String = when (this) {
    is LayoutSchemaException -> "VLM_SCHEMA_${reason.name}"
    else -> "VLM_INFERENCE_FAILED:${this?.javaClass?.simpleName ?: "Unknown"}"
}

data class CandidateLayoutResolution(
    val bitmap: Bitmap,
    val globalOcrText: String,
    val globalOcrSpans: List<OcrTextSpan>,
    val ocrEngineIdentity: String,
    val ocrAttempt: OcrAttempt,
    val regions: List<FusedCandidateRegion>,
    val gemmaAttempted: Boolean,
    val gemmaRequested: Boolean = gemmaAttempted,
    val gemmaInferenceStarted: Boolean = gemmaAttempted,
    val gemmaDiagnostic: VisualDiagnostic,
    val diagnostics: List<String>,
    val gridMerchantCaptions: Map<PixelBounds, PixelBounds> = emptyMap(),
    val corroboratedReviewGrid: Boolean = false,
    val mixedReviewGrid: Boolean = false
)

class CandidateLayoutCancellationException(
    val ocrAttempt: OcrAttempt,
    val gemmaDiagnostic: VisualDiagnostic,
    val gemmaRequested: Boolean,
    val gemmaInferenceStarted: Boolean,
    cause: CancellationException
) : CancellationException(cause.message) {
    init { initCause(cause) }
}

internal object CandidateMeasuredRetryPolicy {
    fun shouldRunOriginalResolution(
        fastVisualResult: VisualSurfaceProposalResult,
        regions: List<FusedCandidateRegion>,
        sourceWidth: Int,
        sourceHeight: Int
    ): Boolean = fastVisualResult.usedDownscaledPixels &&
        fastVisualResult.rejections.any { rejection ->
            rejection.reason == SurfaceProposalRejectionReason.COMPOSITE_INTERIOR_SPLIT ||
                (
                    regions.toGemmaAdjudicationProposals(sourceWidth, sourceHeight).isEmpty() &&
                        rejection.reason ==
                        SurfaceProposalRejectionReason.INSUFFICIENT_DIRECT_SIDE_SUPPORT &&
                        rejection.supportedSides.isNotEmpty() &&
                        rejection.supportedSides.size < SurfaceSide.entries.size
                    )
        }
}

private fun List<SurfaceProposalRejection>.toDiagnosticString(): String =
    if (isEmpty()) "none" else joinToString(";") { rejection ->
        val sides = rejection.supportedSides.sortedBy { it.ordinal }.joinToString("+") { it.name }
        val positions = rejection.sidePositions.entries.sortedBy { it.key.ordinal }
            .joinToString("+") { "${it.key.name}=${it.value}" }
        "${rejection.seedKey}:${rejection.reason.name}:${sides.ifEmpty { "NONE" }}:" +
            positions.ifEmpty { "NONE" }
    }

/**
 * Runs proposal sources independently and fuses only their geometry. No
 * detector in this class produces or authorizes Coupon fields.
 */
@Singleton
class CandidateLayoutProposalEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val ocrEngine: OcrEngine,
    private val layoutAdjudicator: GemmaLayoutAdjudicator,
    private val cropVerificationRenderer: MeasuredCropVerificationRenderer,
    private val vision: SelectedCouponVision? = null
) {
    private val fuser = CandidateSceneGraphFuser()
    private val visualSurfaceGenerator = VisualSurfaceProposalGenerator()
    private val proposalGenerators: List<RegionProposalGenerator> = listOf(
        HybridDetectorProposalGenerator(),
        ForegroundSurfaceProposalGenerator(),
        RepeatedLayoutProposalGenerator()
    )

    suspend fun resolve(
        sessionId: String,
        sourceUri: String,
        layoutRevision: Int = 0,
        hybridReview: Boolean = false,
        gemmaOneShot: LayoutGemmaOneShot = DenyLayoutGemmaOneShot,
        allowUnownedRecovery: Boolean = false,
        allowReviewGrid: Boolean = false,
        onGemmaInferenceAdmitted: suspend () -> Unit = {}
    ): CandidateLayoutResolution {
        val bitmap = decode(sourceUri)
        val unowned = if (hybridReview) {
            try {
                HybridCandidateAdapter.measure(context, bitmap, sessionId, layoutRevision)?.also { layout ->
                    if (!allowUnownedRecovery || CandidateSelectionPolicy.decide(layout.regions).any { it.selected }) {
                        return layout
                    }
                }
            } catch (failure: Throwable) {
                bitmap.recycle()
                throw failure
            }
        } else null

        // Keep the first detector's evidence separate. A second measurement must stand
        // on its own, and a failed recovery must retain the original exclusion zones.
        val measured = try {
            resolveMeasured(bitmap, sessionId, layoutRevision, unowned?.regions.orEmpty(),
                unowned?.globalOcrSpans.orEmpty(), allowReviewGrid,
                hybridReview && allowUnownedRecovery && allowReviewGrid && layoutRevision == 0,
                hybridReview && allowUnownedRecovery,
                gemmaOneShot, onGemmaInferenceAdmitted)
        } catch (failure: Throwable) {
            bitmap.recycle()
            throw failure
        }
        if (unowned == null || measured.corroboratedReviewGrid) return measured
        if (measured.gemmaInferenceStarted &&
            measured.gemmaDiagnostic.outcome == VisualDiagnosticOutcome.SUCCESS_WITH_RESULT &&
            CandidateSelectionPolicy.decide(measured.regions).any { it.selected }
        ) return measured

        return unowned.copy(
            gemmaAttempted = measured.gemmaAttempted,
            gemmaRequested = measured.gemmaRequested,
            gemmaInferenceStarted = measured.gemmaInferenceStarted,
            gemmaDiagnostic = measured.gemmaDiagnostic,
            diagnostics = unowned.diagnostics + measured.diagnostics
        )
    }

    private fun matchesUnownedGrid(
        primary: List<FusedCandidateRegion>,
        cells: List<PixelBounds>,
        spans: List<OcrTextSpan>,
        clipped: Set<PixelBounds> = emptySet()
    ): Boolean {
        if (primary.size != cells.size + clipped.size) return false
        val matched = mutableSetOf<PixelBounds>()
        for (prior in primary) {
            if (prior.regionType != CandidateRegionType.CARD || prior.boundaryValidated ||
                !prior.ownershipAmbiguous || prior.ownershipRejectionReason != "MEASURE_ONLY" ||
                prior.completeness != CandidateCompleteness.OCCLUDED ||
                prior.surfaceComposition != CouponSurfaceComposition.UNRESOLVED ||
                !prior.hasIsolatedBounds(primary)) return false
            if (prior.bounds in clipped) {
                if (cells.any { it.intersection(prior.bounds) != null }) return false
                continue
            }
            val cell = cells.singleOrNull { it.intersection(prior.bounds) != null } ?: return false
            if (!matched.add(cell) || !RepeatedGridTopologyPolicy.sameCellGeometry(prior.bounds, cell)) return false
            // OCR indices are local to a pass. Find a single shared span in source coordinates.
            val shared = requireNotNull(cell.intersection(prior.bounds))
            if (spans.none { span ->
                val box = span.boundingBox
                span.text.isNotBlank() && !box.isEmpty && box.left >= shared.left && box.top >= shared.top &&
                    box.right <= shared.right && box.bottom <= shared.bottom
            }) return false
        }
        return true
    }

    private suspend fun generalMeasurements(
        bitmap: Bitmap,
        sessionId: String,
        layoutRevision: Int,
        contentViewport: PixelBounds,
        ocrSpans: List<OcrTextSpan>,
        ocrText: String,
        bundleSeeds: List<CouponBundleSeed>,
        diagnostics: MutableList<String>
    ): List<FusedCandidateRegion> {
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
            spans = ocrSpans,
            evidenceId = { OcrEvidenceId.global(sessionId, layoutRevision, it) }
        )
        val structuralSeeds = StructuralOcrSurfaceSeedGenerator.generate(
            spans = ocrSpans,
            sourceWidth = bitmap.width,
            sourceHeight = bitmap.height,
            evidenceId = { OcrEvidenceId.global(sessionId, layoutRevision, it) }
        )
        val boundedOcrSeeds = OcrAnchorSegmenter(ocrEngine)
            .segmentByBounds(bitmap, ocrSpans)
            .mapNotNull { segment ->
                segment.boundingBox?.let { bounds ->
                    SurfaceSearchSeed(
                        bounds = PixelBounds(bounds.left, bounds.top, bounds.right, bounds.bottom),
                        ocrSpanIds = segment.spanIndexes.mapTo(linkedSetOf()) {
                            OcrEvidenceId.global(sessionId, layoutRevision, it)
                        }
                    )
                }
            }
        val isolatedSeed = isolatedFieldCluster?.let { proposal ->
            SurfaceSearchSeed(proposal.bounds, proposal.ocrSpanIds)
        }
        val bundleSearchSeeds = bundleSeeds.map { seed ->
            SurfaceSearchSeed(
                bounds = seed.bounds,
                ocrSpanIds = seed.spanIndexes.mapTo(linkedSetOf()) {
                    OcrEvidenceId.global(sessionId, layoutRevision, it)
                }
            )
        }
        val proposalContext = ProposalContext(
            sessionId = sessionId,
            layoutRevision = layoutRevision,
            bitmap = bitmap,
            globalOcrSpans = ocrSpans,
            hybridRegions = hybridRegions,
            heuristicDetection = heuristicDetection,
            // One bounded pixel-refinement pass runs in VisualSurfaceProposalGenerator.
            ocrOwnershipSeeds = (structuralSeeds + bundleSearchSeeds + boundedOcrSeeds + listOfNotNull(isolatedSeed))
                .distinctBy { it.bounds },
            contentViewport = contentViewport
        )
        val nonVisualProposals = proposalGenerators.flatMap { generator ->
            runCatching { generator.propose(proposalContext) }.getOrDefault(emptyList())
        }
        val fastVisualResult = runCatching {
            visualSurfaceGenerator.proposeWithDiagnostics(proposalContext)
        }.getOrElse {
            VisualSurfaceProposalResult(
                proposals = emptyList(),
                rejections = listOf(
                    SurfaceProposalRejection(
                        seedKey = "generator",
                        reason = SurfaceProposalRejectionReason.INVALID_ANALYSIS_INPUT
                    )
                ),
                analysisScale = 1.0
            )
        }
        val fastMeasuredProposals = RepeatedRowBoundaryRemeasurer.refine(
            bitmap,
            nonVisualProposals + fastVisualResult.proposals
        )
        val fastComposedProposals = CouponSurfaceCompositionPolicy.compose(
            proposals = fastMeasuredProposals,
            spans = ocrSpans,
            sourceWidth = bitmap.width,
            sourceHeight = bitmap.height,
            contentViewport = contentViewport,
            bundleSeeds = bundleSeeds
        )
        val fastTopology = RepeatedGridTopologyPolicy.apply(
            proposals = fastComposedProposals,
            rejections = fastVisualResult.rejections,
            viewport = contentViewport,
            ocrSpans = ocrSpans
        )
        val fastProposals = RepeatedGridCouponRolePolicy.apply(
            fastTopology.proposals,
            ocrSpans,
            fastTopology.coreBounds
        )
        diagnostics += fastTopology.diagnostics
        diagnostics += "fast_proposals=${fastProposals.size}"
        diagnostics += "ocr_bundle_seeds=${bundleSeeds.size}"
        diagnostics += "content_viewport=${contentViewport.left}-${contentViewport.top}-" +
            "${contentViewport.right}-${contentViewport.bottom}"
        diagnostics += "visual_fast_scale=${"%.4f".format(java.util.Locale.US, fastVisualResult.analysisScale)}"
        diagnostics += "visual_fast_rejections=${fastVisualResult.rejections.toDiagnosticString()}"
        diagnostics += "fast_inputs=" + fastProposals.take(MAX_DIAGNOSTIC_PROPOSALS)
            .joinToString(",") { proposal ->
                "${proposal.source.name}:${proposal.bounds.left}-${proposal.bounds.top}-" +
                    "${proposal.bounds.right}-${proposal.bounds.bottom}:" +
                    "${"%.2f".format(java.util.Locale.US, proposal.confidence)}:" +
                    proposal.boundarySupported
            }
        val fastFused = fuser.fuse(fastProposals)
        diagnostics += "detector_asset_state=${hybridDetector.contourAssetStatus.state.name}"
        diagnostics += "detector_asset_reason=${hybridDetector.contourAssetStatus.reasonCode}"
        diagnostics += "fast_regions=" + fastFused.joinToString(",") { region ->
            "${region.candidateId}:${region.boundaryValidated}:${region.ownershipAmbiguous}:" +
                region.sources.joinToString("+") { it.name }
        }
        diagnostics += "fast_unresolved=" +
            CandidateLayoutResolutionPolicy.unresolvedCandidateIds(fastFused).joinToString(",")

        val runOriginalResolutionRetry = CandidateMeasuredRetryPolicy.shouldRunOriginalResolution(
            fastVisualResult = fastVisualResult,
            regions = fastFused,
            sourceWidth = bitmap.width,
            sourceHeight = bitmap.height
        )
        diagnostics += "visual_original_retry=" + if (runOriginalResolutionRetry) "RUN" else "SKIPPED"
        val baseProposals = if (runOriginalResolutionRetry) {
            val originalResult = RefinedVisualSurfaceProposalGenerator()
                .proposeWithDiagnostics(proposalContext)
            diagnostics += "visual_original_rejections=${originalResult.rejections.toDiagnosticString()}"
            val originalMeasured = RepeatedRowBoundaryRemeasurer.refine(
                bitmap,
                nonVisualProposals + originalResult.proposals
            )
            val originalComposed = CouponSurfaceCompositionPolicy.compose(
                proposals = originalMeasured,
                spans = ocrSpans,
                sourceWidth = bitmap.width,
                sourceHeight = bitmap.height,
                contentViewport = contentViewport,
                bundleSeeds = bundleSeeds
            )
            val originalTopology = RepeatedGridTopologyPolicy.apply(
                proposals = originalComposed,
                rejections = originalResult.rejections,
                viewport = contentViewport,
                ocrSpans = ocrSpans
            )
            diagnostics += originalTopology.diagnostics.map { "original_$it" }
            RepeatedGridCouponRolePolicy.apply(
                originalTopology.proposals,
                ocrSpans,
                originalTopology.coreBounds
            )
        } else {
            fastProposals
        }
        var fused = if (runOriginalResolutionRetry) fuser.fuse(baseProposals) else fastFused
        if (CandidateLayoutResolutionPolicy.isUnresolved(fused) &&
            fused.toGemmaAdjudicationProposals(bitmap.width, bitmap.height).none { proposal ->
                fused.any { region ->
                    region.candidateId == proposal.candidateId && region.visualRoleSupported
                }
            }
        ) {
            val anchors = CouponBundleSeedGenerator.redemptionSearchSeeds(proposalContext)
            if (anchors.isNotEmpty()) {
                val recovery = RefinedVisualSurfaceProposalGenerator().proposeWithDiagnostics(
                    proposalContext.copy(hybridRegions = emptyList(), ocrOwnershipSeeds = anchors)
                )
                val measured = recovery.proposals.filter { proposal ->
                    proposal.boundarySupported && proposal.requiredEnvelope != null &&
                        anchors.any { it.requiredEnvelope == proposal.requiredEnvelope }
                }
                val recovered = fuser.fuse(CouponSurfaceCompositionPolicy.compose(
                    proposals = measured.map { it.copy(visualRoleSupported = true) },
                    spans = ocrSpans,
                    sourceWidth = bitmap.width,
                    sourceHeight = bitmap.height,
                    contentViewport = contentViewport,
                    bundleSeeds = bundleSeeds
                )).filter { it.isGemmaOuterAdjudicationEligible() && it.visualRoleSupported }
                diagnostics += "redemption_anchor_measured=${recovered.size}"
                diagnostics += "redemption_anchor_rejections=${recovery.rejections.toDiagnosticString()}"
                if (recovered.isNotEmpty()) {
                    // An overlapping hypothesis without measured sides is superseded only
                    // when the new enclosure measures the same OCR evidence.
                    val peers = fused.filterNot { prior ->
                        recovered.any { owned ->
                            prior.bounds == owned.bounds ||
                                (prior.completeness == CandidateCompleteness.OCCLUDED &&
                                    prior.boundaryOrigins.isEmpty() &&
                                    prior.bounds.intersection(owned.bounds) != null &&
                                    prior.ocrSpanIds.intersect(owned.ocrSpanIds).isNotEmpty())
                        } || (prior.completeness == CandidateCompleteness.COMPLETE &&
                            prior.ownershipAmbiguous && !prior.visualRoleSupported &&
                            prior.ownershipRejectionReason == null &&
                            recovered.count { prior.bounds.contains(it.bounds, tolerance = 4) } == 1)
                    }
                    fused = invalidatePeerBoundaryOverlap(peers + recovered)
                }
            }
        }
        return fused
    }

    private suspend fun resolveMeasured(
        bitmap: Bitmap,
        sessionId: String,
        layoutRevision: Int,
        primary: List<FusedCandidateRegion>,
        primarySpans: List<OcrTextSpan>,
        allowReviewGrid: Boolean,
        reviewSurfaces: Boolean,
        reviewOnly: Boolean,
        gemmaOneShot: LayoutGemmaOneShot,
        onGemmaInferenceAdmitted: suspend () -> Unit
    ): CandidateLayoutResolution {
        val contentViewport = PixelContentViewportPolicy.derive(bitmap)
        val boxedOcr = ocrEngine.recognizeBoxed(bitmap)
        val ocrSpans = boxedOcr.spans
        val ocrText = boxedOcr.text
        val recovering = primary.isNotEmpty()
        val diagnostics = mutableListOf<String>()
        val bundleSeeds = CouponBundleSeedGenerator.generate(
            spans = ocrSpans,
            sourceWidth = bitmap.width,
            sourceHeight = bitmap.height
        )
        // Only the source pixels and viewport seed this scan. Share its result with
        // the ordinary gutter fallback if the primary cards do not match a grid.
        val measured by lazy {
            val proposalContext = ProposalContext(
                sessionId, layoutRevision, bitmap, ocrSpans, emptyList(), null, contentViewport = contentViewport
            )
            CouponSurfaceCompositionPolicy.compose(
                ClosedSurfaceComponentProposer.propose(proposalContext),
                ocrSpans, bitmap.width, bitmap.height, contentViewport, bundleSeeds
            )
        }
        val topology by lazy { RepeatedGridTopologyPolicy.apply(measured, emptyList(), contentViewport) }
        val gridCells by lazy {
            val core = topology.coreBounds
            // A grid tile can show an offer without a redemption button. Require
            // a measured row and column peer, and still ask Gemma about its role.
            core.filter { cell ->
                core.any { it != cell && it.top < cell.bottom && it.bottom > cell.top } &&
                    core.any { it != cell && it.left < cell.right && it.right > cell.left }
            }
        }
        val gutterTileBounds = mutableSetOf<PixelBounds>()
        var offersChecked = false
        suspend fun collectTileOffers() {
            if (offersChecked) return
            offersChecked = true
            for (cell in gridCells.take(MAX_GEMMA_ADJUDICATION_PROPOSALS)) {
                if (CouponOcrRoleClassifier.hasCandidateOffer(ocrSpans.textInside(cell)) ||
                    hasOfferInMeasuredCrop(bitmap, cell)
                ) {
                    gutterTileBounds += cell
                }
            }
        }

        // Never promote a primary box. A fresh complete grid must account for
        // every exclusion before it can take precedence over the general search.
        val active = if (allowReviewGrid && primary.size in 2..MAX_GEMMA_ADJUDICATION_PROPOSALS) {
            val source = PixelBounds(0, 0, bitmap.width, bitmap.height)
            val prior = primary.map { it.bounds }
            val all = measured.map { it.bounds }
            // Use the detector's intact lines to identify the section. The fresh boxed pass must
            // independently support every pairing and each active crop is read again below.
            MixedReviewGridPolicy.activeCells(prior, all, primarySpans, contentViewport, source, REVIEW_PADDING_PX)
                ?.takeIf {
                    val clipped = prior.filter { MixedReviewGridPolicy.bottomClipped(it, contentViewport, source) }.toSet()
                    matchesUnownedGrid(primary, all, ocrSpans, clipped) &&
                        measured.all { it.regionType == CandidateRegionType.CARD &&
                            it.completeness == CandidateCompleteness.COMPLETE &&
                            it.directMeasurement?.closure == FullSurfaceClosure.FULL_SURFACE }
                }
        } else null
        val grid = if (active == null && primary.size > 1 && primary.size <= MAX_GEMMA_ADJUDICATION_PROPOSALS &&
            gridCells.size == measured.size && matchesUnownedGrid(primary, gridCells, ocrSpans)
        ) {
            collectTileOffers()
            fuser.fuse(topology.proposals).takeIf { regions ->
                gutterTileBounds.size == gridCells.size && regions.size == gridCells.size &&
                    regions.all { it.bounds in gutterTileBounds && it.isGemmaOuterAdjudicationEligible() &&
                        it.regionType == CandidateRegionType.CARD && it.hasIsolatedBounds(regions) }
            }
        } else null
        if (grid != null) diagnostics += "recovery_grid_cells=${grid.size}"
        // Global OCR can join cells or duplicate tokens. Use only a local role check on
        // each measured surface. These temporary spans never enter field evidence.
        val reviewCells = active ?: if (allowReviewGrid && grid != null) gridCells else null
        val gridSpans = reviewCells?.let { reviewGridSpans(bitmap, it, active != null) }
        if (gridSpans != null) {
            val roles = if (active != null) {
                RepeatedGridCouponRolePolicy.corroborateActiveGrid(measured.filter { it.bounds in active })
            } else RepeatedGridCouponRolePolicy.apply(topology.proposals, gridSpans, topology.coreBounds)
            val verified = fuser.fuse(roles)
            if (verified.size == reviewCells.size && verified.map { it.bounds }.toSet() == reviewCells.toSet() &&
                verified.all { it.regionType == CandidateRegionType.CARD && it.compositeGridSupported &&
                    it.visualRoleSupported && it.boundaryValidated && !it.ownershipAmbiguous &&
                    !it.bounds.isNearFullImage(bitmap.width, bitmap.height) } &&
                !CandidateLayoutResolutionPolicy.isUnresolved(verified) &&
                CandidateSelectionPolicy.decide(verified).all { it.selected } &&
                recheckIsolatedClosure(bitmap, contentViewport, verified, verified).size == verified.size
            ) {
                return CandidateLayoutResolution(
                    bitmap, ocrText, ocrSpans, boxedOcr.engineIdentity, boxedOcr.attempt, verified,
                    gemmaAttempted = false,
                    gemmaDiagnostic = VisualDiagnostic(VisualDiagnosticOutcome.NOT_NEEDED),
                    diagnostics = diagnostics,
                    gridMerchantCaptions = GridMerchantCaptionPolicy.locate(gutterTileBounds, ocrSpans, contentViewport),
                    corroboratedReviewGrid = true, mixedReviewGrid = active != null
                )
            }
        }
        var fused = grid ?: generalMeasurements(
            bitmap, sessionId, layoutRevision, contentViewport, ocrSpans, ocrText, bundleSeeds, diagnostics
        )
        fun hasLocalRedemption(region: FusedCandidateRegion): Boolean =
            CouponOcrRoleClassifier.hasOfferWithRedemptionArea(ocrSpans.textInside(region.bounds))
        if (grid == null && CandidateLayoutResolutionPolicy.isUnresolved(fused) &&
            fused.none { it.isGemmaOuterAdjudicationEligible() && hasLocalRedemption(it) }
        ) {
            val core = topology.coreBounds
            collectTileOffers()
            val candidates = fuser.fuse(topology.proposals).filter { candidate ->
                candidate.isGemmaOuterAdjudicationEligible() &&
                    (candidate.bounds in gutterTileBounds || hasLocalRedemption(candidate))
            }
            if (candidates.isNotEmpty()) {
                val additions = candidates.filter { new ->
                    fused.none { prior ->
                        prior.bounds.intersection(new.bounds) != null &&
                            (prior.completeness != CandidateCompleteness.COMPLETE ||
                                prior.ownershipRejectionReason != null &&
                                    (prior.ownershipRejectionReason != PEER_BOUNDARY_OVERLAP || new.bounds !in core) ||
                                prior.boundaryValidated && !prior.ownershipAmbiguous)
                    }
                }
                val peers = fused.filterNot { prior ->
                    prior.ownershipAmbiguous && prior.completeness == CandidateCompleteness.COMPLETE &&
                        additions.any { measured ->
                            val shared = prior.bounds.intersection(measured.bounds) ?: return@any false
                            // The measured grid may replace a conflicting unowned hypothesis
                            // only where both regions cover the same visible offer.
                            if (measured.bounds in core) {
                                prior.ownershipRejectionReason in setOf(null, PEER_BOUNDARY_OVERLAP) &&
                                    CouponOcrRoleClassifier.hasCandidateOffer(ocrSpans.textInside(shared))
                            } else {
                                prior.ownershipRejectionReason == null && !hasLocalRedemption(prior) &&
                                    CouponOcrRoleClassifier.hasOfferWithRedemptionArea(ocrSpans.textInside(shared))
                            }
                        }
                }
                fused = invalidatePeerBoundaryOverlap(peers + additions)
            }
            diagnostics += "gutter_measured=${measured.size};gutter_tile_roles=${gutterTileBounds.size}"
        } else if (grid == null) gutterTileBounds.clear()
        diagnostics += "final_unresolved=" +
            CandidateLayoutResolutionPolicy.unresolvedCandidateIds(fused).joinToString(",")

        if (!recovering && !CandidateLayoutResolutionPolicy.isUnresolved(fused)) {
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

        val corroboratedCouponIds = fused.filter { region ->
            region.bounds in gutterTileBounds || hasLocalRedemption(region)
        }.mapTo(linkedSetOf()) { it.candidateId }
        if (recovering) diagnostics += "recovery_local_roles=${corroboratedCouponIds.size}"
        val measuredProposals = fused.toGemmaAdjudicationProposals(bitmap.width, bitmap.height)
        val corroboratedProposals = measuredProposals.filter { it.candidateId in corroboratedCouponIds }
        val unowned = corroboratedProposals.isEmpty() &&
            fused.none { it.completeness == CandidateCompleteness.COMPLETE &&
                it.boundaryValidated && !it.ownershipAmbiguous } &&
            CandidateSelectionPolicy.decide(fused).none { it.selected }
        // Only a would-skip may try an independent contour. Quarantine one weak card,
        // never a peer, a primary exclusion, a grid or an already owned measurement.
        val prior = fused.filterNot { it.regionType == CandidateRegionType.FULL_IMAGE_SENTINEL }
        val replaceable = prior.singleOrNull()?.takeIf {
            it.regionType == CandidateRegionType.CARD && !it.compositeGridSupported &&
                !it.boundaryValidated && it.ownershipAmbiguous &&
                measuredProposals.singleOrNull()?.candidateId == it.candidateId
        }
        val context = ProposalContext(sessionId, layoutRevision, bitmap, ocrSpans, emptyList(), null,
            contentViewport = contentViewport)
        val eligible = unowned && grid == null && !recovering
        val contour = if (eligible && (prior.isEmpty() || replaceable != null)) {
            ClosedCouponContourProposer.propose(context, replaceable)
        } else null
        val divider = prior.singleOrNull()?.takeIf {
            it.regionType in setOf(CandidateRegionType.CARD, CandidateRegionType.MODAL) &&
                !it.compositeGridSupported && it.ownershipAmbiguous &&
                measuredProposals.singleOrNull()?.candidateId == it.candidateId
        }
        val review = if (eligible && reviewSurfaces && contour == null && (prior.isEmpty() || divider != null)) {
            ReviewCouponSurfaceProposer.propose(context, divider)
        } else null
        val peer = replaceable?.takeIf {
            eligible && reviewSurfaces && contour == null && review == null && fused.size == 1 &&
                it.measuredClosure == null && gutterTileBounds.isEmpty()
        }
        if (reviewSurfaces) {
            fun recordPrior(origin: String, region: FusedCandidateRegion) {
                val b = region.bounds
                diagnostics += "review_prior=$origin,${region.regionType.name},${b.left},${b.top},${b.right},${b.bottom}," +
                    "ambiguous=${region.ownershipAmbiguous},validated=${region.boundaryValidated}," +
                    "rejected=${region.ownershipRejectionReason != null},eligible=${region === peer}," +
                    ClosedCouponContourProposer.anchorFlags(ocrSpans, b)
            }
            primary.singleOrNull()?.let { recordPrior("PRIMARY", it) }
            prior.singleOrNull()?.let { recordPrior("FUSED", it) }
        }
        val separate = peer?.let {
            ClosedCouponContourProposer.proposeBeside(context, it) { reason -> diagnostics += "review_ticket=$reason" }
        }
        val recovered = contour ?: review ?: separate
        if (reviewSurfaces && recovered != null) {
            val b = recovered.bounds
            diagnostics += "review_measured=${b.left},${b.top},${b.right},${b.bottom}"
            diagnostics += "review_anchors=" + ClosedCouponContourProposer.anchorFlags(ocrSpans, b)
        }
        // Only a would-skip Gallery review can replace a single unowned card or sentinel.
        val independent = if (reviewSurfaces && recovered == null && unowned && grid == null &&
            measuredProposals.isEmpty() && prior.isEmpty() && primary.size <= 1 &&
            primary.all { it.regionType == CandidateRegionType.FULL_IMAGE_SENTINEL ||
                it.regionType == CandidateRegionType.CARD && it.ownershipAmbiguous && !it.boundaryValidated }
        ) MeasuredReviewGridProposer.measure(context).takeIf {
            it.size <= MAX_GEMMA_ADJUDICATION_PROPOSALS
        }.orEmpty() else emptyList()
        val adjudicationProposals = if (independent.isNotEmpty()) {
            corroboratedCouponIds += independent.map { it.candidateId }
            independent.toGemmaAdjudicationProposals(bitmap.width, bitmap.height)
        } else if (recovered != null) {
            corroboratedCouponIds += recovered.candidateId
            listOf(recovered).toGemmaAdjudicationProposals(bitmap.width, bitmap.height)
        } else corroboratedProposals.ifEmpty { measuredProposals }
        diagnostics += "vlm_measured=${if (recovered == null && independent.isEmpty()) measuredProposals.size else adjudicationProposals.size}"
        diagnostics += "vlm_corroborated=${if (recovered == null && independent.isEmpty()) corroboratedProposals.size else adjudicationProposals.size}"
        val route = LayoutGemmaRoutePolicy.decide(
            LayoutGemmaRouteInput(
                layoutResolved = false,
                measuredClassificationProposalCount = adjudicationProposals.size,
                fullImageRequestAvailable = true
            )
        )
        // Establish eligibility before preparing the model or spending the layout lease.
        val choice = vision?.selection
        val identity = choice?.identity ?: "GEMMA_VISION"
        val skipReason = when {
            choice?.custom == true && !reviewOnly -> "CUSTOM_VISION_REQUIRES_REVIEW"
            route != LayoutGemmaRoute.CLASSIFY_MEASURED_IDS -> "NO_MEASURED_CANDIDATES"
            recovered == null && independent.isEmpty() && unowned -> "NO_CORROBORATED_MEASURED_ROLE"
            else -> null
        }
        if (skipReason != null) {
            return CandidateLayoutResolution(
                bitmap, ocrText, ocrSpans, boxedOcr.engineIdentity, boxedOcr.attempt,
                regions = fused.ifEmpty { fullImageSentinel(bitmap) },
                gemmaAttempted = false,
                gemmaRequested = false,
                gemmaInferenceStarted = false,
                gemmaDiagnostic = VisualDiagnostic(VisualDiagnosticOutcome.POLICY_SKIPPED, modelIdentity = identity, failureCode = skipReason),
                diagnostics = diagnostics
            )
        }
        val requestKind = LayoutGemmaRequestKind.PROPOSAL_ID_CLASSIFICATION
        diagnostics += "gemma_layout_route=${route.name}"

        val gemmaGate = if (choice?.custom == true) {
            requireNotNull(vision).gate(choice, VisionCapability.LAYOUT)
        } else layoutAdjudicator.prepareLayoutSessionInference()
        if (!gemmaGate.allowed) {
            val reason = requireNotNull(gemmaGate.blockReason)
            diagnostics += "vlm_gate_denied=${reason.name}"
            return CandidateLayoutResolution(
                bitmap = bitmap,
                globalOcrText = ocrText,
                globalOcrSpans = ocrSpans,
                ocrEngineIdentity = boxedOcr.engineIdentity,
                ocrAttempt = boxedOcr.attempt,
                regions = fused.ifEmpty { fullImageSentinel(bitmap) },
                gemmaAttempted = false,
                gemmaRequested = true,
                gemmaInferenceStarted = false,
                gemmaDiagnostic = VisualDiagnostic(
                    outcome = if (reason == GemmaVisionBlockReason.USER_DISABLED) {
                        VisualDiagnosticOutcome.DISABLED
                    } else {
                        VisualDiagnosticOutcome.UNAVAILABLE
                    },
                    modelIdentity = identity,
                    failureCode = if (choice?.custom == true) "VISION_GATE_${reason.name}" else "GEMMA_GATE_${reason.name}",
                    blockReason = reason
                ),
                diagnostics = diagnostics
            )
        }

        if (!gemmaOneShot.reserve(requestKind)) {
            diagnostics += "vlm_blocked=one_shot_unavailable"
            return CandidateLayoutResolution(
                bitmap = bitmap,
                globalOcrText = ocrText,
                globalOcrSpans = ocrSpans,
                ocrEngineIdentity = boxedOcr.engineIdentity,
                ocrAttempt = boxedOcr.attempt,
                regions = fused.ifEmpty { fullImageSentinel(bitmap) },
                gemmaAttempted = false,
                gemmaRequested = true,
                gemmaInferenceStarted = false,
                gemmaDiagnostic = VisualDiagnostic(
                    VisualDiagnosticOutcome.POLICY_SKIPPED,
                    modelIdentity = identity,
                    failureCode = diagnostics.last()
                ),
                diagnostics = diagnostics
            )
        }

        val gemmaStartedAt = System.currentTimeMillis()
        var gemmaInferenceStarted = false
        var gemmaFailure: Throwable? = null
        var gemmaLatencyMs = 0L
        var gemmaProducedResult = false
        var reservationSettled = false
        var independentlyRechecked = false
        var supportedRecoveryIds = emptySet<String>()
        val finalRegions = try {
            runCatching {
                val verificationImage = cropVerificationRenderer.render(bitmap, adjudicationProposals)
                diagnostics += "vlm_crop_verification_inputs=${adjudicationProposals.size}"
                try {
                    val adjudication = layoutAdjudicator.adjudicateAfterGate(
                        LayoutAdjudicationRequest(
                            sessionId = sessionId,
                            verificationImage = verificationImage,
                            vision = choice,
                            proposals = adjudicationProposals,
                            offerEvidenceIds = adjudicationProposals
                                .filter { it.candidateId in corroboratedCouponIds }
                                .mapTo(linkedSetOf()) { it.proposalId }
                        ),
                        onInferenceAdmitted = {
                            gemmaInferenceStarted = true
                            onGemmaInferenceAdmitted()
                        }
                    )
                    gemmaLatencyMs = adjudication.latencyMs
                    gemmaProducedResult = adjudication.proposals.isNotEmpty()
                    diagnostics += "vlm_adjudicated=${adjudication.proposals.size}"
                    diagnostics += "vlm_latency_ms=${adjudication.latencyMs}"
                    diagnostics += adjudication.diagnostics
                    diagnostics += "layout_proposal_decisions=" + adjudication.proposals.joinToString(",") {
                        "${it.proposalId}:${it.completeness.name}:${it.foreground}:${it.modal}"
                    }
                    if (reviewSurfaces) {
                        diagnostics += adjudication.proposals.map { "review_role=${it.visualRole.name}:${it.completeness.name}" }
                    }
                    if (recovered != null) {
                        val decision = adjudication.proposals.singleOrNull()
                        if (!gemmaInferenceStarted || decision == null ||
                            decision.proposalId != adjudicationProposals.single().proposalId ||
                            decision.visualRole != VisualRole.COUPON ||
                            decision.completeness != CandidateCompleteness.COMPLETE
                        ) return@runCatching fused
                        val repeated = when {
                            separate != null -> ClosedCouponContourProposer.proposeBeside(context, requireNotNull(peer))
                            review != null -> ReviewCouponSurfaceProposer.propose(context, divider)
                            else -> ClosedCouponContourProposer.propose(context, replaceable)
                        }
                        if (repeated != recovered) {
                            if (separate != null) diagnostics += "review_ticket=CHANGED"
                            return@runCatching fused
                        }
                        val confirmed = ProposalAdjudicationPolicy.apply(
                            listOf(recovered), adjudicationProposals, adjudication, corroboratedCouponIds
                        )
                        val result = if (separate == null) confirmed else fused + confirmed
                        val selected = CandidateSelectionPolicy.decide(result).singleOrNull { it.selected }
                        return@runCatching if (selected?.candidateId == recovered.candidateId) result else fused
                    }
                    if (independent.isNotEmpty()) {
                        val decisions = adjudication.proposals
                        if (!gemmaInferenceStarted || decisions.size != adjudicationProposals.size ||
                            decisions.map { it.proposalId }.toSet() != adjudicationProposals.map { it.proposalId }.toSet() ||
                            independent != MeasuredReviewGridProposer.measure(context)) return@runCatching fused
                        val confirmed = ProposalAdjudicationPolicy.apply(
                            independent, adjudicationProposals, adjudication, corroboratedCouponIds
                        )
                        val positives = decisions.filter {
                            it.visualRole == VisualRole.COUPON && it.completeness == CandidateCompleteness.COMPLETE
                        }.map { decision -> adjudicationProposals.single { it.proposalId == decision.proposalId }.candidateId }
                        if (positives.isEmpty()) return@runCatching fused
                        independentlyRechecked = true
                        return@runCatching confirmed.map {
                            if (it.candidateId in positives) it
                            else it.copy(boundaryValidated = false, ownershipAmbiguous = true)
                        }
                    }
                    val proposalById = adjudicationProposals.associateBy { it.proposalId }
                    if (recovering) {
                        val positives = adjudication.proposals.filter {
                            it.visualRole == VisualRole.COUPON && it.completeness == CandidateCompleteness.COMPLETE
                        }
                        diagnostics += "recovery_complete_roles=${positives.size}"
                        supportedRecoveryIds = positives.mapNotNullTo(mutableSetOf()) {
                            proposalById[it.proposalId]?.candidateId?.takeIf(corroboratedCouponIds::contains)
                        }
                    }
                    val edgeDisagreements = adjudication.proposals.mapNotNull { decision ->
                        if (decision.visualRole != VisualRole.COUPON || decision.completeness !in setOf(
                                CandidateCompleteness.PARTIAL_TOP, CandidateCompleteness.PARTIAL_BOTTOM
                            )) return@mapNotNull null
                        proposalById[decision.proposalId]?.candidateId
                    }.toSet()
                    val recheckedClosureIds = recheckIsolatedClosure(
                        bitmap, contentViewport, fused,
                        fused.filter { it.candidateId in edgeDisagreements && hasLocalRedemption(it) }
                    )
                    diagnostics += "layout_rechecked_closure_count=${recheckedClosureIds.size}"
                    diagnostics += "post_gemma_refined_passes=1"
                    invalidatePeerBoundaryOverlap(
                        PostAdjudicationMeasuredRefiner.refine(
                            bitmap,
                            ProposalAdjudicationPolicy.apply(
                                fused,
                                adjudicationProposals,
                                adjudication,
                                corroboratedCouponIds = corroboratedCouponIds,
                                recheckedClosureIds = recheckedClosureIds
                            ),
                            contentViewport
                        )
                    )
                } finally {
                    verificationImage.recycle()
                }
            }.onFailure { error ->
                if (error is CancellationException) {
                    gemmaFailure = error
                    gemmaOneShot.settle(
                        requestKind,
                        LayoutGemmaRequestOutcome.CANCELLED,
                        "VLM_CANCELLED"
                    )
                    reservationSettled = true
                    throw CandidateLayoutCancellationException(
                        boxedOcr.attempt,
                        VisualDiagnostic(
                            VisualDiagnosticOutcome.CANCELLED,
                            System.currentTimeMillis() - gemmaStartedAt,
                            modelIdentity = identity,
                            failureCode = "VLM_CANCELLED"
                        ),
                        gemmaRequested = true,
                        gemmaInferenceStarted = gemmaInferenceStarted,
                        error
                    )
                }
                gemmaFailure = error
                diagnostics += "vlm_adjudication_failure=${error.layoutFailureCode()}"
            }.getOrElse { fused }
        } finally {
            if (!reservationSettled && gemmaFailure == null) {
                gemmaOneShot.settle(requestKind, LayoutGemmaRequestOutcome.SUCCEEDED)
            } else if (!reservationSettled) {
                gemmaOneShot.settle(
                    requestKind,
                    LayoutGemmaRequestOutcome.FAILED_SAFE,
                    gemmaFailure.layoutFailureCode()
                )
            }
        }
        val gemmaDiagnostic = when {
            gemmaFailure == null && gemmaProducedResult -> VisualDiagnostic(
                VisualDiagnosticOutcome.SUCCESS_WITH_RESULT,
                gemmaLatencyMs
            )
            gemmaFailure == null -> VisualDiagnostic(
                VisualDiagnosticOutcome.SUCCESS_EMPTY,
                gemmaLatencyMs
            )
            gemmaFailure is kotlinx.coroutines.TimeoutCancellationException ||
                gemmaFailure is java.util.concurrent.TimeoutException -> VisualDiagnostic(
                VisualDiagnosticOutcome.TIMEOUT,
                System.currentTimeMillis() - gemmaStartedAt,
                failureCode = "VLM_TIMEOUT"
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
                failureCode = gemmaFailure.layoutFailureCode()
            )
        }
        val regions = if (recovering && !independentlyRechecked && gemmaDiagnostic.outcome == VisualDiagnosticOutcome.SUCCESS_WITH_RESULT) {
            val selectable = CandidateSelectionPolicy.decide(finalRegions).filter { it.selected }
                .mapTo(mutableSetOf()) { it.candidateId }
            val closed = recheckIsolatedClosure(
                bitmap, contentViewport, finalRegions,
                finalRegions.filter {
                    it.candidateId in supportedRecoveryIds && it.candidateId in selectable &&
                        it.ownershipRejectionReason == null && !it.bounds.isNearFullImage(bitmap.width, bitmap.height)
                }
            )
            diagnostics += "recovery_supported=${supportedRecoveryIds.size}"
            diagnostics += "recovery_closed=${closed.size}"
            // Keep peers for exclusion, but never let a secondary detector-only row
            // become selectable just because a different row received corroboration.
            finalRegions.map { region ->
                if (region.candidateId in closed) region
                else region.copy(boundaryValidated = false, ownershipAmbiguous = true)
            }
        } else finalRegions
        return CandidateLayoutResolution(
            bitmap = bitmap,
            globalOcrText = ocrText,
            globalOcrSpans = ocrSpans,
            ocrEngineIdentity = boxedOcr.engineIdentity,
            ocrAttempt = boxedOcr.attempt,
            regions = regions.ifEmpty { fullImageSentinel(bitmap) },
            gemmaAttempted = gemmaInferenceStarted,
            gemmaRequested = true,
            gemmaInferenceStarted = gemmaInferenceStarted,
            gemmaDiagnostic = gemmaDiagnostic.copy(modelIdentity = identity),
            diagnostics = diagnostics,
            gridMerchantCaptions = GridMerchantCaptionPolicy.locate(
                gutterTileBounds, ocrSpans, contentViewport
            )
        )
    }

    private fun recheckIsolatedClosure(
        bitmap: Bitmap,
        viewport: PixelBounds,
        regions: List<FusedCandidateRegion>,
        disagreements: List<FusedCandidateRegion>
    ): Set<String> {
        val targets = disagreements.filter { region ->
            region.isGemmaOuterAdjudicationEligible() && region.hasIsolatedBounds(regions) &&
                region.bounds.top > viewport.top && region.bounds.bottom < viewport.bottom
        }
        if (targets.isEmpty()) return emptySet()
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val source = PixelBounds(0, 0, width, height)
        return targets.filter { region ->
            val closed = FullSurfaceClosurePolicy.classify(pixels, width, height, region.bounds, viewport) ==
                FullSurfaceClosure.FULL_SURFACE
            CouponEnclosureCompletenessPolicy.classifyMeasuredBounds(
                region.bounds, closed, viewport, source
            ) == CandidateCompleteness.COMPLETE
        }.mapTo(linkedSetOf()) { it.candidateId }
    }

    private suspend fun reviewGridSpans(source: Bitmap, cells: List<PixelBounds>, mixed: Boolean): List<OcrTextSpan>? {
        val result = mutableListOf<OcrTextSpan>()
        for (cell in cells) {
            val crop = try {
                Bitmap.createBitmap(source, cell.left, cell.top, cell.width, cell.height)
            } catch (_: IllegalArgumentException) {
                return null
            }
            try {
                val local = CandidateCropOcrQualityPolicy.cropSpans(ocrEngine.recognizeBoxed(crop))
                if (local.any { !android.graphics.Rect(0, 0, crop.width, crop.height).contains(it.boundingBox) }) return null
                if (mixed) {
                    if (MixedReviewGridPolicy.readings(local) == null) return null
                } else if (!RepeatedGridCouponRolePolicy.hasReviewStructure(BoundedOcrTextReconstructor.reconstruct(local))) {
                    return null
                }
                result += local.map { span ->
                    span.copy(boundingBox = android.graphics.Rect(span.boundingBox).apply { offset(cell.left, cell.top) })
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return null
            } finally {
                if (crop !== source) crop.recycle()
            }
        }
        return result
    }

    private suspend fun hasOfferInMeasuredCrop(source: Bitmap, bounds: PixelBounds): Boolean {
        val crop = Bitmap.createBitmap(source, bounds.left, bounds.top, bounds.width, bounds.height)
        return try {
            val primary = ocrEngine.recognizeBoxed(crop)
            if (CouponOcrRoleClassifier.hasCandidateOffer(primary.text)) return true
            val longestEdge = maxOf(crop.width, crop.height)
            if (longestEdge >= OFFER_OCR_MAX_EDGE) {
                return ocrEngine.recognizeIndependentBoxed(crop, primary.attempt)
                    ?.let { CouponOcrRoleClassifier.hasCandidateOffer(it.text) } == true
            }
            val scale = minOf(2.0, OFFER_OCR_MAX_EDGE.toDouble() / longestEdge)
            val enlarged = Bitmap.createScaledBitmap(
                crop, (crop.width * scale).toInt(), (crop.height * scale).toInt(), true
            )
            try {
                val alternate = ocrEngine.recognizeBoxed(enlarged)
                CouponOcrRoleClassifier.hasCandidateOffer(alternate.text) ||
                    ocrEngine.recognizeIndependentBoxed(enlarged, alternate.attempt)
                        ?.let { CouponOcrRoleClassifier.hasCandidateOffer(it.text) } == true
            } finally {
                if (enlarged !== crop) enlarged.recycle()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        } finally {
            if (crop !== source) crop.recycle()
        }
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
                !region.ownershipAmbiguous &&
                region.hasIsolatedBounds(regions)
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
