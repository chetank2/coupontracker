package com.example.coupontracker.extraction.candidate

import java.security.MessageDigest

/** Canonical, revision-scoped identity shared by OCR persistence and ownership proofs. */
object OcrEvidenceId {
    fun global(sessionId: String, layoutRevision: Int, spanIndex: Int): String {
        require(sessionId.isNotBlank() && layoutRevision >= 0 && spanIndex >= 0)
        return "$sessionId-r$layoutRevision-global-$spanIndex"
    }

    /**
     * Stable namespace for OCR produced from one persisted candidate crop.
     * The opaque digest keeps persisted IDs bounded while binding them to the
     * session, candidate, layout revision, and exact source-image crop.
     */
    fun candidateCropPrefix(
        sessionId: String,
        candidateId: String,
        layoutRevision: Int,
        cropLeft: Int,
        cropTop: Int,
        cropRight: Int,
        cropBottom: Int
    ): String {
        require(sessionId.isNotBlank() && candidateId.isNotBlank() && layoutRevision >= 0)
        require(cropLeft >= 0 && cropTop >= 0 && cropRight > cropLeft && cropBottom > cropTop)
        val identity = listOf(
            sessionId,
            candidateId,
            layoutRevision,
            cropLeft,
            cropTop,
            cropRight,
            cropBottom
        ).joinToString("|")
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(identity.toByteArray(Charsets.UTF_8))
            .take(12)
            .joinToString("") { "%02x".format(it) }
        return "candidate-crop-r$layoutRevision-$digest"
    }

    fun belongsToCandidateCrop(spanId: String, candidateCropPrefix: String): Boolean =
        candidateCropPrefix.isNotBlank() && spanId.startsWith("$candidateCropPrefix-")
}

object OcrEvidenceJoinValidator {
    fun requireAllPresent(referencedIds: Collection<String>, persistedIds: Collection<String>) {
        val missing = referencedIds.toSet() - persistedIds.toSet()
        check(missing.isEmpty()) {
            "Candidate ownership references missing revision-scoped OCR evidence"
        }
    }
}
