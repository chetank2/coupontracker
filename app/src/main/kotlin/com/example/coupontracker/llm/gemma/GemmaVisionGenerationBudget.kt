package com.example.coupontracker.llm.gemma

/** Strict-schema generation bounds; independent of device and merchant. */
enum class GemmaVisionRequestKind {
    HEALTH,
    MEASURED_CLASSIFICATION,
    ROUGH_LAYOUT,
    FIELD_SPAN_LABELING
}

data class GemmaVisionGenerationBudget(
    val requestKind: GemmaVisionRequestKind,
    val maxItems: Int,
    val maxOutputTokens: Int
)

object GemmaVisionContextPolicy {
    /** MediaPipe maxTokens is the total input plus output KV-cache capacity. */
    const val ENGINE_CONTEXT_CAPACITY_TOKENS = 1536

    /** Bounded allowance for one 512px-or-smaller encoded image. */
    const val VISUAL_CONTEXT_ALLOWANCE_TOKENS = 256

    fun requiredTokens(promptTokens: Int, maxOutputTokens: Int): Int {
        require(promptTokens >= 0 && maxOutputTokens > 0)
        return promptTokens + VISUAL_CONTEXT_ALLOWANCE_TOKENS + maxOutputTokens
    }
}

object GemmaVisionGenerationBudgetPolicy {
    fun health() = GemmaVisionGenerationBudget(
        GemmaVisionRequestKind.HEALTH,
        maxItems = 1,
        maxOutputTokens = HEALTH_OUTPUT_TOKENS
    )

    fun measuredClassification(maxItems: Int): GemmaVisionGenerationBudget {
        require(maxItems in 1..12)
        return budget(
            GemmaVisionRequestKind.MEASURED_CLASSIFICATION,
            maxItems,
            MEASURED_SCHEMA_ENVELOPE_TOKENS,
            MEASURED_ITEM_TOKENS
        )
    }

    fun roughLayout(maxItems: Int): GemmaVisionGenerationBudget {
        require(maxItems in 1..8)
        return budget(
            GemmaVisionRequestKind.ROUGH_LAYOUT,
            maxItems,
            ROUGH_SCHEMA_ENVELOPE_TOKENS,
            ROUGH_ITEM_TOKENS
        )
    }

    fun legacyLayout() = GemmaVisionGenerationBudget(
        GemmaVisionRequestKind.ROUGH_LAYOUT,
        maxItems = 8,
        maxOutputTokens = 432
    )

    fun fieldSpanLabeling(maxItems: Int): GemmaVisionGenerationBudget {
        require(maxItems >= 0)
        return budget(
            GemmaVisionRequestKind.FIELD_SPAN_LABELING,
            maxItems,
            FIELD_SCHEMA_ENVELOPE_TOKENS,
            FIELD_SPAN_ITEM_TOKENS
        )
    }

    private fun budget(
        kind: GemmaVisionRequestKind,
        maxItems: Int,
        envelopeTokens: Int,
        itemTokens: Int
    ) = GemmaVisionGenerationBudget(
        kind,
        maxItems,
        (envelopeTokens + maxItems * itemTokens).coerceAtMost(MAX_OUTPUT_TOKENS)
    )

    // MediaPipe maxTokens is the total KV-cache length (input + output), not an
    // output-only limit. Every request therefore retains a bounded allowance
    // for the image and prompt before adding its strict-schema output budget.
    private const val HEALTH_OUTPUT_TOKENS = 64
    // v2: {"v":2,"p":[...]} plus one bounded id/role/completeness/flags/confidence row.
    private const val MEASURED_SCHEMA_ENVELOPE_TOKENS = 48
    private const val MEASURED_ITEM_TOKENS = 64
    // v2 rough rows carry only four integer coordinates.
    private const val ROUGH_SCHEMA_ENVELOPE_TOKENS = 32
    private const val ROUGH_ITEM_TOKENS = 24
    private const val FIELD_SCHEMA_ENVELOPE_TOKENS = 64
    private const val FIELD_SPAN_ITEM_TOKENS = 16
    private const val MAX_OUTPUT_TOKENS = 1024
}
