package com.example.coupontracker.llm.gemma

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GemmaVisionGenerationBudgetPolicyTest {
    @Test
    fun `four strict request kinds receive compact schema-derived budgets`() {
        val health = GemmaVisionGenerationBudgetPolicy.health()
        val measured = GemmaVisionGenerationBudgetPolicy.measuredClassification(12)
        val rough = GemmaVisionGenerationBudgetPolicy.roughLayout(8)
        val field = GemmaVisionGenerationBudgetPolicy.fieldSpanLabeling(20)

        assertEquals(GemmaVisionRequestKind.HEALTH, health.requestKind)
        assertEquals(64, health.maxOutputTokens)
        assertEquals(GemmaVisionRequestKind.MEASURED_CLASSIFICATION, measured.requestKind)
        assertEquals(GemmaVisionRequestKind.ROUGH_LAYOUT, rough.requestKind)
        assertEquals(GemmaVisionRequestKind.FIELD_SPAN_LABELING, field.requestKind)
        assertTrue(listOf(health, measured, rough, field).all { it.maxOutputTokens in 1..1024 })
        assertTrue(health.maxOutputTokens < field.maxOutputTokens)
    }

    @Test
    fun `budget grows only with strict schema item count and remains bounded`() {
        val one = GemmaVisionGenerationBudgetPolicy.measuredClassification(1)
        val twelve = GemmaVisionGenerationBudgetPolicy.measuredClassification(12)
        val manySpans = GemmaVisionGenerationBudgetPolicy.fieldSpanLabeling(1_000)

        assertEquals(112, one.maxOutputTokens)
        assertTrue(one.maxOutputTokens > 64)
        assertEquals(816, twelve.maxOutputTokens)
        assertTrue(
            twelve.maxOutputTokens + GemmaVisionContextPolicy.VISUAL_CONTEXT_ALLOWANCE_TOKENS <
                GemmaVisionContextPolicy.ENGINE_CONTEXT_CAPACITY_TOKENS
        )
        assertEquals(1024, manySpans.maxOutputTokens)
    }

    @Test
    fun `rough layout reserves schema envelope and twenty four tokens per bounded seed`() {
        val one = GemmaVisionGenerationBudgetPolicy.roughLayout(1)
        val seven = GemmaVisionGenerationBudgetPolicy.roughLayout(7)
        val eight = GemmaVisionGenerationBudgetPolicy.roughLayout(8)

        assertEquals(56, one.maxOutputTokens)
        assertEquals(24, eight.maxOutputTokens - seven.maxOutputTokens)
        assertEquals(224, eight.maxOutputTokens)
        assertTrue(runCatching {
            GemmaVisionGenerationBudgetPolicy.roughLayout(9)
        }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun `measured prompt plus visual allowance and output are checked against engine context`() {
        assertEquals(
            1200,
            GemmaVisionContextPolicy.requiredTokens(promptTokens = 512, maxOutputTokens = 432)
        )
        assertEquals(1536, GemmaVisionContextPolicy.ENGINE_CONTEXT_CAPACITY_TOKENS)
        assertEquals(256, GemmaVisionContextPolicy.VISUAL_CONTEXT_ALLOWANCE_TOKENS)
    }
}
