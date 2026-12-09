package com.example.coupontracker.extraction.candidate

data class CandidateOfferProposalDecision(
    val arbitration: CandidateFieldArbitration,
    val allSupportedProposalsContaminated: Boolean
)

/**
 * Selects an offer only after separately owned exact code evidence is known.
 * It never edits either value; code-bearing offers are rejected as role-mixed.
 */
object CandidateOfferProposalPolicy {
    const val OFFER_CONTAINS_OWNED_CODE = "OFFER_CONTAINS_OWNED_CODE"
    const val OFFER_CODE_ROLE_INSEPARABLE = "OFFER_CODE_ROLE_INSEPARABLE"

    fun select(
        proposals: List<CandidateFieldProposal>,
        exactCropOwnedCode: String?
    ): CandidateOfferProposalDecision {
        val supported = proposals.filter { it.supported && !it.value.isNullOrBlank() }
        val contaminated = supported.filter {
            CandidateOfferCodeDisjointnessPolicy.requiresAdjudication(
                it.value,
                exactCropOwnedCode
            )
        }.toSet()
        val allContaminated = supported.isNotEmpty() && contaminated.size == supported.size
        if (allContaminated) {
            return CandidateOfferProposalDecision(
                arbitration = CandidateFieldArbitration(
                    value = null,
                    proposals = proposals.map {
                        it.copy(
                            status = "REJECTED",
                            reason = if (it in contaminated) {
                                OFFER_CONTAINS_OWNED_CODE
                            } else {
                                "BLANK_OR_UNSUPPORTED"
                            }
                        )
                    },
                    conflictReason = OFFER_CODE_ROLE_INSEPARABLE
                ),
                allSupportedProposalsContaminated = true
            )
        }

        val arbitration = CandidateFieldProposalArbitrator.arbitrate(
            proposals.map { proposal ->
                if (proposal in contaminated) proposal.copy(supported = false) else proposal
            }
        )
        return CandidateOfferProposalDecision(
            arbitration = arbitration.copy(
                proposals = arbitration.proposals.map { result ->
                    val original = proposals.firstOrNull {
                        it.fieldType == result.fieldType && it.source == result.source &&
                            it.value == result.value
                    }
                    if (original != null && original in contaminated) {
                        result.copy(
                            supported = false,
                            status = "REJECTED",
                            reason = OFFER_CONTAINS_OWNED_CODE
                        )
                    } else {
                        result
                    }
                }
            ),
            allSupportedProposalsContaminated = false
        )
    }
}
