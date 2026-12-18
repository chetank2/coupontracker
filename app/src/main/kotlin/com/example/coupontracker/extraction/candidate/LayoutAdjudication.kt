package com.example.coupontracker.extraction.candidate

import android.graphics.Bitmap
import com.example.coupontracker.model.VisionSelection
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.roundToInt
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import java.util.Locale
import javax.inject.Inject
import org.json.JSONException
import org.json.JSONObject
import com.example.coupontracker.llm.gemma.GemmaVisionBlockReason

enum class VisualRole {
    COUPON,
    NON_COUPON,
    UNKNOWN
}

enum class VisualDiagnosticOutcome {
    DISABLED,
    UNAVAILABLE,
    POLICY_SKIPPED,
    NOT_NEEDED,
    TIMEOUT,
    CANCELLED,
    MALFORMED,
    FAILED,
    SUCCESS_EMPTY,
    SUCCESS_WITH_RESULT
}

data class VisualDiagnostic(
    val outcome: VisualDiagnosticOutcome,
    val latencyMs: Long = 0L,
    val modelIdentity: String = "GEMMA_VISION",
    val failureCode: String? = null,
    val blockReason: GemmaVisionBlockReason? = null
)

data class AdjudicationProposal(
    val proposalId: String,
    val candidateId: String,
    val normalizedBounds: NormalizedBounds,
    val directSources: Set<RegionProposalSource>,
    val edgeCompleteness: CandidateCompleteness
)

data class LayoutAdjudicationRequest(
    val sessionId: String,
    val verificationImage: Bitmap,
    val proposals: List<AdjudicationProposal>,
    val offerEvidenceIds: Set<String> = emptySet(),
    val vision: VisionSelection? = null
)

data class ProposalAdjudication(
    val proposalId: String,
    val visualRole: VisualRole,
    val completeness: CandidateCompleteness,
    val foreground: Boolean,
    val modal: Boolean,
    val confidence: Double?
)

data class LayoutAdjudication(
    val proposals: List<ProposalAdjudication>,
    val latencyMs: Long = 0L,
    val diagnostics: List<String> = emptyList()
)

/** Transient search hint only; it never establishes a measured boundary. */
data class RoughLayoutSeed(
    val seedId: String,
    val normalizedBounds: NormalizedBounds
)

data class RoughLayoutSeedRequest(
    val sessionId: String,
    val inferenceArtifact: LayoutInferenceArtifact
)

data class RoughLayoutSeedGeneration(
    val seeds: List<RoughLayoutSeed>,
    val latencyMs: Long = 0L,
    val diagnostics: List<String> = emptyList()
)

sealed interface LayoutGemmaResponse {
    data class MeasuredClassification(
        val adjudication: LayoutAdjudication
    ) : LayoutGemmaResponse

    data class RoughSeeds(
        val generation: RoughLayoutSeedGeneration
    ) : LayoutGemmaResponse
}

interface LayoutAdjudicator {
    suspend fun adjudicate(request: LayoutAdjudicationRequest): LayoutAdjudication
}

/**
 * Renders provisional crops from original pixels, with a separate screenshot map
 * for foreground and overlap context. The sheet has no persistence authority.
 */
class MeasuredCropVerificationRenderer @Inject constructor() {
    fun render(source: Bitmap, proposals: List<AdjudicationProposal>): Bitmap {
        require(proposals.isNotEmpty())
        val output = Bitmap.createBitmap(MAX_IMAGE_EDGE, MAX_IMAGE_EDGE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.BLACK)
        val image = Paint(Paint.FILTER_BITMAP_FLAG)
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 20f
            isFakeBoldText = true
        }
        val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.MAGENTA
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        val context = fit(source.width, source.height, RectF(8f, 32f, CONTEXT_WIDTH - 8f, MAX_IMAGE_EDGE - 8f))
        canvas.drawText("SCREEN", 8f, 24f, label)
        canvas.drawBitmap(source, null, context, image)

        val columns = when (proposals.size) {
            1 -> 1
            in 2..6 -> 2
            else -> 3
        }
        val rows = (proposals.size + columns - 1) / columns
        val cellWidth = (MAX_IMAGE_EDGE - CONTEXT_WIDTH) / columns
        val cellHeight = MAX_IMAGE_EDGE.toFloat() / rows
        proposals.forEachIndexed { index, proposal ->
            val bounds = proposal.normalizedBounds
            val pixels = Rect(
                (bounds.left * source.width).roundToInt(),
                (bounds.top * source.height).roundToInt(),
                (bounds.right * source.width).roundToInt(),
                (bounds.bottom * source.height).roundToInt()
            )
            val mapBounds = RectF(
                context.left + (bounds.left * context.width()).toFloat(),
                context.top + (bounds.top * context.height()).toFloat(),
                context.left + (bounds.right * context.width()).toFloat(),
                context.top + (bounds.bottom * context.height()).toFloat()
            )
            canvas.save()
            canvas.clipRect(0f, 0f, CONTEXT_WIDTH, MAX_IMAGE_EDGE.toFloat())
            canvas.drawRect(mapBounds, outline)
            if (proposals.size > 1) {
                val mapLabel = RectF(
                    mapBounds.left, mapBounds.top,
                    mapBounds.left + label.measureText(proposal.proposalId) + 4f, mapBounds.top + 22f
                )
                canvas.drawRect(mapLabel, image)
                canvas.drawText(proposal.proposalId, mapLabel.left + 2f, mapLabel.top + 18f, label)
            }
            canvas.restore()

            val left = CONTEXT_WIDTH + (index % columns) * cellWidth
            val top = (index / columns) * cellHeight
            val cell = RectF(left + 8f, top + 32f, left + cellWidth - 8f, top + cellHeight - 8f)
            canvas.drawText(proposal.proposalId, cell.left, top + 24f, label)
            if (proposals.size > 1) {
                canvas.drawBitmap(source, pixels, fit(pixels.width(), pixels.height(), cell), image)
            } else {
                // A tight crop hides the transition between the card and its background.
                // Keep source clipping visible. Draw guides only where real margin exists.
                val margin = maxOf(1, minOf(pixels.width(), pixels.height()) / 16)
                val window = Rect(pixels).apply {
                    inset(-margin, -margin)
                    intersect(0, 0, source.width, source.height)
                }
                val frame = fit(window.width(), window.height(), cell)
                canvas.drawBitmap(source, window, frame, image)
                val scale = frame.width() / window.width()
                val x1 = frame.left + (pixels.left - window.left) * scale
                val x2 = frame.left + (pixels.right - window.left) * scale
                val y1 = frame.top + (pixels.top - window.top) * scale
                val y2 = frame.top + (pixels.bottom - window.top) * scale
                val gap = 2f * outline.strokeWidth
                if (x1 - frame.left > gap * 2) canvas.drawLine(x1 - gap, y1, x1 - gap, y2, outline)
                if (frame.right - x2 > gap * 2) canvas.drawLine(x2 + gap, y1, x2 + gap, y2, outline)
                if (y1 - frame.top > gap * 2) canvas.drawLine(x1, y1 - gap, x2, y1 - gap, outline)
                if (frame.bottom - y2 > gap * 2) canvas.drawLine(x1, y2 + gap, x2, y2 + gap, outline)
            }
        }
        return output
    }

    private fun fit(width: Int, height: Int, frame: RectF): RectF {
        val scale = minOf(frame.width() / width, frame.height() / height)
        val halfWidth = width * scale / 2
        val halfHeight = height * scale / 2
        return RectF(
            frame.centerX() - halfWidth, frame.centerY() - halfHeight,
            frame.centerX() + halfWidth, frame.centerY() + halfHeight
        )
    }

    companion object {
        const val MAX_IMAGE_EDGE = 512
        private const val CONTEXT_WIDTH = 128f
    }
}

internal enum class LayoutSchemaReason {
    ROOT_KEYS, VERSION, ITEMS_TYPE, ITEM_TYPE, MISSING_KEYS, EXTRA_KEYS,
    UNEXPECTED_ID, DUPLICATE_ID, MISSING_ID, ROLE_TYPE, COMPLETENESS
}

internal class LayoutSchemaException(val reason: LayoutSchemaReason) : IllegalArgumentException(reason.name)

/** Strict ID-only parser. Any geometry or coupon-field output rejects the whole response. */
class LayoutAdjudicationJsonParser {
    fun parse(raw: String, expectedProposalIds: Set<String>): LayoutAdjudication {
        require(expectedProposalIds.isNotEmpty()) { "No proposals supplied for adjudication" }
        val root = JSONObject(extractJsonObject(raw))
        if (root.keySet() != ROOT_KEYS) throw LayoutSchemaException(LayoutSchemaReason.ROOT_KEYS)
        if (root.getInt("v") != CONTRACT_VERSION) throw LayoutSchemaException(LayoutSchemaReason.VERSION)
        val items = root.optJSONArray("p") ?: throw LayoutSchemaException(LayoutSchemaReason.ITEMS_TYPE)
        val seen = linkedSetOf<String>()
        val parsed = buildList {
            for (index in 0 until items.length()) {
                val item = items.optJSONObject(index) ?: throw LayoutSchemaException(LayoutSchemaReason.ITEM_TYPE)
                require(item.keySet() - "q" == REQUIRED_ITEM_KEYS) {
                    val reason = if (REQUIRED_ITEM_KEYS.all(item::has)) LayoutSchemaReason.EXTRA_KEYS
                        else LayoutSchemaReason.MISSING_KEYS
                    throw LayoutSchemaException(reason)
                }
                val id = item.getString("id")
                if (id !in expectedProposalIds) throw LayoutSchemaException(LayoutSchemaReason.UNEXPECTED_ID)
                if (!seen.add(id)) throw LayoutSchemaException(LayoutSchemaReason.DUPLICATE_ID)
                val confidence = (item.opt("q") as? Number)?.toDouble()
                    ?.takeIf { it.isFinite() && it in 0.0..1.0 }
                add(
                    ProposalAdjudication(
                        proposalId = id,
                        visualRole = when (item.get("r")) {
                            true -> VisualRole.COUPON
                            false -> VisualRole.NON_COUPON
                            JSONObject.NULL -> VisualRole.UNKNOWN
                            else -> throw LayoutSchemaException(LayoutSchemaReason.ROLE_TYPE)
                        },
                        completeness = try {
                            CandidateCompleteness.valueOf(item.getString("c").trim().uppercase(Locale.ROOT))
                        } catch (_: IllegalArgumentException) {
                            throw LayoutSchemaException(LayoutSchemaReason.COMPLETENESS)
                        },
                        // Modal ranking needs positive booleans. A bad flag
                        // cannot promote a proposal or invalidate its role.
                        foreground = item.opt("f") == true,
                        modal = item.opt("m") == true,
                        confidence = confidence
                    )
                )
            }
        }
        if (seen != expectedProposalIds) throw LayoutSchemaException(LayoutSchemaReason.MISSING_ID)
        return LayoutAdjudication(parsed)
    }

    private fun JSONObject.keySet(): Set<String> = buildSet {
        val iterator = keys()
        while (iterator.hasNext()) add(iterator.next())
    }

    private fun extractJsonObject(raw: String): String {
        val start = raw.indexOf('{')
        require(start >= 0) { "No JSON object found in adjudication response" }
        var depth = 0
        var inString = false
        var escaped = false
        for (index in start until raw.length) {
            val char = raw[index]
            when {
                escaped -> escaped = false
                char == '\\' && inString -> escaped = true
                char == '"' -> inString = !inString
                inString -> Unit
                char == '{' -> depth++
                char == '}' -> {
                    depth--
                    if (depth == 0) return raw.substring(start, index + 1)
                }
            }
        }
        error("Unterminated JSON object in adjudication response")
    }

    private companion object {
        const val CONTRACT_VERSION = 3
        val ROOT_KEYS = setOf("v", "p")
        val REQUIRED_ITEM_KEYS = setOf("id", "r", "c", "f", "m")
    }
}

/**
 * Strict parser for non-owning normalized search hints. Exact text, candidate
 * fields, and any unrecognized key reject the complete response.
 */
enum class RoughLayoutSeedEnvelope {
    DIRECT_JSON,
    JSON_FENCE,
    PLAIN_FENCE,
    INVALID
}

enum class RoughLayoutSeedParseStage {
    ENVELOPE,
    JSON,
    SCHEMA
}

class RoughLayoutSeedParseException(
    val code: VisualDiagnosticOutcome = VisualDiagnosticOutcome.MALFORMED,
    val envelope: RoughLayoutSeedEnvelope,
    val byteCount: Int,
    val stage: RoughLayoutSeedParseStage,
    val reason: String? = null
) : IllegalArgumentException(
    "code=${code.name} envelope=${envelope.name} bytes=$byteCount stage=${stage.name} reason=${reason ?: "NONE"}"
)

class RoughLayoutSeedJsonParser {
    fun parse(raw: String): RoughLayoutSeedGeneration {
        val byteCount = raw.toByteArray(Charsets.UTF_8).size
        if (byteCount > MAX_RESPONSE_BYTES) {
            throw malformed(RoughLayoutSeedEnvelope.INVALID, byteCount, RoughLayoutSeedParseStage.ENVELOPE)
        }
        val decoded = decodeEnvelope(raw, byteCount)
        return try {
            parseStrict(decoded.json)
        } catch (error: JSONException) {
            throw malformed(decoded.envelope, byteCount, RoughLayoutSeedParseStage.JSON)
        } catch (error: IllegalArgumentException) {
            if (error is RoughLayoutSeedParseException) throw error
            throw malformed(decoded.envelope, byteCount, RoughLayoutSeedParseStage.SCHEMA, error.message)
        }
    }

    private fun parseStrict(json: String): RoughLayoutSeedGeneration {
        val root = JSONObject(json)
        require(root.keySet() == ROOT_KEYS) { "ROOT_KEYS" }
        require((root.opt("v") as? Number)?.toDouble() == CONTRACT_VERSION.toDouble()) { "VERSION" }
        val items = requireNotNull(root.optJSONArray("s")) { "SEED_LIST_TYPE" }
        require(items.length() <= MAX_SEEDS) { "SEED_LIMIT" }
        val seenBounds = linkedSetOf<NormalizedBounds>()
        val rejected = mutableListOf<String>()
        val seeds = buildList {
            for (index in 0 until items.length()) {
                val item = requireNotNull(items.optJSONArray(index)) { "SEED_ROW_TYPE" }
                require(item.length() == 4) { "COORDINATE_COUNT" }
                val (left, top, right, bottom) = List(4) { coordinate ->
                    val value = item.opt(coordinate)
                    require(value is Number) { "COORDINATE_TYPE" }
                    value.toDouble() / 100.0
                }
                val width = right - left
                val height = bottom - top
                val area = width * height
                val bounds = if (left in 0.0..1.0 && top in 0.0..1.0 &&
                    right in 0.0..1.0 && bottom in 0.0..1.0 && width > 0 && height > 0
                ) NormalizedBounds(left, top, right, bottom) else null
                when {
                    bounds == null -> rejected += "COORDINATE_RANGE_OR_ORDER"
                    width < MIN_EDGE || height < MIN_EDGE || area < MIN_AREA -> rejected += "TOO_SMALL"
                    area >= MAX_NEAR_FULL_AREA -> rejected += "NEAR_FULL_IMAGE"
                    width / height !in MIN_ASPECT..MAX_ASPECT -> rejected += "ASPECT"
                    !seenBounds.add(bounds) -> rejected += "DUPLICATE"
                    else -> add(RoughLayoutSeed("S${index + 1}", bounds))
                }
            }
        }
        require(seeds.isNotEmpty() || rejected.isEmpty()) { rejected.distinct().joinToString("+") }
        return RoughLayoutSeedGeneration(
            seeds = seeds,
            diagnostics = listOf(
                "contract=layout-rough-seeds-v2",
                "seed_count=${seeds.size}",
                "seed_rejections=${rejected.joinToString(",")}"
            )
        )
    }

    private fun decodeEnvelope(raw: String, byteCount: Int): DecodedEnvelope {
        val trimmed = raw.trim()
        if (isSingleJsonObject(trimmed)) {
            return DecodedEnvelope(RoughLayoutSeedEnvelope.DIRECT_JSON, trimmed)
        }
        val firstLineEnd = trimmed.indexOf('\n')
        val header = if (firstLineEnd >= 0) trimmed.substring(0, firstLineEnd).trimEnd() else ""
        val envelope = when (header) {
            "```json" -> RoughLayoutSeedEnvelope.JSON_FENCE
            "```" -> RoughLayoutSeedEnvelope.PLAIN_FENCE
            else -> RoughLayoutSeedEnvelope.INVALID
        }
        if (envelope == RoughLayoutSeedEnvelope.INVALID || !trimmed.endsWith("```")) {
            throw malformed(envelope, byteCount, RoughLayoutSeedParseStage.ENVELOPE)
        }
        val body = trimmed.substring(firstLineEnd + 1, trimmed.length - 3).trim()
        if (!isSingleJsonObject(body)) {
            throw malformed(envelope, byteCount, RoughLayoutSeedParseStage.ENVELOPE)
        }
        return DecodedEnvelope(envelope, body)
    }

    private fun isSingleJsonObject(value: String): Boolean {
        if (!value.startsWith('{')) return false
        var depth = 0
        var inString = false
        var escaped = false
        value.forEachIndexed { index, char ->
            when {
                escaped -> escaped = false
                char == '\\' && inString -> escaped = true
                char == '"' -> inString = !inString
                inString -> Unit
                char == '{' -> depth++
                char == '}' -> {
                    depth--
                    if (depth < 0 || depth == 0 && index != value.lastIndex) return false
                }
            }
        }
        return depth == 0 && !inString && !escaped
    }

    private fun malformed(
        envelope: RoughLayoutSeedEnvelope,
        byteCount: Int,
        stage: RoughLayoutSeedParseStage,
        reason: String? = null
    ) = RoughLayoutSeedParseException(
        envelope = envelope,
        byteCount = byteCount,
        stage = stage,
        reason = reason
    )

    private fun JSONObject.keySet(): Set<String> = buildSet {
        val iterator = keys()
        while (iterator.hasNext()) add(iterator.next())
    }

    private data class DecodedEnvelope(
        val envelope: RoughLayoutSeedEnvelope,
        val json: String
    )

    private companion object {
        const val CONTRACT_VERSION = 2
        const val MAX_RESPONSE_BYTES = 4_096
        const val MAX_SEEDS = 8
        const val MIN_EDGE = 0.02
        const val MIN_AREA = 0.001
        const val MAX_NEAR_FULL_AREA = 0.90
        const val MIN_ASPECT = 0.10
        const val MAX_ASPECT = 10.0
        val ROOT_KEYS = setOf("v", "s")
    }
}

object StableAdjudicationProposalIds {
    /** Short labels remain legible after the runtime downsizes phone screenshots. */
    fun fromCandidateIds(candidateIds: Collection<String>): Map<String, String> =
        candidateIds.distinct().sorted().mapIndexed { index, candidateId ->
            candidateId to "R${index + 1}"
        }.toMap()
}

/** Applies visual roles to the same measured regions; bounds are deliberately absent here. */
object ProposalAdjudicationPolicy {
    fun apply(
        regions: List<FusedCandidateRegion>,
        requestProposals: List<AdjudicationProposal>,
        adjudication: LayoutAdjudication,
        corroboratedCouponIds: Set<String> = emptySet(),
        recheckedClosureIds: Set<String> = emptySet()
    ): List<FusedCandidateRegion> {
        val candidateByProposalId = requestProposals.associate { it.proposalId to it.candidateId }
        val resultByCandidateId = adjudication.proposals.associateBy {
            requireNotNull(candidateByProposalId[it.proposalId])
        }
        return suppressNestedOwnership(regions.map { region ->
            // Geometry rejection is a hard ownership result. Visual role evidence may
            // corroborate unresolved geometry, but it cannot reverse this decision.
            if (region.ownershipRejectionReason != null) return@map region
            if (region.surfaceComposition == CouponSurfaceComposition.MIXED) {
                return@map region.copy(boundaryValidated = false, ownershipAmbiguous = true)
            }
            val result = resultByCandidateId[region.candidateId] ?: return@map region
            when (result.visualRole) {
                VisualRole.NON_COUPON -> if (region.hasIndependentCouponBundleProof()) {
                    region
                } else {
                    region.copy(
                        regionType = CandidateRegionType.NON_COUPON,
                        foregroundRank = 0,
                        boundaryValidated = false,
                        ownershipAmbiguous = true
                    )
                }
                VisualRole.UNKNOWN -> if (region.boundaryValidated && !region.ownershipAmbiguous) {
                    region
                } else {
                    region.copy(boundaryValidated = false, ownershipAmbiguous = true)
                }
                VisualRole.COUPON -> applyCouponRole(
                    region,
                    result,
                    region.candidateId in corroboratedCouponIds,
                    region.candidateId in recheckedClosureIds
                )
            }
        })
    }

    private fun FusedCandidateRegion.hasIndependentCouponBundleProof(): Boolean =
        completeness == CandidateCompleteness.COMPLETE &&
            boundaryValidated &&
            !ownershipAmbiguous &&
            boundaryOrigins.isNotEmpty() &&
            RegionProposalSource.ISOLATED_FIELD_CLUSTER in sources

    private fun applyCouponRole(
        region: FusedCandidateRegion,
        result: ProposalAdjudication,
        redemptionAreaCorroborated: Boolean,
        closureRechecked: Boolean
    ): FusedCandidateRegion {
        val completeness = region.completeness
        val alreadyOwned = region.boundaryValidated && !region.ownershipAmbiguous &&
            completeness == CandidateCompleteness.COMPLETE
        val confirmedComplete = result.completeness == CandidateCompleteness.COMPLETE ||
            (closureRechecked && result.completeness in setOf(
                CandidateCompleteness.PARTIAL_TOP, CandidateCompleteness.PARTIAL_BOTTOM
            ))
        if (!alreadyOwned && (!redemptionAreaCorroborated || !confirmedComplete)) {
            return region.copy(boundaryValidated = false, ownershipAmbiguous = true)
        }
        val geometrySupported = region.boundaryOrigins.isNotEmpty()
        val roleCorroborated = geometrySupported &&
            region.boundaryConfidence >= MIN_MEASURED_BOUNDARY_CONFIDENCE
        val modalCorroborated = roleCorroborated &&
            result.modal && result.foreground
        val validated = region.boundaryValidated || roleCorroborated
        val promotedComposition = if (
            roleCorroborated && completeness == CandidateCompleteness.COMPLETE
        ) {
            CouponSurfaceComposition.OUTER_SURFACE
        } else {
            region.surfaceComposition
        }
        return region.copy(
            regionType = if (modalCorroborated) CandidateRegionType.MODAL else region.regionType,
            completeness = completeness,
            foregroundRank = if (modalCorroborated) 100 else region.foregroundRank,
            // Model confidence is diagnostic only. Geometry confidence remains
            // the score produced by the direct pixel measurement.
            boundaryConfidence = region.boundaryConfidence,
            boundaryValidated = validated && completeness == CandidateCompleteness.COMPLETE,
            ownershipAmbiguous = !validated || completeness != CandidateCompleteness.COMPLETE,
            visualRoleSupported = roleCorroborated || region.visualRoleSupported,
            surfaceComposition = promotedComposition
        )
    }

    private const val MIN_MEASURED_BOUNDARY_CONFIDENCE = 0.65
}
