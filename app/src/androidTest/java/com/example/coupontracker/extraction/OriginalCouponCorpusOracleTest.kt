package com.example.coupontracker.extraction

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OriginalCouponCorpusOracleTest {
    @Test
    fun oracle_has_exact_disjoint_strata_and_safety_denominators() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val cases = OriginalCouponCorpusOracle.load(context)

        assertEquals((1..41).toList(), cases.map { it.catalogNumber })
        assertEquals(41, cases.map { it.file }.toSet().size)
        assertEquals(41, cases.map { it.sha256 }.toSet().size)
        assertEquals(mapOf("O1" to 1, "O2" to 18, "O3" to 3, "O4" to 17, "O5" to 2),
            cases.groupingBy { it.stratum }.eachCount())
        assertEquals(23, cases.count { it.oracleKind == "NUMERIC" })
        assertEquals(17, cases.count { it.oracleKind == "FIELD_ONLY" })
        assertEquals(1, cases.count { it.oracleKind == "NEGATIVE" })
        assertEquals(39, cases.count { it.fieldAssertion == "OWNED_BUNDLE" })
        assertEquals(2, cases.count { it.fieldAssertion == "NONE" })
        assertTrue(cases.filter { it.oracleKind == "NUMERIC" }.all { it.surfaceCount > 0 })
        assertTrue(cases.filter { it.oracleKind != "NUMERIC" }.all { it.surfaceCount == 0 })

        val relativeHours = cases.filter { "RELATIVE_HOURS" in it.safetyTags }
        assertEquals(listOf(2, 4), relativeHours.map { it.catalogNumber })
        assertTrue(relativeHours.all { it.expectedOutcome == "REVIEW" })
        assertFalse(relativeHours.any { it.allowCouponWrites })
    }

    @Test
    fun terminal_session_with_zero_candidates_is_settled() {
        assertTrue(CandidatePipelineInstrumentationSupport.isSettled("REVIEW_REQUIRED", emptyList()))
        assertTrue(CandidatePipelineInstrumentationSupport.isSettled("FAILED", emptyList()))
        assertFalse(CandidatePipelineInstrumentationSupport.isSettled("EXTRACTING", emptyList()))
        assertFalse(CandidatePipelineInstrumentationSupport.isSettled("COMPLETED", listOf("READY")))
    }
}
