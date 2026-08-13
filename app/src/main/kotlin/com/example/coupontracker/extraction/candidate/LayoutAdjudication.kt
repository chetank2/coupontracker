package com.example.coupontracker.extraction.candidate

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.domain.processing.CandidateRegionType
import java.util.Locale
import javax.inject.Inject
import org.json.JSONObject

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
    val failureCode: String? = null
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
    val annotatedImage: Bitmap,
    val proposals: List<AdjudicationProposal>
)

data class ProposalAdjudication(
    val proposalId: String,
    val visualRole: VisualRole,
    val completeness: CandidateCompleteness,
    val foreground: Boolean,
    val modal: Boolean,
    val confidence: Double
)

data class LayoutAdjudication(
    val proposals: List<ProposalAdjudication>,
    val latencyMs: Long = 0L,
    val diagnostics: List<String> = emptyList()
)

interface LayoutAdjudicator {
    suspend fun adjudicate(request: LayoutAdjudicationRequest): LayoutAdjudication
}

interface ProposalAnnotationRenderer {
    fun render(source: Bitmap, proposals: List<AdjudicationProposal>): Bitmap
}

/** Draws stable proposal IDs over a disposable copy of the source image. */
class DefaultProposalAnnotationRenderer @Inject constructor() : ProposalAnnotationRenderer {
    override fun render(source: Bitmap, proposals: List<AdjudicationProposal>): Bitmap {
        val output = requireNotNull(source.copy(Bitmap.Config.ARGB_8888, true)) {
            "Unable to allocate proposal annotation bitmap"
        }
        val canvas = Canvas(output)
        val scale = minOf(output.width, output.height).coerceAtLeast(1) / 360f
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.MAGENTA
            style = Paint.Style.STROKE
            strokeWidth = (3f * scale).coerceAtLeast(3f)
        }
        val labelBackground = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.FILL
        }
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
            textSize = (18f * scale).coerceAtLeast(18f)
            isFakeBoldText = true
        }
        proposals.forEach { proposal ->
            val bounds = proposal.normalizedBounds
            val left = (bounds.left * output.width).toFloat()
            val top = (bounds.top * output.height).toFloat()
            val right = (bounds.right * output.width).toFloat()
            val bottom = (bounds.bottom * output.height).toFloat()
            canvas.drawRect(left, top, right, bottom, border)
            val padding = 5f * scale
            val textWidth = label.measureText(proposal.proposalId)
            val labelTop = top.coerceAtLeast(label.textSize + padding * 2) - label.textSize - padding * 2
            canvas.drawRect(
                left,
                labelTop,
                (left + textWidth + padding * 2).coerceAtMost(output.width.toFloat()),
                labelTop + label.textSize + padding * 2,
                labelBackground
            )
            canvas.drawText(
                proposal.proposalId,
                left + padding,
                labelTop + label.textSize + padding,
                label
            )
        }
        return output
    }
}

/** Strict ID-only parser. Any geometry or coupon-field output rejects the whole response. */
class LayoutAdjudicationJsonParser {
    fun parse(raw: String, expectedProposalIds: Set<String>): LayoutAdjudication {
        require(expectedProposalIds.isNotEmpty()) { "No proposals supplied for adjudication" }
        val root = JSONObject(extractJsonObject(raw))
        require(root.keySet() == ROOT_KEYS) {
            "layout-adjudication-v1 root keys must be exactly $ROOT_KEYS"
        }
        val items = requireNotNull(root.optJSONArray("proposals")) {
            "layout-adjudication-v1 proposals must be an array"
        }
        val seen = linkedSetOf<String>()
        val parsed = buildList {
            for (index in 0 until items.length()) {
                val item = requireNotNull(items.optJSONObject(index)) {
                    "layout-adjudication-v1 proposal $index must be an object"
                }
                require(item.keySet() == ITEM_KEYS) {
                    "layout-adjudication-v1 proposal $index contains missing or forbidden keys"
                }
                val id = item.getString("id")
                require(id in expectedProposalIds) { "Unknown proposal ID '$id'" }
                require(seen.add(id)) { "Duplicate proposal ID '$id'" }
                val confidence = item.getDouble("confidence")
                require(confidence.isFinite() && confidence in 0.0..1.0) {
                    "Invalid confidence for proposal '$id'"
                }
                add(
                    ProposalAdjudication(
                        proposalId = id,
                        visualRole = enumValue(item.getString("role"), "role", id),
                        completeness = enumValue(
                            item.getString("completeness"),
                            "completeness",
                            id
                        ),
                        foreground = item.getBoolean("foreground"),
                        modal = item.getBoolean("modal"),
                        confidence = confidence
                    )
                )
            }
        }
        require(seen == expectedProposalIds) {
            "Missing proposal IDs: ${(expectedProposalIds - seen).sorted().joinToString()}"
        }
        return LayoutAdjudication(parsed)
    }

    private inline fun <reified T : Enum<T>> enumValue(
        raw: String,
        field: String,
        proposalId: String
    ): T = runCatching {
        enumValueOf<T>(raw.trim().uppercase(Locale.ROOT))
    }.getOrElse {
        throw IllegalArgumentException("Invalid $field for proposal '$proposalId'")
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
        val ROOT_KEYS = setOf("proposals")
        val ITEM_KEYS = setOf(
            "id",
            "role",
            "completeness",
            "foreground",
            "modal",
            "confidence"
        )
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
        adjudication: LayoutAdjudication
    ): List<FusedCandidateRegion> {
        val candidateByProposalId = requestProposals.associate { it.proposalId to it.candidateId }
        val resultByCandidateId = adjudication.proposals.associateBy {
            requireNotNull(candidateByProposalId[it.proposalId])
        }
        return suppressNestedOwnership(regions.map { region ->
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
                VisualRole.COUPON -> applyCouponRole(region, result)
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
        result: ProposalAdjudication
    ): FusedCandidateRegion {
        val completeness = restrictCompleteness(region.completeness, result.completeness)
        val geometrySupported = region.boundaryOrigins.isNotEmpty()
        val roleCorroborated = geometrySupported &&
            region.boundaryConfidence >= MIN_MEASURED_BOUNDARY_CONFIDENCE &&
            result.confidence >= MIN_ROLE_CONFIDENCE
        val modalCorroborated = roleCorroborated &&
            result.modal && result.foreground && result.confidence >= MIN_MODAL_CONFIDENCE
        val validated = region.boundaryValidated || roleCorroborated
        return region.copy(
            regionType = if (modalCorroborated) CandidateRegionType.MODAL else region.regionType,
            completeness = completeness,
            foregroundRank = if (modalCorroborated) 100 else region.foregroundRank,
            boundaryConfidence = minOf(region.boundaryConfidence, result.confidence),
            boundaryValidated = validated && completeness == CandidateCompleteness.COMPLETE,
            ownershipAmbiguous = !validated || completeness != CandidateCompleteness.COMPLETE
        )
    }

    private fun restrictCompleteness(
        measured: CandidateCompleteness,
        visual: CandidateCompleteness
    ): CandidateCompleteness = when {
        measured != CandidateCompleteness.COMPLETE -> measured
        visual != CandidateCompleteness.COMPLETE -> visual
        else -> CandidateCompleteness.COMPLETE
    }

    private const val MIN_ROLE_CONFIDENCE = 0.70
    private const val MIN_MODAL_CONFIDENCE = 0.80
    private const val MIN_MEASURED_BOUNDARY_CONFIDENCE = 0.65
}
