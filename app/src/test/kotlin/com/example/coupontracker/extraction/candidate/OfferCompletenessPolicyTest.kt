package com.example.coupontracker.extraction.candidate

import android.graphics.Rect
import com.example.couponprototype.OcrLine
import com.example.couponprototype.OcrToken
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OfferCompletenessPolicyTest {
    private fun row(text: String, y: Int, height: Int = 36) =
        text.split(" ").mapIndexed { index, word ->
            CandidateOcrSpanRef("$y-$index", word, 50 + index * 110, y, 150 + index * 110, y + height)
        }
    private val edges = listOf(
        CandidateOcrSpanRef("left", "‘", 0, 0, 8, 128),
        CandidateOcrSpanRef("dash", "—", 740, 0, 793, 8),
        CandidateOcrSpanRef("right", "a", 840, 0, 1056, 36)
    )
    private val footer = row("Code: HELLO99", 414) + row("Expires on Monday", 790)
    private fun block(rows: List<CandidateOcrSpanRef>, caption: Int? = null) =
        OfferCompletenessPolicy.find(rows, 1056, "HELLO99", caption)

    @Test fun borderOnlyFragmentsDoNotDisplaceConditionsOrNestedDiscounts() {
        val rows = row("Get Upto 30% Off* +", 64, 74) + row("Extra 15% Off", 160, 62) + row("at Orion", 269)
        val offer = block(rows + footer + edges)
        assertEquals("Get Upto 30% Off* + Extra 15% Off at Orion", offer?.text)
        assertEquals(rows, offer?.refs)
        assertNull(block(rows + footer))
        assertNull(block(rows + edges))
        assertNull(block(rows + row("HELLO99", 310) + footer + edges))
        assertNull(block(rows + row("Valid till Monday", 310) + footer + edges))
    }

    @Test fun captionExcludesCountsAndExpiryBadges() {
        val rows = row("7d", 20) + row("125 saves", 162) + row("Bright", 271) + row("Get Upto 20% Off*", 331)
        assertEquals("Get Upto 20% Off*", block(rows, 307)?.text)
        assertNull(block(rows + row("on other items", 600), 307))
        assertNull(block(rows + row("Shop now", 380), 307))
    }

    @Test fun separateRepeatedNumeralsAreNeverRemovedByGeometry() {
        val rows = row("Free* New Plan", 66, 60) + row("Membership for 1 1 year", 155, 84) +
            row("on Bright Website", 269)
        assertEquals("Free* New Plan Membership for 1 1 year on Bright Website", block(rows + edges + footer)?.text)
    }

    @Test fun onlyBothBoundedReadingsCanSupplyAnEditableDigitHint() = runTest {
        val rows = row("Get 2 2 Months Bright", 62, 73) + row("Premium Plus*", 154, 74) +
            row("on Bright Website", 269)
        val refs = rows + footer + edges
        val offer = requireNotNull(block(refs))
        suspend fun hint(reply: String?) =
            OfferCompletenessPolicy.repeatedDigitHint(offer, refs, 1056, 840) { _, _ -> reply }
        val reading = requireNotNull(hint("Get 2 Months Bright"))
        assertEquals("Get 2 Months Bright Premium Plus* on Bright Website", reading.text)
        assertEquals(rows.map { it.id }, reading.spanIds)
        assertNull(hint("Get 2 2 Months Bright"))
        assertNull(hint("Get 3 Months Bright"))
        assertNull(hint(null))
    }

    @Test fun gridSuffixRequiresOneOfferAndAdjacentLabelAndRetainsPrintedEllipsis() {
        val rows = row("115 saves", 160) + row("Bright", 271) + row("Get 2 Months", 330, 22) +
            row("Bright Premium...", 361)
        val offer = OfferCompletenessPolicy.find(rows, 460, null, null, true)
        assertEquals("Get 2 Months Bright Premium...", offer?.text)
        assertEquals("Get 2 Months Bright Premium ...", offer?.reviewText)
        assertTrue(offer?.truncated == true)
        assertNull(OfferCompletenessPolicy.find(rows + row("Get 30% Off", 408), 460, null, null, true))
        assertNull(block(rows))
    }

    @Test fun focusedPriceRequiresSameDigitsAndExcludesOtherLines() = runTest {
        val lines = listOf(OcrLine("You won 3 items for", Rect(40, 12, 450, 52)),
            OcrLine("T280 on Bright", Rect(40, 60, 340, 98), tokens = listOf(OcrToken("T280", Rect(40, 60, 130, 98)))))
        suspend fun read(value: String?, input: List<OcrLine> = lines) =
            OfferCompletenessPolicy.reread(input, listOf(0, 1), 500, 180) { _, _ -> value }
        assertEquals("You won 3 items for ₹280 on Bright", read("₹280"))
        OfferCompletenessPolicy.reread(lines, listOf(0, 1), 500, 180) { box, _ ->
            assertTrue(box.bounds.right > lines.last().tokens.single().bounds.right)
            null
        }
        assertNull(read("₹280", lines + OcrLine("Other", Rect(131, 60, 150, 98))))
        assertNull(read(null))
        assertNull(read("₹2800"))
        assertNull(read("₹80"))
        assertNull(read("₹280", lines + OcrLine("Code: OTHER", Rect(0, 75, 41, 120))))
    }

    @Test fun missingMerchantKeepsOnlyUniqueContainedAward() {
        val lines = listOf(OcrLine("You won a pass", Rect(40, 12, 450, 52)),
            OcrLine("at just 85", Rect(40, 60, 340, 98)),
            OcrLine("Unreadable", Rect(100, 192, 300, 225)))
        fun rows(input: List<OcrLine>) = OfferCompletenessPolicy.awardRows(input, input.indices.toSet())
        assertEquals(listOf(0, 1), rows(lines))
        val interleaved = listOf(OcrLine("You won 85 off", Rect(60, 12, 450, 52)),
            OcrLine("Logo", Rect(5, 47, 50, 76)), OcrLine("on membership", Rect(65, 60, 335, 98)), lines.last())
        assertEquals(listOf(0, 2), rows(interleaved))
        assertTrue(rows(lines + lines.first()).isEmpty())
        assertTrue(rows(lines.take(2)).isEmpty())
        assertTrue(OfferCompletenessPolicy.awardRows(lines, setOf(1, 2)).isEmpty())
        assertTrue(rows(lines.take(2) + OcrLine("on large orders", Rect(30, 100, 290, 146))).isEmpty())
    }
}
