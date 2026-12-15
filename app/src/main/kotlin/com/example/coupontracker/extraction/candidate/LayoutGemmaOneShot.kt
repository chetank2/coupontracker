package com.example.coupontracker.extraction.candidate

enum class LayoutGemmaRequestKind {
    PROPOSAL_ID_CLASSIFICATION,
    ROUGH_SEED_RECOVERY
}

enum class LayoutGemmaRequestOutcome {
    SUCCEEDED,
    FAILED_SAFE,
    CANCELLED
}

/**
 * Durable admission boundary supplied by the layout worker. The extraction
 * package cannot create or retry persistence leases itself.
 */
interface LayoutGemmaOneShot {
    suspend fun reserve(kind: LayoutGemmaRequestKind): Boolean
    suspend fun settle(
        kind: LayoutGemmaRequestKind,
        outcome: LayoutGemmaRequestOutcome,
        failureCode: String? = null
    )
}

/** Used only by focused engine tests; production workers provide durable admission. */
object DenyLayoutGemmaOneShot : LayoutGemmaOneShot {
    override suspend fun reserve(kind: LayoutGemmaRequestKind): Boolean = false
    override suspend fun settle(
        kind: LayoutGemmaRequestKind,
        outcome: LayoutGemmaRequestOutcome,
        failureCode: String?
    ) = Unit
}
