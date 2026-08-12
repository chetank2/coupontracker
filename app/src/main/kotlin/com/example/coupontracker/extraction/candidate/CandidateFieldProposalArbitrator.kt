package com.example.coupontracker.extraction.candidate

enum class CandidateFieldProposalSource {
    PARSER,
    ROLE_RESOLVER
}

data class CandidateFieldProposal(
    val fieldType: String,
    val value: String?,
    val source: CandidateFieldProposalSource,
    val supported: Boolean,
    val status: String = "PROPOSED",
    val reason: String? = null
)

data class CandidateFieldArbitration(
    val value: String?,
    val proposals: List<CandidateFieldProposal>,
    val conflictReason: String? = null
)

/** Preserves independent OCR proposals and accepts only agreement or one supported value. */
object CandidateFieldProposalArbitrator {
    fun arbitrate(proposals: List<CandidateFieldProposal>): CandidateFieldArbitration {
        val supported = proposals.filter { it.supported && !it.value.isNullOrBlank() }
        if (supported.isEmpty()) {
            return CandidateFieldArbitration(
                value = null,
                proposals = proposals.map {
                    it.copy(status = "REJECTED", reason = "BLANK_OR_UNSUPPORTED")
                }
            )
        }
        val incompatible = supported.zipWithNext().any { (first, second) ->
            !agrees(requireNotNull(first.value), requireNotNull(second.value))
        }
        if (incompatible) {
            val field = supported.first().fieldType
            return CandidateFieldArbitration(
                value = null,
                proposals = proposals.map {
                    it.copy(status = "REJECTED", reason = "CONFLICTING_OCR_PROPOSALS")
                },
                conflictReason = "${field}_OCR_PROPOSAL_CONFLICT"
            )
        }
        val accepted = supported.minWithOrNull(
            compareBy<CandidateFieldProposal> { normalized(requireNotNull(it.value)).length }
                .thenByDescending { it.source == CandidateFieldProposalSource.ROLE_RESOLVER }
        ) ?: error("Supported proposal unexpectedly missing")
        return CandidateFieldArbitration(
            value = accepted.value,
            proposals = proposals.map { proposal ->
                if (proposal === accepted) {
                    proposal.copy(status = "ACCEPTED", reason = null)
                } else {
                    proposal.copy(
                        status = "REJECTED",
                        reason = if (proposal.supported) "SUPERSEDED_BY_AGREEMENT" else "BLANK_OR_UNSUPPORTED"
                    )
                }
            }
        )
    }

    private fun agrees(first: String, second: String): Boolean {
        val a = normalized(first)
        val b = normalized(second)
        return a == b || a.contains(b) || b.contains(a)
    }

    private fun normalized(value: String): String = value
        .lowercase()
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()
}
