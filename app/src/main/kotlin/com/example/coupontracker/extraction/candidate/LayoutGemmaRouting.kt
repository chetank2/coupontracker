package com.example.coupontracker.extraction.candidate

/** Exactly one of these routes may be selected for a layout revision. */
enum class LayoutGemmaRoute {
    NOT_NEEDED,
    CLASSIFY_MEASURED_IDS,
    REVIEW
}

data class LayoutGemmaRouteInput(
    val layoutResolved: Boolean,
    val measuredClassificationProposalCount: Int,
    val fullImageRequestAvailable: Boolean
) {
    init {
        require(measuredClassificationProposalCount >= 0)
    }
}

/** Pure routing only. Durable request admission remains a worker responsibility. */
object LayoutGemmaRoutePolicy {
    fun decide(input: LayoutGemmaRouteInput): LayoutGemmaRoute = when {
        input.layoutResolved -> LayoutGemmaRoute.NOT_NEEDED
        !input.fullImageRequestAvailable -> LayoutGemmaRoute.REVIEW
        input.measuredClassificationProposalCount > 0 ->
            LayoutGemmaRoute.CLASSIFY_MEASURED_IDS
        else -> LayoutGemmaRoute.REVIEW
    }
}
