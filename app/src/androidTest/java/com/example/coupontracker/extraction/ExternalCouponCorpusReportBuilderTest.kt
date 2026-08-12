package com.example.coupontracker.extraction

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ExternalCouponCorpusReportBuilderTest {
    @Test
    fun runIds_are_safe_and_unique_for_each_nonce() {
        val first = ExternalCouponCorpusReportBuilder.newRunId("Phone fresh run", "abc-123")
        val second = ExternalCouponCorpusReportBuilder.newRunId("Phone fresh run", "def-456")

        assertEquals("phone-fresh-run-abc123", first)
        assertNotEquals(first, second)
        assertEquals(
            "external_coupon_corpus_report-$first.json",
            ExternalCouponCorpusReportBuilder.reportFileName(first)
        )
    }
}
