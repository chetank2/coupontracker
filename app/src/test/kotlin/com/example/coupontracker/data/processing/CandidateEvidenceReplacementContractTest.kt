package com.example.coupontracker.data.processing

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.example.coupontracker.data.local.CouponCandidateFieldEvidence
import com.example.coupontracker.data.local.CouponCandidateOcrSpan
import com.example.coupontracker.data.local.CouponDatabase
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CandidateEvidenceReplacementContractTest {
    private lateinit var database: CouponDatabase

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            CouponDatabase::class.java
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun `retry B replaces A and stale VLM while preserving user evidence`() = runTest {
        insertAttempt("A", includeVisual = true)
        database.withTransaction {
            replaceAttempt("B", includeVisual = false)
        }

        assertEquals(
            listOf("B-span"),
            database.couponCandidateOcrSpanDao().getForCandidate(SESSION, CANDIDATE)
                .map { it.spanId }
        )
        val evidence = database.couponCandidateFieldEvidenceDao()
            .getForCandidate(SESSION, CANDIDATE)
        assertTrue(evidence.any { it.source == "OCR" && it.proposedValue == "B" })
        assertTrue(evidence.none { it.source == "OCR" && it.proposedValue == "A" })
        assertTrue(evidence.none { it.source == "VLM_VISUAL_STATE" })
        assertTrue(evidence.any { it.source == "USER" && it.proposedValue == "USER" })
    }

    @Test
    fun `failed replacement transaction leaves the prior bundle unchanged`() = runTest {
        insertAttempt("A", includeVisual = true)

        runCatching {
            database.withTransaction {
                replaceAttempt("B", includeVisual = false)
                error("lease settlement failed")
            }
        }

        assertEquals(
            listOf("A-span"),
            database.couponCandidateOcrSpanDao().getForCandidate(SESSION, CANDIDATE)
                .map { it.spanId }
        )
        val evidence = database.couponCandidateFieldEvidenceDao()
            .getForCandidate(SESSION, CANDIDATE)
        assertTrue(evidence.any { it.source == "OCR" && it.proposedValue == "A" })
        assertTrue(evidence.any { it.source == "VLM_VISUAL_STATE" })
        assertTrue(evidence.none { it.source == "OCR" && it.proposedValue == "B" })
    }

    private suspend fun insertAttempt(value: String, includeVisual: Boolean) {
        database.couponCandidateOcrSpanDao().insertAll(listOf(span(value)))
        database.couponCandidateFieldEvidenceDao().insertAll(
            listOf(ocrEvidence(value), userEvidence()) +
                if (includeVisual) listOf(visualEvidence()) else emptyList()
        )
    }

    private suspend fun replaceAttempt(value: String, includeVisual: Boolean) {
        database.couponCandidateOcrSpanDao().deleteForCandidate(SESSION, CANDIDATE)
        database.couponCandidateOcrSpanDao().insertAll(listOf(span(value)))
        database.couponCandidateFieldEvidenceDao().deleteForCandidateAndSources(
            SESSION,
            CANDIDATE,
            listOf("OCR", "VLM_VISUAL_STATE")
        )
        database.couponCandidateFieldEvidenceDao().insertAll(
            listOf(ocrEvidence(value)) +
                if (includeVisual) listOf(visualEvidence()) else emptyList()
        )
    }

    private fun span(value: String) = CouponCandidateOcrSpan(
        spanId = "$value-span",
        sessionId = SESSION,
        candidateId = CANDIDATE,
        text = value,
        cropLeft = 0,
        cropTop = 0,
        cropRight = 10,
        cropBottom = 10,
        sourceLeft = 10,
        sourceTop = 10,
        sourceRight = 20,
        sourceBottom = 20,
        confidence = 1.0
    )

    private fun ocrEvidence(value: String) = evidence(
        id = "$value-ocr",
        source = "OCR",
        value = value,
        spanIds = "[\"$value-span\"]"
    )

    private fun visualEvidence() = evidence("visual", "VLM_VISUAL_STATE", null)
    private fun userEvidence() = evidence("user", "USER", "USER")

    private fun evidence(
        id: String,
        source: String,
        value: String?,
        spanIds: String = "[]"
    ) = CouponCandidateFieldEvidence(
        evidenceId = id,
        sessionId = SESSION,
        candidateId = CANDIDATE,
        fieldType = "STORE",
        proposedValue = value,
        source = source,
        ocrSpanIdsJson = spanIds,
        confidence = 1.0,
        extractionStrategy = "test",
        status = "ACCEPTED"
    )

    private companion object {
        const val SESSION = "session"
        const val CANDIDATE = "candidate"
    }
}
