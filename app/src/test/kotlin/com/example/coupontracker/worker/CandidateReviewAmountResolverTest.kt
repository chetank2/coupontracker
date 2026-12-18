package com.example.coupontracker.worker

import android.graphics.Rect
import com.example.coupontracker.extraction.candidate.CandidateOcrSpanRef
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CandidateReviewAmountResolverTest {
    private fun row(y: Int, vararg words: String, x: Int = 10) = words.mapIndexed { i, text ->
        CandidateOcrSpanRef("$y-$i", text, x + 38 * i, y, x + 38 * i + 35, y + 30)
    }

    @Test fun qualifierOverlapIsExcludedFromTheReaderAndItsWordsRemainOwned() = runTest {
        val refs = row(10, "Flat") + row(38, "9200", "off")
        val original = refs.toList()
        val reading = CandidateReviewAmountResolver.resolve(refs, "Flat 9200 off", true) { bounds, digits ->
            assertEquals(Rect(10, 40, 48, 68), bounds)
            assertEquals("9200", digits)
            "₹200"
        }
        assertEquals("Flat ₹200 off", reading?.text)
        assertTrue(requireNotNull(reading).visualAmount)
        assertEquals(refs.map { it.id }, reading.spanIds)
        assertEquals(original, refs)
    }

    @Test fun splitAndFusedMarksAndMinimumNeedTwoIndependentProofs() = runTest {
        val refs = row(40, "Get", "R", "90", "back") + row(90, "Min", "order:", "I400")
        val offer = "Get R 90 back Min order: I400"
        val calls = mutableListOf<Rect>()
        val reading = CandidateReviewAmountResolver.resolve(refs, offer, false) { bounds, digits ->
            calls.add(bounds)
            "₹$digits"
        }
        assertEquals("Get ₹90 back Min order: ₹400", reading?.text)
        assertEquals(listOf(Rect(48, 40, 124, 70), Rect(86, 90, 121, 120)), calls)
        assertNull(CandidateReviewAmountResolver.resolve(refs, offer, false) { _, digits ->
            if (digits == "90") "₹90" else null
        })
        assertNull(CandidateReviewAmountResolver.resolve(refs, offer, false) { _, _ -> "₹9" })
    }

    @Test fun invalidOrAmbiguousSlotsNeverAskTheReader() = runTest {
        val plain = row(40, "80", "off")
        for (refs in listOf(
            row(40, "8000"), row(40, "20%", "off"), row(40, "1234567", "off"),
            row(40, "Use", "code", "R250"), row(40, "Valid", "till", "20"),
            row(40, "₹80", "off"), row(40, "Store", "80", "off"),
            row(40, "Get", "80", "off", "Code"), row(40, "Flat 80 off"),
            plain + row(90, "120", "back"), plain + row(90, "80", "off"),
            plain + row(90, "Min", "order:", "250", x = 350),
            row(10, "Flat") + row(300, "80", "off"),
            plain + row(90, "Min", "order:", "80") + row(140, "Min", "order:", "150"),
            listOf(plain.first(), plain.last().copy(left = 32))
        )) {
            val offer = refs.joinToString(" ") { it.text }
            assertNull(CandidateReviewAmountResolver.resolve(refs, offer, true) { _, _ -> error("Unsafe read") })
        }
        assertNull(CandidateReviewAmountResolver.resolve(plain, "80 off", false) { _, _ -> error("No conflict") })
    }

    @Test fun measuredGridMayRereadOneQualifiedPriceWithoutTrustingThePrefix() = runTest {
        val refs = row(10, "Special", "8400", "off")
        val offer = "Special 8400 off"
        assertNull(CandidateReviewAmountResolver.resolve(refs, offer, true) { _, _ -> error("ordinary path") })
        assertNull(CandidateReviewAmountResolver.resolve(refs, offer, true, true) { _, _ -> null })
        assertNull(CandidateReviewAmountResolver.resolve(refs, offer, true, true) { _, _ -> "₹40" })
        val result = CandidateReviewAmountResolver.resolve(refs, offer, true, true) { _, _ -> "₹400" }
        assertEquals("Special ₹400 off", result?.text)
        assertEquals(refs.map { it.id }, result?.spanIds)
    }

    @Test fun cancellationIsNotAnEmptyAnswer() = runTest {
        val failure = runCatching {
            CandidateReviewAmountResolver.resolve(row(10, "75", "off"), "75 off", true) { _, _ ->
                throw CancellationException("Cancelled")
            }
        }.exceptionOrNull()
        assertTrue(failure is CancellationException)
    }
}
