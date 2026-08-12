package com.example.coupontracker.domain.processing

import org.junit.Assert.assertEquals
import org.junit.Test

class CandidatePipelineReleasePolicyTest {
    @Test
    fun `review mode remains authoritative without enabling writes`() {
        val resolution = CandidatePipelineReleasePolicy.resolve(
            configuredMode = CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY,
            requestedMode = CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY,
            gates = CLOSED
        )

        assertEquals(CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY, resolution.effectiveMode)
        assertEquals(null, resolution.downgradeReason)
    }

    @Test
    fun `single and multi modes cannot bypass closed release gates`() {
        val single = CandidatePipelineReleasePolicy.resolve(
            configuredMode = CandidatePipelineMode.AUTHORITATIVE_SINGLE,
            requestedMode = CandidatePipelineMode.AUTHORITATIVE_SINGLE,
            gates = CLOSED
        )
        val multi = CandidatePipelineReleasePolicy.resolve(
            configuredMode = CandidatePipelineMode.AUTHORITATIVE_MULTI,
            requestedMode = CandidatePipelineMode.AUTHORITATIVE_MULTI,
            gates = CLOSED
        )

        assertEquals(CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY, single.effectiveMode)
        assertEquals(CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY, multi.effectiveMode)
        assertEquals("SINGLE_AUTO_SAVE_RELEASE_GATE_CLOSED", single.downgradeReason)
        assertEquals("MULTI_AUTO_SAVE_RELEASE_GATE_CLOSED", multi.downgradeReason)
    }

    @Test
    fun `single and multi gates open independently in release order`() {
        val singleOnly = CandidatePipelineReleaseGates(
            singleAutoSaveEnabled = true,
            multiAutoSaveEnabled = false
        )
        assertEquals(
            CandidatePipelineMode.AUTHORITATIVE_SINGLE,
            CandidatePipelineReleasePolicy.resolve(
                CandidatePipelineMode.AUTHORITATIVE_SINGLE,
                CandidatePipelineMode.AUTHORITATIVE_SINGLE,
                singleOnly
            ).effectiveMode
        )
        assertEquals(
            CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY,
            CandidatePipelineReleasePolicy.resolve(
                CandidatePipelineMode.AUTHORITATIVE_MULTI,
                CandidatePipelineMode.AUTHORITATIVE_MULTI,
                singleOnly
            ).effectiveMode
        )
        assertEquals(
            CandidatePipelineMode.AUTHORITATIVE_MULTI,
            CandidatePipelineReleasePolicy.resolve(
                CandidatePipelineMode.AUTHORITATIVE_MULTI,
                CandidatePipelineMode.AUTHORITATIVE_MULTI,
                CandidatePipelineReleaseGates(true, true)
            ).effectiveMode
        )
    }

    @Test
    fun `off request cannot be escalated by configured mode`() {
        val resolution = CandidatePipelineReleasePolicy.resolve(
            configuredMode = CandidatePipelineMode.AUTHORITATIVE_MULTI,
            requestedMode = CandidatePipelineMode.OFF,
            gates = CLOSED
        )

        assertEquals(CandidatePipelineMode.OFF, resolution.effectiveMode)
        assertEquals("REQUEST_DISABLED", resolution.downgradeReason)
    }

    private companion object {
        val CLOSED = CandidatePipelineReleaseGates(false, false)
    }
}
