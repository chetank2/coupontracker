package com.example.coupontracker.extraction.candidate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class OcrEvidenceIdTest {
    @Test
    fun `global evidence identity is stable and revision scoped`() {
        assertEquals("session-r3-global-7", OcrEvidenceId.global("session", 3, 7))
        assertNotEquals(
            OcrEvidenceId.global("session", 3, 7),
            OcrEvidenceId.global("session", 4, 7)
        )
    }

    @Test
    fun `ownership join rejects missing persisted evidence`() {
        assertThrows(IllegalStateException::class.java) {
            OcrEvidenceJoinValidator.requireAllPresent(
                referencedIds = setOf("session-r3-global-1", "session-r3-global-2"),
                persistedIds = setOf("session-r3-global-1")
            )
        }
    }

    @Test
    fun `candidate crop namespace is stable and bound to revision and source crop`() {
        val first = OcrEvidenceId.candidateCropPrefix("session", "candidate", 3, 10, 20, 210, 320)

        assertEquals(first, OcrEvidenceId.candidateCropPrefix("session", "candidate", 3, 10, 20, 210, 320))
        assertNotEquals(first, OcrEvidenceId.candidateCropPrefix("session", "candidate", 4, 10, 20, 210, 320))
        assertNotEquals(first, OcrEvidenceId.candidateCropPrefix("session", "candidate", 3, 11, 20, 210, 320))
        assertNotEquals(first, OcrEvidenceId.candidateCropPrefix("session", "other", 3, 10, 20, 210, 320))
        assertEquals(true, OcrEvidenceId.belongsToCandidateCrop("$first-primary-abcd-0", first))
        assertEquals(false, OcrEvidenceId.belongsToCandidateCrop("${first}0-primary-abcd-0", first))
    }
}
