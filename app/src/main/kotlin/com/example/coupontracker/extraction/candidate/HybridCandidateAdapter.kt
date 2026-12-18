package com.example.coupontracker.extraction.candidate

import com.example.coupontracker.extraction.model.SelectedCouponVision
import com.example.coupontracker.model.VisionCapability
import com.example.coupontracker.model.VisionSelection
import android.content.Context
import com.example.couponprototype.CandidateReviewOutcome
import com.example.couponprototype.FieldDiagnosticState
import com.example.couponprototype.CandidateCropFieldParser
import android.graphics.Bitmap
import android.graphics.Rect
import com.example.couponprototype.AdmissionBasis
import com.example.couponprototype.CandidateResult
import com.example.couponprototype.CouponPipeline
import com.example.couponprototype.CouponRegionDetector
import com.example.couponprototype.CropOcr
import com.example.couponprototype.FieldFailureReason
import com.example.couponprototype.DisputedAmount
import com.example.couponprototype.AmountDisputeKind
import com.example.couponprototype.AmountDispute
import com.example.couponprototype.ReviewPriceBand
import com.example.couponprototype.OcrEvidenceRef
import com.example.couponprototype.FieldAdmission
import com.example.couponprototype.FieldDiagnostic
import com.example.couponprototype.CouponFieldHarness
import com.example.couponprototype.CouponFieldProvider
import com.example.couponprototype.FieldReply
import com.example.couponprototype.OcrEvidenceKind
import com.example.couponprototype.OcrLine
import com.example.couponprototype.OwnedCrop
import com.example.couponprototype.RedeemCodeOcrProbe
import com.example.couponprototype.UnlabelledRedeemCodeLocator
import com.example.couponprototype.RedeemCodeState
import com.example.coupontracker.domain.usecase.CandidateFieldReviewPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import com.example.couponprototype.RegionProposal as MeasuredRegion
import com.example.couponprototype.SurfaceClosureEvidence
import com.example.couponprototype.TRUSTED_ADMISSION_BASES
import com.example.couponprototype.isUsable
import com.example.coupontracker.data.local.CouponCandidateBoundaryEvidence
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.processing.CandidateStageClaimOutcome
import com.example.coupontracker.data.processing.CandidateStageLeaseCoordinator
import com.example.coupontracker.data.processing.CandidateStageScope
import com.example.coupontracker.data.processing.CandidateStageTerminalOutcome
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidatePipelineMode
import com.example.coupontracker.domain.processing.GalleryAutoSavePolicy
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.extraction.quality.CouponFieldNoise
import com.example.coupontracker.util.StoreCandidateValidator
import com.example.coupontracker.extraction.rules.CouponInfo
import com.example.coupontracker.extraction.rules.TextExtractor
import com.example.coupontracker.llm.gemma.GemmaVisionControl
import com.example.coupontracker.llm.gemma.GemmaVisionRuntimeRecoveryPendingException
import com.example.coupontracker.llm.gemma.GemmaVisionGenerationBudgetPolicy
import com.example.coupontracker.llm.gemma.GemmaVisionRuntime
import com.example.coupontracker.ocr.OcrAttempt
import com.example.coupontracker.ocr.OcrTextSpan
import com.example.coupontracker.worker.ReviewAnchorProjection
import com.example.coupontracker.worker.CandidateCropAnalysis
import com.example.coupontracker.worker.CandidateCropReadyAnalysis
import com.example.coupontracker.worker.CandidateCropReviewAnalysis
import dagger.hilt.android.qualifiers.ApplicationContext
import com.example.coupontracker.model.CouponModelStore
import java.util.Date
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Android keeps the source, boundary record, crop, stage leases and review transaction. */
class HybridCandidateAdapter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val control: GemmaVisionControl,
    private val runtime: GemmaVisionRuntime,
    private val models: CouponModelStore,
    private val leases: CandidateStageLeaseCoordinator,
    private val vision: SelectedCouponVision? = null
) {
    suspend fun analyze(
        bitmap: Bitmap,
        candidate: CouponProcessingCandidate,
        session: CouponProcessingSession,
        boundary: CouponCandidateBoundaryEvidence,
        prefix: String,
        owner: String,
        onAdmitted: suspend () -> Unit,
        singleCard: Boolean = false,
        separatePeers: Boolean = false
    ): CandidateCropAnalysis = withContext(Dispatchers.Default) {
        val proposal = persistedProposal(candidate, session, boundary)
        val crop = OwnedCrop.fromPersisted(bitmap, requireNotNull(session.sourceContentHash), proposal)
        val pipeline = CouponPipeline(context)
        val result = pipeline.analyze(crop)
        val custom = models.installed?.takeIf { it.selected }
        val choice = vision?.selection
        fun currentReader() = if (custom != null) models.installed == custom else
            models.installed?.selected != true && vision?.selection == choice
        val reader = FieldReader.choose(custom != null, choice)
        val role = if (reader == FieldReader.OFFER_LINE) VisionCapability.OFFER_ONLY else VisionCapability.FIELDS
        val stage = CandidateStageScope(session.sessionId, candidate.candidateId,
            session.layoutRevision, "HYBRID_FIELD_GEMMA")
        val verification = stage.copy(stage = "CANDIDATE_VERIFICATION")
        suspend fun ownsBatch() = leases.stillOwns(verification, owner) && leases.stillOwns(stage, owner)
        var reserved: Boolean? = null
        var outcome = CandidateStageTerminalOutcome.REVIEWED
        var settled = false
        val analysis = try {
            project(result, session, prefix, reader, singleCard = singleCard, separatePeers = separatePeers, provePrice = { slot ->
                CropOcr(context).confirmedAmount(crop.bitmap, slot)
            }, readAmount = { box, digits ->
                if (currentReader() && leases.stillOwns(verification, owner))
                    CropOcr(context).reviewPrice(crop.bitmap, box, digits) else null
            }, readCode = { box, token ->
                if (currentReader() && leases.stillOwns(verification, owner))
                    CropOcr(context).reviewCode(bitmap, box, token) else emptyList()
            }, reviewWord = { cell ->
                if (currentReader() && leases.stillOwns(verification, owner)) pipeline.reviewWord(bitmap, cell) else null
            }) { request ->
                if (!currentReader() || custom == null && !control.enabledByUser()) return@project null
                if (custom == null && choice?.custom == true && !requireNotNull(vision).gate(choice, role).allowed) {
                    return@project null
                }
                // Claim lazily, after crop and prompt validation. A failed claim also consumes this attempt.
                if (reserved == null) {
                    reserved = false
                    val claim = leases.claim(stage, owner, maxAttempts = 1, inputArtifactIdentity = candidate.candidateId)
                    reserved = claim.outcome == CandidateStageClaimOutcome.ACQUIRED && claim.attempt == 1
                }
                if (reserved != true || !ownsBatch()) return@project null
                val reply = if (custom != null) {
                    models.suggest(custom, request, onAdmitted)
                } else if (choice?.custom == true) {
                    requireNotNull(vision).infer(
                        choice, role, bitmap, request.prompt,
                        GemmaVisionRuntime.VisionRequestOptions(
                            stage = "field_labels",
                            generationBudget = GemmaVisionGenerationBudgetPolicy.fieldSpanLabeling(result.mlkit.lines.size),
                            onAdmitted = {
                                check(currentReader())
                                onAdmitted()
                            }
                        )
                    )
                } else {
                    if (!currentReader() || !control.prepareOwnedField().allowed) return@project null
                    runtime.runVisionInferenceOrThrow(bitmap, request.prompt,
                        GemmaVisionRuntime.VisionRequestOptions(
                            stage = "field_labels",
                            generationBudget = GemmaVisionGenerationBudgetPolicy.fieldSpanLabeling(result.mlkit.lines.size),
                            onAdmitted = {
                                admitOwnedField(::ownsBatch, ::currentReader, onAdmitted)
                            }
                        )
                    )
                }
                if (ownsBatch() && currentReader() &&
                    (reader != FieldReader.GEMMA_VISION || control.gate().allowed)
                ) reply else null
            }.also { projected ->
                if (projected is CandidateCropReadyAnalysis && projected.reviewReadings.any { it.reader != null } &&
                    ownsBatch()) outcome = CandidateStageTerminalOutcome.SUCCEEDED
            }
        } finally {
            if (reserved == true) settled = withContext(NonCancellable) { leases.settle(stage, owner, outcome) }
        }
        if (analysis !is CandidateCropReadyAnalysis) return@withContext analysis
        val keep = settled && outcome == CandidateStageTerminalOutcome.SUCCEEDED && currentReader()
        val independent = analysis.reviewReadings.isNotEmpty() && analysis.reviewReadings.all { it.reader == null } &&
            (reserved == null || settled) && currentReader() && leases.stillOwns(verification, owner)
        if (!keep && !independent && result.reviewCandidate() == null) {
            return@withContext CandidateCropReviewAnalysis(
                analysis.spans, analysis.cropOcr, CandidateCropBoundaryDecision.ReviewRequired("NO_CROP_IDENTITY", 1),
                analysis.spanRefs, analysis.ocrEngineIdentity
            )
        }
        analysis.copy(
            reviewReadings = if (keep) analysis.reviewReadings else analysis.reviewReadings.filter { it.reader == null },
            customVision = custom == null && choice?.custom == true && reserved == true
        )
    }

    /** Check again after any native queue wait, before the crop leaves this process. */
    internal suspend fun admitOwnedField(
        ownsBatch: suspend () -> Boolean,
        currentReader: () -> Boolean,
        onAdmitted: suspend () -> Unit
    ) {
        if (!ownsBatch() || !currentReader() || !control.gate().allowed || !runtime.isReady()) {
            throw GemmaVisionRuntimeRecoveryPendingException()
        }
        onAdmitted()
    }

    companion object {
        const val SOURCE = "HYBRID_CLOSED_SURFACE"
        private const val ENGINE = "MLKIT_TESSERACT_HYBRID"

        private fun OcrLine.span() = OcrTextSpan(text, Rect(bounds), confidence ?: 0f)
        private fun Rect.pixels() = PixelBounds(left, top, right, bottom)

        /** A null result leaves the existing unresolved-layout recovery in charge. */
        internal suspend fun measure(
            context: Context, source: Bitmap, sessionId: String, revision: Int
        ): CandidateLayoutResolution? = withContext(Dispatchers.Default) {
            if (maxOf(source.width, source.height) > 8192 ||
                source.width.toLong() * source.height > 16_000_000L) return@withContext null
            val global = CropOcr(context).mlkit(source)
            val measured = CouponRegionDetector(source).measured(global.lines)
            val regions = if (measured.size < 2) measured else measured.filterNot {
                it.fieldAdmission == FieldAdmission.TRUSTED &&
                    CandidateCropFieldParser.footerOnly(it.bounds, global.lines)
            }
            if (regions.isEmpty()) return@withContext null
            val spans = global.lines.filterNot { it.bounds.isEmpty }.map { it.span() }
            CandidateLayoutResolution(
                source, global.fullText, spans, global.engine, OcrAttempt.success(global.engine, spans.isNotEmpty()),
                regions.map { proposal ->
                    val b = proposal.bounds.pixels()
                    val edges = proposal.closure
                    val trusted = proposal.fieldAdmission == FieldAdmission.TRUSTED &&
                        proposal.admissionBasis in TRUSTED_ADMISSION_BASES && edges != null &&
                        proposal.bounds.isUsable(source.width, source.height) &&
                        !b.isNearFullImage(source.width, source.height)
                    val modal = proposal.admissionBasis == AdmissionBasis.FOREGROUND_DIMMED_SURROUND
                    val origin = setOf(RegionProposalSource.VISUAL_SURFACE)
                    FusedCandidateRegion(
                        candidateId = proposal.id, bounds = b,
                        regionType = if (modal) CandidateRegionType.MODAL else CandidateRegionType.CARD,
                        completeness = if (trusted) CandidateCompleteness.COMPLETE else CandidateCompleteness.OCCLUDED,
                        sources = origin, boundaryOrigins = origin,
                        ocrSpanIds = spans.indices.filter { proposal.bounds.contains(spans[it].boundingBox) }
                            .mapTo(linkedSetOf()) { OcrEvidenceId.global(sessionId, revision, it) },
                        foregroundRank = if (modal) 1 else 0,
                        boundaryConfidence = if (trusted) 1.0 else 0.0,
                        boundaryValidated = trusted, ownershipAmbiguous = !trusted,
                        surfaceComposition = if (trusted) CouponSurfaceComposition.OUTER_SURFACE
                            else CouponSurfaceComposition.UNRESOLVED,
                        ownershipRejectionReason = if (trusted) null else "MEASURE_ONLY",
                        measuredClosure = edges?.takeIf { trusted }?.let {
                            MeasuredClosure(proposal.admissionBasis.name, it.left.pixels(), it.right.pixels(),
                                it.top.pixels(), it.bottom.pixels())
                        }
                    )
                }, gemmaAttempted = false, gemmaDiagnostic = VisualDiagnostic(VisualDiagnosticOutcome.NOT_NEEDED),
                diagnostics = listOf(SOURCE)
            )
        }

        /** Validate typed records first. Never manufacture four edge measurements from the recut bitmap. */
        internal fun persistedProposal(
            candidate: CouponProcessingCandidate, session: CouponProcessingSession,
            edge: CouponCandidateBoundaryEvidence
        ): MeasuredRegion {
            require(session.rolloutMode == CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY.name ||
                GalleryAutoSavePolicy.isGalleryAttempt(session))
            require(candidate.ownershipSource == SOURCE && candidate.boundaryValidated &&
                !candidate.ownershipAmbiguous && candidate.completeness == CandidateCompleteness.COMPLETE.name &&
                candidate.regionType in setOf(CandidateRegionType.CARD.name, CandidateRegionType.MODAL.name))
            require(candidate.sessionId == session.sessionId && candidate.layoutRevision == session.layoutRevision &&
                edge.sessionId == session.sessionId && edge.layoutRevision == session.layoutRevision &&
                edge.candidateId == candidate.candidateId && edge.status == "ACCEPTED" &&
                edge.source == RegionProposalSource.VISUAL_SURFACE.name)
            val bounds = Rect(edge.pixelLeft, edge.pixelTop, edge.pixelRight, edge.pixelBottom)
            require(candidate.pixelLeft == bounds.left && candidate.pixelTop == bounds.top &&
                candidate.pixelRight == bounds.right && candidate.pixelBottom == bounds.bottom &&
                candidate.cropPixelLeft == bounds.left && candidate.cropPixelTop == bounds.top &&
                candidate.cropPixelRight == bounds.right && candidate.cropPixelBottom == bounds.bottom)
            val width = requireNotNull(session.sourceWidth)
            val height = requireNotNull(session.sourceHeight)
            require(bounds.isUsable(width, height) && !bounds.pixels().isNearFullImage(width, height))
            val proof = JSONObject(candidate.ownershipProofJson).getJSONObject("measurement")
            fun side(name: String): Rect {
                val a = proof.getJSONArray(name)
                return Rect(a.getInt(0), a.getInt(1), a.getInt(2), a.getInt(3)).also {
                    require(!it.isEmpty && Rect(0, 0, width, height).contains(it))
                }
            }
            return MeasuredRegion(candidate.candidateId.removePrefix("r${session.layoutRevision}-"), bounds, SOURCE,
                fieldAdmission = FieldAdmission.TRUSTED,
                closure = SurfaceClosureEvidence(side("left"), side("right"), side("top"), side("bottom")),
                admissionBasis = AdmissionBasis.valueOf(proof.getString("basis")))
        }

        private val redemption = Regex("""(?i)^(?:redeem|claim)(?:\s+now)?$""")
        private val unsafeRow = Regex("""(?i)\b(?:enter|input|paste|password|otp|terms|conditions|login|phone|email)\b|https?://""")
        private val words = Regex("""\s+""")

        private data class IdentityBlock(val rows: List<Int>, val codeIndex: Int)

        /** A separate code row and action corroborate the card, never the code's value. */
        private fun identityBlock(result: CandidateResult): IdentityBlock? {
            val rows = result.mlkit.lines
            val d = result.diagnostics
            if (result.proposal.admissionBasis != AdmissionBasis.SURFACE_CLOSURE_VERIFIED ||
                result.proposal.source != SOURCE || CouponFieldHarness.disputedPrice(d.description) ||
                rows.any { it.text.isBlank() || it.text.any(Char::isISOControl) || unsafeRow.containsMatchIn(it.text) }
            ) return null
            val text = rows.map { it.text.trim() }
            if (!redemption.matches(text.lastOrNull() ?: return null) ||
                text.dropLast(1).any { redemption.matches(it) || CouponOcrRoleClassifier.redemptionAction(it) != null }
            ) return null
            // An adjacent icon may be read as a separate glyph on the same line.
            fun tokens(i: Int) = text[i].split(words).filter { CouponOcrRoleClassifier.isStandaloneCodeToken(it.uppercase()) }
            val code = text.indices.singleOrNull { tokens(it).isNotEmpty() } ?: return null
            val token = tokens(code).singleOrNull() ?: return null
            val codeRow = text[code].split(words)
            if (codeRow.first() != token || codeRow.size > 2 ||
                codeRow.size == 2 && codeRow.last().length != 1
            ) return null
            val expiry = text.indices.filter { CouponFieldNoise.containsExpiryBadgeLanguage(text[it]) }
            if (expiry.size > 1) return null
            fun matches(field: FieldDiagnostic, index: Int?, value: String?): Boolean {
                if (field.state != FieldDiagnosticState.SUPPORTED) return true
                val ref = field.evidence.singleOrNull { it.kind == OcrEvidenceKind.MLKIT_LINE } ?: return false
                return index != null && ref.lineIndex == index && ref.bounds == rows[index].bounds &&
                    field.value == value && (ref.text == value || ref.text == rows[index].text)
            }
            val date = expiry.singleOrNull()
            if (!matches(d.redeemCode, code, token) || !matches(d.expiry, date, date?.let(text::get))) return null
            val block = (0 until text.lastIndex).filter { it != code && it !in expiry }
            if (block.size < 2 || block.last() >= code) return null
            val merchant = text[block.first()]
            if (merchant.any(Char::isDigit) || !StoreCandidateValidator.isAcceptable(merchant) ||
                CouponOcrRoleClassifier.hasCandidateOffer(merchant) ||
                block.any { CouponOcrRoleClassifier.isOfferExcluded(text[it]) || text[it].count(Char::isLetter) < 2 } ||
                block.map { text[it].lowercase() }.distinct().size != block.size ||
                block.count { CouponOcrRoleClassifier.hasCandidateOffer(text[it]) } > 1
            ) return null
            val offer = block.drop(1)
            if (offer.last() - offer.first() + 1 != offer.size ||
                offer.joinToString(" ") { text[it] }.split(words).size < 2) return null
            if (rows.zipWithNext().any { (first, next) -> first.bounds.bottom > next.bounds.top }) return null
            if (offer.zipWithNext().any { (i, j) ->
                    val a = rows[i].bounds
                    val b = rows[j].bounds
                    a.left >= b.right || a.right <= b.left
                }) return null
            return IdentityBlock(block, code)
        }

        private suspend fun codeHints(
            result: CandidateResult, index: Int, spanId: String, reviewWord: suspend (Rect) -> String?
        ): List<ReviewReading> {
            val lines = result.mlkit.lines
            val bounds = result.proposal.bounds
            val location = UnlabelledRedeemCodeLocator.locate(lines, bounds.width(), bounds.height())
            val cell = location.finalCell ?: return emptyList()
            val line = lines[index]
            val token = line.tokens.firstOrNull() ?: return emptyList()
            if (line.bounds != location.line || token.bounds != location.token || !cell.contains(token.bounds) ||
                line.text.trim().split(words) != line.tokens.map { it.text }
            ) return emptyList()
            fun hint(value: String, source: HybridCodeSource) =
                ReviewReading("CODE", value, listOf(spanId), codeSource = source)
            val hints = mutableListOf(hint(token.text, HybridCodeSource.HYBRID_CODE_TOKEN))
            if (!CandidateFieldReviewPolicy.hasLookalikes(token.text)) return hints
            fun add(engine: String, raw: String) {
                val value = RedeemCodeOcrProbe.parseToken(raw) ?: return
                if (!CandidateFieldReviewPolicy.lookalikeAlternative(token.text, value)) return
                val source = when (engine) {
                    CropOcr.MLKIT_ID -> HybridCodeSource.HYBRID_CODE_MLKIT
                    CropOcr.TESSERACT_ID -> HybridCodeSource.HYBRID_CODE_TESSERACT
                    else -> return
                }
                hints += hint(value, source)
            }
            for (probe in result.codeProbes) {
                if (probe.bounds == cell && probe.parsedToken == probe.rawText.trim()) add(probe.engine, probe.rawText)
            }
            // CropOcr stores Tesseract RIL_WORD boxes as lines, unlike ML Kit's nested elements.
            if (result.tesseract.engine == CropOcr.TESSERACT_ID) {
                result.tesseract.lines.singleOrNull { Rect.intersects(token.bounds, it.bounds) }
                    ?.takeIf { cell.contains(it.bounds) && it.bounds.contains(token.bounds.centerX(), token.bounds.centerY()) }
                    ?.let { add(CropOcr.TESSERACT_ID, it.text) }
            }
            if (hints.size == 1) {
                currentCoroutineContext().ensureActive()
                try {
                    reviewWord(cell)?.let { add(CropOcr.TESSERACT_ID, it) }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    // The primary reading remains available for correction.
                } catch (_: LinkageError) {
                    // Optional reader unavailable.
                }
                currentCoroutineContext().ensureActive()
            }
            return hints.distinct()
        }

        internal fun reviewableCurrency(slot: DisputedAmount): Boolean {
            if (slot.kind != AmountDisputeKind.CURRENCY_UNPROVEN || slot.positions.isNotEmpty()) return false
            val digits = slot.digitTemplate
            val primary = slot.reads.first().text
            if (slot.currencyCandidates.all { it.isEmpty() || it == "₹" }) return true
            val mark = slot.currencyCandidates.singleOrNull { it in AmountDispute.FOREIGN_SIGNS } ?: return false
            return slot.currencyCandidates.size == 3 && digits.all(Char::isDigit) &&
                primary == digits && slot.reads.last().text == mark + digits
        }

        /** Keep the parser's proof only when the full review text differs by one sign. */
        internal fun recoveredPrice(result: CandidateResult, rows: List<Int>, offer: String): Boolean {
            val description = result.diagnostics.description
            if (description.state != FieldDiagnosticState.SUPPORTED || description.value != offer ||
                description.amountDispute != null || offer.count { it == '₹' } != 1 ||
                result.tesseract.engine != CropOcr.TESSERACT_ID) return false
            val raw = rows.joinToString(" ") { result.mlkit.lines[it].text }
            if (offer.replace("₹", "") != raw) return false
            val amount = Regex("""₹(\d+)\b""").find(offer)?.groupValues?.get(1) ?: return false
            val evidence = description.evidence
            val glyph = evidence.singleOrNull { it.kind == OcrEvidenceKind.PIXEL_CURRENCY_RECOVERY }?.bounds
                ?: return false
            val row = rows.singleOrNull { index ->
                val line = result.mlkit.lines[index]
                line.bounds.contains(glyph) && amount in line.text && evidence.any {
                    it.kind == OcrEvidenceKind.MLKIT_LINE && it.lineIndex == index && it.bounds == line.bounds
                }
            } ?: return false
            val source = result.mlkit.lines[row]
            val witnesses = evidence.filter { it.kind == OcrEvidenceKind.TESSERACT_LINE }.map { ref ->
                val observed = ref.lineIndex?.let(result.tesseract.lines::getOrNull) ?: return false
                if (ref.bounds != observed.bounds || ref.text != observed.text ||
                    !Rect.intersects(source.bounds, observed.bounds)) return false
                observed
            }
            return witnesses.any { Rect.intersects(glyph, it.bounds) } &&
                witnesses.singleOrNull { it.text.trim().removePrefix("§").removePrefix("?") == amount } != null
        }

        internal suspend fun project(
            result: CandidateResult, session: CouponProcessingSession, prefix: String,
            reader: FieldReader = FieldReader.GEMMA_VISION,
            singleCard: Boolean = false,
            separatePeers: Boolean = false,
            reviewWord: suspend (Rect) -> String? = { null },
            readCode: suspend (Rect, String) -> List<String> = { _, _ -> emptyList() },
            provePrice: suspend (DisputedAmount) -> OcrEvidenceRef? = { null },
            readAmount: suspend (ReviewPriceBand, String) -> String? = { _, _ -> null },
            provider: CouponFieldProvider
        ): CandidateCropAnalysis {
            val w = result.proposal.bounds.width()
            val h = result.proposal.bounds.height()
            val indexed = result.mlkit.lines.withIndex().filter {
                val b = it.value.bounds
                !b.isEmpty && Rect(0, 0, w, h).contains(b)
            }
            val spans = indexed.map { it.value.span() }
            val text = spans.joinToString("\n") { it.text }
            val refs = CandidateOcrSpanRefFactory.create(prefix, "primary", spans)
            val byIndex = indexed.mapIndexed { i, line -> line.index to refs[i] }.toMap()
            val isolatedReview = (singleCard || separatePeers) && session.layoutRevision == 0 &&
                session.sourceType == com.example.coupontracker.domain.processing.SourceType.GALLERY.name &&
                session.rolloutMode == CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY.name &&
                result.proposal.fieldAdmission == FieldAdmission.TRUSTED && indexed.size == result.mlkit.lines.size
            val anchorsForValidation = if (singleCard && isolatedReview) CandidateCropBoundaryValidator.reviewAnchors(spans, w, h) else spans
            val boundary = CandidateCropBoundaryValidator.validate(anchorsForValidation, w, h)
            val count = CandidateRepeatedSectionCounter.count(spans, w, h)
            fun refuse(reason: String, n: Int) = CandidateCropReviewAnalysis(
                spans, text, CandidateCropBoundaryDecision.ReviewRequired(reason, n), refs, ENGINE
            )
            if (boundary is CandidateCropBoundaryDecision.ReviewRequired) return refuse(boundary.reason, boundary.bundleCount)
            if (count > 1) return refuse(CandidateCropBoundaryValidator.MIXED_CANDIDATE_CROP, count)
            val row = result.reviewCandidate()
            if (row == null) {
                fun unavailable() = refuse("NO_CROP_IDENTITY", count)
                if (!singleCard || session.rolloutMode != CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY.name ||
                    result.proposal.fieldAdmission != FieldAdmission.TRUSTED || indexed.size != result.mlkit.lines.size
                ) return unavailable()
                val block = identityBlock(result) ?: return unavailable()
                val code = codeHints(result, block.codeIndex, byIndex.getValue(block.codeIndex).id, reviewWord)
                // A separately bounded token corroborates the only possible review partition.
                // No model can add another role or verify the code itself.
                val readings = if (code.isNotEmpty()) {
                    mapOf("store" to block.rows.take(1), "description" to block.rows.drop(1))
                } else {
                    if (reader != FieldReader.GEMMA_VISION && reader != FieldReader.SELECTED_VISION) return unavailable()
                    CouponFieldHarness.identity(result, block.rows, provider,
                        shortIds = reader == FieldReader.GEMMA_VISION).ifEmpty { return unavailable() }
                }
                val hints = readings.map { (role, indices) ->
                    val selected = indices.map { byIndex.getValue(it) }
                    ReviewReading(if (role == "store") "STORE" else "OFFER",
                        selected.joinToString(" ") { it.text }, selected.map { it.id }, reader.takeIf { code.isEmpty() })
                } + code
                return CandidateCropReadyAnalysis(
                    spans, text, boundary as CandidateCropBoundaryDecision.Clean, CouponInfo(),
                    noCodeGrounded = false, code = null, codeSupported = false, storeSupported = false,
                    offerText = "", offerSupported = false, relativeExpiry = false, expirySupported = false,
                    visualStateRequired = false, visualVerification = null, ocrSpanIdPrefix = prefix,
                    ocrSpanIds = refs.map { it.id }, spanRefs = refs, ocrEngineIdentity = ENGINE, reviewReadings = hints
                )
            }
            val fields = row.fields
            val d = result.diagnostics
            fun refsFor(diag: FieldDiagnostic) = diag.evidence.filter { it.kind == OcrEvidenceKind.MLKIT_LINE }
                .mapNotNull { evidence -> evidence.lineIndex?.let { byIndex[it]?.id } }.distinct()
            val ids = mapOf("STORE" to refsFor(d.store), "OFFER" to refsFor(d.description),
                "EXPIRY" to refsFor(d.expiry), "CODE" to refsFor(d.redeemCode)).filterValues { it.isNotEmpty() }
            val store = fields.store.rawValue?.takeIf { "STORE" in ids }
            val offer = fields.description.rawValue?.takeIf { "OFFER" in ids }
            val code = fields.redeemCode.rawValue?.takeIf { "CODE" in ids }
            val printed = fields.expiry.rawValue?.takeIf { "EXPIRY" in ids }
            val witnessed = if (isolatedReview && printed != null && offer == null)
                ReviewIdentityEvidence.find(spans) else null
            val identity = witnessed?.takeIf { store == null && code == null }
            val anchors = identity?.let { listOf(spans[it.caption].text) } ?: listOfNotNull(store, offer)
            val ownership = CandidateFieldOwnershipPolicy.evaluate(anchorsForValidation, anchors, code, printed != null)
            if (!ownership.primaryFieldsOwned || identity != null && !ownership.expiryOwned) return refuse(CandidateCropBoundaryValidator.MIXED_CANDIDATE_CROP, count)
            val capture = session.captureTimestamp?.let(::Date)
            val expiryLine = ids["EXPIRY"]?.singleOrNull()?.let { id -> refs.singleOrNull { it.id == id }?.text }
                ?.takeIf { isolatedReview && printed != null && it.contains(printed, ignoreCase = true) &&
                    CandidateExpiryResolutionPolicy.ABSOLUTE_DATE.containsMatchIn(printed) }
                ?: printed
            val expiry = CandidateExpiryResolutionPolicy.resolve(
                expiryLine.orEmpty(), printed?.let { TextExtractor().extractCouponInfo(it, capture).expiryDate },
                capture, session.timestampSource, session.timestampConfidence
            )
            val notes = mutableListOf<ReviewReading>()
            if (isolatedReview && ownership.codeOwned && code == null && fields.redeemCode.absenceReason == null) {
                val lines = result.mlkit.lines
                CandidateFieldReviewPolicy.labelledCode(lines.map { it.text })?.let { (index, value) ->
                    val line = lines[index]
                    val token = line.tokens.singleOrNull { it.text == value } ?: return@let
                    if (!CandidateFieldReviewPolicy.hasLookalikes(value) || token.bounds.isEmpty ||
                        !line.bounds.contains(token.bounds) || lines.any { it !== line && Rect.intersects(it.bounds, token.bounds) }
                    ) return@let
                    val reading = result.tesseract.takeIf { it.engine == CropOcr.TESSERACT_ID }?.lines
                        ?.singleOrNull { Rect.intersects(it.bounds, token.bounds) }
                        ?.takeIf { line.bounds.contains(it.bounds.centerX(), it.bounds.centerY()) &&
                            token.bounds.contains(it.bounds.centerX(), it.bounds.centerY()) }?.text
                    if (line.tokens.any { it !== token && Rect.intersects(it.bounds, token.bounds) }) return@let
                    val focused = try {
                        readCode(token.bounds, value)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        emptyList()
                    }
                    (focused + listOfNotNull(reading)).distinct().filter {
                        CandidateFieldReviewPolicy.lookalikeAlternative(value, it)
                    }.forEach {
                        notes += ReviewReading("CODE", it, listOf(refs[index].id), focusedCode = true)
                    }
                }
            }
            if (printed != null && ownership.expiryOwned) {
                notes += ReviewReading("EXPIRY_WORDING", printed, ids.getValue("EXPIRY"))
            }
            if (identity != null) {
                notes += ReviewReading("STORE", identity.merchant, listOf(refs[identity.caption].id))
                notes += ReviewReading("OFFER", identity.offer.joinToString(" ") { refs[it].text },
                    identity.offer.map { refs[it].id })
            }
            if (ownership.codeOwned && ownership.expiryOwned) {
                val names = mapOf("store" to "STORE", "description" to "OFFER", "expiry" to "EXPIRY", "redeem_code" to "CODE")
                val format = when (reader) {
                    FieldReader.GEMMA_VISION, FieldReader.SELECTED_VISION -> FieldReply.JSON
                    FieldReader.SELECTED_TEXT -> FieldReply.NUMBER
                    FieldReader.OFFER_LINE -> FieldReply.OFFER_LINE
                    FieldReader.UNSUPPORTED -> null
                }
                val locked = listOfNotNull(
                    store?.let { "STORE" }, offer?.let { "OFFER" },
                    "EXPIRY".takeIf { printed != null || d.expiryState != null },
                    "CODE".takeIf { code != null || d.redeemCodeState != null }
                ).flatMap { ids[it].orEmpty() }.toSet()
                val offerIds = ids["OFFER"].orEmpty().takeIf { CouponFieldHarness.disputedPrice(d.description) }.orEmpty()
                if (identity == null && offer == null && offerIds.isNotEmpty() && offerIds.none { it in locked } &&
                    offerIds.size == d.description.evidence.count { it.kind == OcrEvidenceKind.MLKIT_LINE }) {
                    CouponFieldHarness.visualOffer(result, provePrice)?.let { verified ->
                        notes += ReviewReading("OFFER", refs.filter { it.id in offerIds }.joinToString(" ") { it.text }, offerIds)
                        notes += ReviewReading("OFFER", verified, offerIds, visualAmount = true)
                    }
                }
                val available = byIndex.filterValues { it.text.isNotBlank() && it.id !in locked }.keys.toList()
                val focus = witnessed?.offer?.takeIf { rows ->
                    rows.all { it in available } && notes.none { it.visualAmount } &&
                        (offerIds.isEmpty() || rows.map { refs[it].id } == offerIds)
                }
                val picks = when {
                    focus != null && format == FieldReply.JSON ->
                        CouponFieldHarness.reviewRoles(result, focus, available, provider)
                    identity == null && format != null && available.any { byIndex.getValue(it).id !in offerIds } ->
                        CouponFieldHarness.suggest(result, format, provider)
                    else -> emptyMap()
                }
                // The model may locate the complete offer but cannot settle any price.
                val dispute = d.description.amountDispute
                val slot = dispute?.amounts?.singleOrNull()
                val currencyOnly = slot != null && reviewableCurrency(slot) &&
                    (slot.currencyCandidates.size == 2 || isolatedReview &&
                        d.description.evidence.none { it.kind == OcrEvidenceKind.PIXEL_CURRENCY_RECOVERY })
                val priceRows = when {
                    !currencyOnly && (dispute != null ||
                        d.description.failure == FieldFailureReason.DESCRIPTION_AMOUNT_DISAGREEMENT) -> emptyList()
                    notes.any { it.visualAmount } -> emptyList()
                    focus != null -> focus
                    isolatedReview && offer == null -> OfferCompletenessPolicy.awardRows(
                        result.mlkit.lines, available.toSet()
                    ).takeIf { rows -> offerIds.isEmpty() || rows.map { refs[it].id } == offerIds }.orEmpty()
                    isolatedReview && offer != null && '₹' in offer &&
                        ids.getValue("OFFER").none { id -> '₹' in refs.single { it.id == id }.text } ->
                        OfferCompletenessPolicy.awardRows(result.mlkit.lines,
                            available.toSet() + byIndex.keys.filter { byIndex.getValue(it).id in ids.getValue("OFFER") }
                        ).ifEmpty { byIndex.keys.filter { byIndex.getValue(it).id in ids.getValue("OFFER") } }
                    else -> emptyList()
                }
                if (priceRows.isNotEmpty()) {
                    val verified = offer?.takeIf { recoveredPrice(result, priceRows, it) }
                        ?: OfferCompletenessPolicy.reread(result.mlkit.lines, priceRows, w, h) { box, digits ->
                            if (slot == null || slot.digitTemplate == digits) readAmount(box, digits) else null
                        }
                    if (verified != null && (offer == null || verified == offer)) {
                        val rawIds = priceRows.map { byIndex.getValue(it).id }
                        if (identity == null && offer == null) notes += ReviewReading("OFFER",
                            priceRows.joinToString(" ") { result.mlkit.lines[it].text }, rawIds)
                        notes += ReviewReading("OFFER", verified, rawIds, visualAmount = true)
                    }
                }
                picks.forEach { (name, indices) ->
                    if (identity != null && name in setOf("store", "description") ||
                        name == "description" && notes.any { it.visualAmount }) return@forEach
                    val selected = indices.map { byIndex.getValue(it) }
                    if (selected.any { it.id in locked || it.id in offerIds }) return@forEach
                    // A newly routed caption cannot double as an editable code or a CTA.
                    if (focus != null && name == "redeem_code") {
                        val line = selected.single().text
                        if (CouponOcrRoleClassifier.Role.CODE !in CouponOcrRoleClassifier.roles(line) &&
                            !CouponOcrRoleClassifier.isStandaloneCodeToken(line)) return@forEach
                    }
                    notes += ReviewReading(names.getValue(name), selected.joinToString(" ") { it.text }, selected.map { it.id }, reader)
                }
            }
            return CandidateCropReadyAnalysis(
                spans, text, boundary as CandidateCropBoundaryDecision.Clean,
                CouponInfo(store.orEmpty(), offer.orEmpty(), expiry.date),
                noCodeGrounded = fields.redeemCode.absenceReason == RedeemCodeState.NO_CODE_NEEDED && "CODE" in ids,
                code = code, codeSupported = code != null, storeSupported = store != null,
                offerText = offer.orEmpty(), offerSupported = offer != null,
                relativeExpiry = expiry.relative, expirySupported = expiry.date != null,
                expiryReviewReason = expiry.reviewReason, visualStateRequired = false, visualVerification = null,
                ocrSpanIdPrefix = prefix, acceptedSpanIdsByField = ids, ocrSpanIds = refs.map { it.id },
                spanRefs = refs, ocrEngineIdentity = ENGINE, reviewReadings = notes,
                reviewProjection = if (identity != null || anchorsForValidation.size != spans.size) {
                    ReviewAnchorProjection(
                        w, h, refs.toList(), ids.mapValues { it.value.toList() },
                        refs.indices.filter { spans[it] in anchorsForValidation }.map { refs[it].id },
                        identity?.let { refs[it.caption].id }, anchors, code, expiry.date?.time
                    )
                } else null,
                completeMeasuredFields = row.outcome == CandidateReviewOutcome.COMPLETE &&
                    listOf(d.store, d.description, d.expiry, d.redeemCode).all {
                        it.state == FieldDiagnosticState.SUPPORTED && !it.value.isNullOrBlank()
                    } && ids.size == 4 && notes.none { it.field != "EXPIRY_WORDING" } &&
                    ownership.codeOwned && ownership.expiryOwned && expiry.date != null &&
                    expiry.reviewReason == null
            )
        }
    }
}

enum class FieldReader {
    GEMMA_VISION, SELECTED_TEXT, SELECTED_VISION, OFFER_LINE, UNSUPPORTED;

    companion object {
        internal fun choose(textSelected: Boolean, choice: VisionSelection?) = when {
            textSelected -> SELECTED_TEXT
            choice?.custom != true -> GEMMA_VISION
            choice.active?.capability == VisionCapability.OFFER_ONLY -> OFFER_LINE
            choice.active?.capability?.fields == true -> SELECTED_VISION
            else -> UNSUPPORTED
        }
    }
}

enum class HybridCodeSource { HYBRID_CODE_TOKEN, HYBRID_CODE_MLKIT, HYBRID_CODE_TESSERACT }

data class ReviewReading(
    val field: String, val text: String, val spanIds: List<String>,
    val reader: FieldReader? = null, val visualAmount: Boolean = false,
    val focusedCode: Boolean = false,
    val codeSource: HybridCodeSource? = null
) {
    init {
        require(codeSource == null || (field == "CODE" && reader == null && spanIds.size == 1 && !focusedCode))
        require(!focusedCode || (field == "CODE" && reader == null))
        require(!visualAmount || (field == "OFFER" && reader == null))
    }
}
