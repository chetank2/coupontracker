package com.example.coupontracker.ui.model

import com.example.coupontracker.data.model.Coupon
import org.json.JSONObject

data class CouponEvidenceUiModel(
    val ownership: OwnershipEvidenceUiModel?,
    val fieldCandidates: List<FieldCandidateUiModel>
) {
    val hasStructuredReviewData: Boolean
        get() = ownership != null || fieldCandidates.isNotEmpty()
}

data class OwnershipEvidenceUiModel(
    val source: String,
    val groupType: String,
    val confidence: Float,
    val ambiguous: Boolean,
    val reason: String?
)

data class FieldCandidateUiModel(
    val field: String,
    val text: String,
    val supportCount: Int,
    val exactCodeEvidence: Boolean,
    val confidence: Float?,
    val rejectionReason: String?
)

fun Coupon.toEvidenceUiModel(): CouponEvidenceUiModel {
    return CouponEvidenceUiParser.parse(debugVisionEvidence)
}

object CouponEvidenceUiParser {
    fun parse(debugVisionEvidence: String?): CouponEvidenceUiModel {
        if (debugVisionEvidence.isNullOrBlank()) {
            return CouponEvidenceUiModel(ownership = null, fieldCandidates = emptyList())
        }
        val root = runCatching { JSONObject(debugVisionEvidence) }.getOrNull()
            ?: return CouponEvidenceUiModel(ownership = null, fieldCandidates = emptyList())

        return CouponEvidenceUiModel(
            ownership = parseOwnership(root),
            fieldCandidates = parseFieldCandidates(root)
        )
    }

    private fun parseOwnership(root: JSONObject): OwnershipEvidenceUiModel? {
        val proof = root.optJSONObject("ownershipProof")
        if (proof != null) {
            return OwnershipEvidenceUiModel(
                source = proof.optString("source").takeIf { it.isNotBlank() } ?: root.optString("signal"),
                groupType = proof.optString("groupType").takeIf { it.isNotBlank() } ?: root.optString("groupType"),
                confidence = proof.optDouble("confidence", root.optDouble("ownershipConfidence", 0.0)).toFloat(),
                ambiguous = proof.optBoolean("ambiguous", false),
                reason = proof.optString("reason").takeIf { it.isNotBlank() } ?: root.optString("proofReason").takeIf { it.isNotBlank() }
            )
        }

        val source = root.optString("signal").takeIf { it.isNotBlank() }
            ?: root.optString("source").takeIf { it.isNotBlank() }
            ?: return null
        val groupType = root.optString("groupType").takeIf { it.isNotBlank() } ?: return null
        return OwnershipEvidenceUiModel(
            source = source,
            groupType = groupType,
            confidence = root.optDouble("ownershipConfidence", root.optDouble("confidence", 0.0)).toFloat(),
            ambiguous = root.optBoolean("ambiguous", false),
            reason = root.optString("proofReason").takeIf { it.isNotBlank() } ?: root.optString("reason").takeIf { it.isNotBlank() }
        )
    }

    private fun parseFieldCandidates(root: JSONObject): List<FieldCandidateUiModel> {
        val candidates = root.optJSONArray("fieldCandidates") ?: return emptyList()
        return buildList {
            for (index in 0 until candidates.length()) {
                val item = candidates.optJSONObject(index) ?: continue
                val field = item.optString("field").takeIf { it.isNotBlank() } ?: continue
                val text = item.optString("text").takeIf { it.isNotBlank() } ?: continue
                add(
                    FieldCandidateUiModel(
                        field = field,
                        text = text,
                        supportCount = item.optInt("supportCount", 0),
                        exactCodeEvidence = item.optBoolean("exactCodeEvidence", false),
                        confidence = item.optDouble("confidence", Double.NaN)
                            .takeIf { it.isFinite() }
                            ?.toFloat(),
                        rejectionReason = item.optString("rejectionReason").takeIf { it.isNotBlank() }
                    )
                )
            }
        }
    }
}
