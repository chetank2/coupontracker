package com.example.coupontracker.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TesseractHealthGateTest {

    @Test
    fun `single init failure disables future attempts`() {
        val gate = TesseractHealthGate(maxInitFailures = 1)

        assertTrue(gate.shouldAttemptInitialization())

        gate.recordInitFailure("init returned false")

        assertFalse(gate.shouldAttemptInitialization())
        assertEquals("init returned false", gate.status().unhealthyReason)
    }

    @Test
    fun `success resets failure state`() {
        val gate = TesseractHealthGate(maxInitFailures = 2)

        gate.recordInitFailure("first")
        assertTrue(gate.shouldAttemptInitialization())

        gate.recordSuccess()

        assertTrue(gate.shouldAttemptInitialization())
        assertEquals(0, gate.status().consecutiveInitFailures)
        assertNull(gate.status().unhealthyReason)
    }
}
