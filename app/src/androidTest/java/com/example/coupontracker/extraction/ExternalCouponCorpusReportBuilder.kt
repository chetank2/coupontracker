package com.example.coupontracker.extraction

import com.example.coupontracker.data.local.CouponCandidateFieldEvidence
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.domain.processing.CandidatePipelineMode
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

internal object ExternalCouponCorpusReportBuilder {
    fun newRunId(label: String?, nonce: String): String {
        val safeLabel = label.orEmpty()
            .lowercase()
            .replace(Regex("[^a-z0-9_-]+"), "-")
            .trim('-')
            .take(32)
            .ifBlank { "corpus" }
        val safeNonce = nonce.lowercase().replace(Regex("[^a-z0-9]+"), "").take(12)
        require(safeNonce.isNotBlank()) { "Corpus run nonce is empty" }
        return "$safeLabel-$safeNonce"
    }

    fun reportFileName(runId: String): String = "external_coupon_corpus_report-$runId.json"

    fun imageRow(
        image: File,
        session: CouponProcessingSession,
        candidates: List<CouponProcessingCandidate>,
        evidenceByCandidate: Map<String, List<CouponCandidateFieldEvidence>>
    ): JSONObject = JSONObject()
        .put("file", image.name)
        .put("sessionId", session.sessionId)
        .put("status", session.status)
        .put("failureCode", session.failureCode ?: JSONObject.NULL)
        .put("candidateCount", candidates.size)
        .put("completeCount", candidates.count { it.completeness == "COMPLETE" })
        .put("partialCount", candidates.count { it.completeness != "COMPLETE" })
        .put("ownershipProvenCount", candidates.count {
            it.completeness == "COMPLETE" && it.boundaryValidated && !it.ownershipAmbiguous
        })
        .put("autoSaveEligibleCount", candidates.count { it.autoSaveEligible })
        .put("cropCount", candidates.count { !it.cropArtifactUri.isNullOrBlank() })
        .put("evidenceCount", evidenceByCandidate.values.sumOf { it.size })
        .put("linkedCouponIds", JSONArray(candidates.mapNotNull { it.selectedCouponId }))
        .put(
            "candidates",
            JSONArray(candidates.map { candidateRow(it, evidenceByCandidate[it.candidateId].orEmpty()) })
        )
        .put("metadata", JSONObject(session.metadataJson))

    fun report(
        runId: String,
        startedAt: Long,
        completedAt: Long,
        corpusDir: File,
        requestedMode: CandidatePipelineMode,
        gemmaEnabled: Boolean,
        imageRows: List<JSONObject>,
        couponWrites: Int
    ): JSONObject = JSONObject()
        .put("runId", runId)
        .put("startedAt", startedAt)
        .put("completedAt", completedAt)
        .put("corpusDir", corpusDir.absolutePath)
        .put("requestedMode", requestedMode.name)
        .put("gemmaEnabled", gemmaEnabled)
        .put("imageCount", imageRows.size)
        .put("couponWrites", couponWrites)
        .put("images", JSONArray(imageRows))

    private fun candidateRow(
        candidate: CouponProcessingCandidate,
        evidence: List<CouponCandidateFieldEvidence>
    ): JSONObject = JSONObject()
        .put("candidateId", candidate.candidateId)
        .put("status", candidate.status)
        .put("regionType", candidate.regionType)
        .put("completeness", candidate.completeness)
        .put("bounds", candidate.normalizedBoundsJson)
        .put("ownershipSource", candidate.ownershipSource)
        .put("ownershipConfidence", candidate.ownershipConfidence)
        .put("ownershipAmbiguous", candidate.ownershipAmbiguous)
        .put("boundaryValidated", candidate.boundaryValidated)
        .put("autoSaveEligible", candidate.autoSaveEligible)
        .put("rejectionReason", candidate.rejectionReason ?: JSONObject.NULL)
        .put("repeatedSectionCount", candidate.repeatedSectionCount)
        .put("cropOcr", candidate.cropOcrText ?: JSONObject.NULL)
        .put("evidence", JSONArray(evidence.map(::evidenceRow)))

    private fun evidenceRow(evidence: CouponCandidateFieldEvidence): JSONObject = JSONObject()
        .put("field", evidence.fieldType)
        .put("value", evidence.proposedValue ?: JSONObject.NULL)
        .put("absence", evidence.absenceState ?: JSONObject.NULL)
        .put("source", evidence.source)
        .put("status", evidence.status)
        .put("reason", evidence.reason ?: JSONObject.NULL)
}
