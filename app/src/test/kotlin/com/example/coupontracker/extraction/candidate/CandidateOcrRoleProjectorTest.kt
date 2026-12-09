package com.example.coupontracker.extraction.candidate

import android.graphics.Rect
import com.example.coupontracker.extraction.vision.VisionRoleSpanIds
import com.example.coupontracker.ocr.OcrTextSpan
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CandidateOcrRoleProjectorTest {
    @Test
    fun `field request aliases are deterministic visual order and hide durable IDs`() {
        val refs = listOf(
            CandidateOcrSpanRef("durable-bottom", "Code SAVE50", 10, 60, 140, 80),
            CandidateOcrSpanRef("durable-top", "Fresh|Mart\nStore", 10, 10, 150, 30)
        )

        val request = CandidateOcrRoleRequestFactory.create(refs)

        assertEquals(listOf("S1", "S2"), request.rows.map { it.alias })
        assertEquals("durable-top", request.rows[0].durableId)
        assertEquals("durable-bottom", request.rows[1].durableId)
        assertEquals("ALIASES:[\"S1\",\"S2\"]", request.allowlistText)
        assertTrue(request.promptText.startsWith(request.allowlistText + "\n"))
        assertTrue(request.promptText.contains("S1|10,10,150,30|Fresh Mart Store"))
        assertTrue(!request.promptText.contains("durable-"))
    }

    @Test
    fun `field request bounds complete rows while retaining visual coverage`() {
        val refs = (1..20).map { index ->
            CandidateOcrSpanRef(
                "s-c-crop-primary-$index",
                "Visible OCR row $index",
                10,
                index * 20,
                200,
                index * 20 + 18
            )
        }

        val request = CandidateOcrRoleRequestFactory.create(refs)

        assertTrue(request.rows.size <= 8)
        assertTrue(request.promptText.length <= 360)
        assertTrue(request.overflowed)
        assertTrue(!request.complete)
        assertEquals(refs.size, request.sourceSpanCount)
        assertEquals(refs.size - request.rows.size, request.omittedSpanCount)
        assertEquals(request.rows.indices.map { "S${it + 1}" }, request.rows.map { it.alias })
        assertEquals(refs.first().id, request.rows.first().durableId)
        assertEquals(refs.last().id, request.rows.last().durableId)
        assertTrue(request.promptText.lineSequence().drop(1).all { row ->
            row.matches(Regex("""S[1-9][0-9]*\|-?\d+,-?\d+,-?\d+,-?\d+\|[^\r\n]+"""))
        })
    }

    @Test
    fun `bounded field request retains a corroborated code between sampled rows`() {
        val refs = (0 until 20).map { index ->
            CandidateOcrSpanRef(
                "s-c-crop-primary-$index",
                if (index == 1) "Save-10" else "Visible OCR row $index",
                10, index * 20, 200, index * 20 + 18
            )
        }
        val request = CandidateOcrRoleRequestFactory.create(refs, exactCode = "Save-10")
        assertTrue(request.rows.any { it.durableId == refs[1].id })
        assertTrue(request.promptText.length <= 360)
        assertTrue(request.overflowed)
    }

    @Test
    fun `a grounded echo restores the store and amount using only transmitted OCR`() {
        val spans = listOf(
            CandidateOcrSpanRef("s-c-crop-primary-brand", "Example Store", 10, 5, 150, 25),
            CandidateOcrSpanRef("s-c-crop-primary-off", "OFF", 155, 39, 210, 60),
            CandidateOcrSpanRef("s-c-crop-primary-amount", "300", 90, 43, 150, 64),
            CandidateOcrSpanRef("s-c-crop-primary-code", "SAVE50", 10, 75, 90, 95)
        )
        val request = CandidateOcrRoleRequestFactory.create(spans, exactCode = "SAVE50")
        val selection = VisionRoleSpanIds(store = listOf("Example Store"), offer = listOf("₹300 OFF"), code = listOf("S4"))
        val resolved = request.restore(selection, allowGroundedEchoes = true) as CandidateRoleAliasDecision.Accepted
        val projection = CandidateOcrRoleProjector.project(resolved.durableSelection, spans, "s-c-crop")
            as CandidateRoleSelectionDecision.Accepted
        assertEquals("300 OFF", projection.projection.offer)
        assertEquals("SAVE50", projection.projection.code)
        assertTrue(request.restore(selection.copy(offer = listOf("₹500 OFF")), allowGroundedEchoes = true)
            is CandidateRoleAliasDecision.Rejected)
    }

    @Test
    fun `field response aliases restore durable ids before projection`() {
        val refs = fixture("Fresh Mart", "Flat 50 off", "Code SAVE50")
        val request = CandidateOcrRoleRequestFactory.create(refs)

        val restored = request.restore(
            VisionRoleSpanIds(store = listOf("S1"), offer = listOf("S2"), code = listOf("S3"))
        ) as CandidateRoleAliasDecision.Accepted
        val projection = CandidateOcrRoleProjector.project(
            restored.durableSelection,
            refs,
            "s-c-crop"
        ) as CandidateRoleSelectionDecision.Accepted

        assertEquals("Fresh Mart", projection.projection.store)
        assertEquals("Flat 50 off", projection.projection.offer)
        assertEquals("SAVE50", projection.projection.code)
        assertEquals(refs[2].id, restored.durableSelection.code.single())
    }

    @Test
    fun `unknown invalid duplicate and cross role aliases are rejected`() {
        val request = CandidateOcrRoleRequestFactory.create(
            fixture("Fresh Mart", "Flat 50 off", "Code SAVE50")
        )

        val unknown = request.restore(VisionRoleSpanIds(store = listOf("S99")))
        val invalid = request.restore(VisionRoleSpanIds(store = listOf("s1")))
        val duplicate = request.restore(VisionRoleSpanIds(store = listOf("S1", "S1")))
        val crossRole = request.restore(
            VisionRoleSpanIds(store = listOf("S1"), offer = listOf("S1"))
        )

        assertEquals("VLM_ROLE_UNKNOWN_ALIAS", (unknown as CandidateRoleAliasDecision.Rejected).reason)
        val invalidReason = (invalid as CandidateRoleAliasDecision.Rejected).reason
        assertTrue(invalidReason.startsWith("VLM_ROLE_ALIAS_INVALID:"))
        assertTrue(invalidReason.contains("lowercase=1"))
        assertTrue(invalidReason.contains("storeCount=1"))
        assertTrue(invalidReason.contains("transmitted=${request.rows.size}"))
        assertTrue(invalidReason.contains("omitted=${request.omittedSpanCount}"))
        assertTrue(!invalidReason.contains("s1"))
        assertEquals(
            "VLM_ROLE_ALIAS_DUPLICATE_OR_CROSS_ROLE",
            (duplicate as CandidateRoleAliasDecision.Rejected).reason
        )
        assertEquals(
            "VLM_ROLE_ALIAS_DUPLICATE_OR_CROSS_ROLE",
            (crossRole as CandidateRoleAliasDecision.Rejected).reason
        )
    }

    @Test
    fun `invalid aliases remain exact rejected with content free typed categories`() {
        val request = CandidateOcrRoleRequestFactory.create(
            fixture("Fresh Mart", "Flat 50 off", "Code SAVE50")
        )
        val cases = mapOf(
            " s1 " to "wrapped=1",
            "S01" to "leadingZero=1",
            "S1,S2" to "composite=1",
            "alias-private-value" to "other=1"
        )

        cases.forEach { (rawAlias, category) ->
            val result = request.restore(
                VisionRoleSpanIds(store = listOf(rawAlias))
            ) as CandidateRoleAliasDecision.Rejected

            assertTrue(result.reason.startsWith("VLM_ROLE_ALIAS_INVALID:"))
            assertTrue(result.reason.contains(category))
            assertTrue(result.reason.contains("storeCount=1"))
            assertTrue(result.reason.contains("offerCount=0"))
            assertTrue(!result.reason.contains(rawAlias))
            assertTrue(!result.reason.contains("private"))
        }
    }

    @Test
    fun `identical retry reuses immutable IDs while drift creates matching new IDs`() {
        val first = listOf(OcrTextSpan("PUMA", Rect(10, 20, 100, 40), 0.9f))
        val identical = listOf(OcrTextSpan(" PUMA ", Rect(10, 20, 100, 40), 0.7f))
        val drifted = listOf(OcrTextSpan("PUMA STORE", Rect(12, 20, 120, 42), 0.9f))

        val firstRefs = CandidateOcrSpanRefFactory.create("s-c-crop", "primary", first)
        val identicalRefs = CandidateOcrSpanRefFactory.create("s-c-crop", "primary", identical)
        val driftedRefs = CandidateOcrSpanRefFactory.create("s-c-crop", "primary", drifted)

        assertEquals(firstRefs.single().id, identicalRefs.single().id)
        assertNotEquals(firstRefs.single().id, driftedRefs.single().id)
        assertEquals("PUMA STORE", driftedRefs.single().text)
        assertEquals(12, driftedRefs.single().left)
        assertEquals(120, driftedRefs.single().right)
        val selected = CandidateOcrRoleProjector.project(
            VisionRoleSpanIds(store = listOf(driftedRefs.single().id)),
            driftedRefs,
            "s-c-crop"
        ) as CandidateRoleSelectionDecision.Accepted
        assertEquals("PUMA STORE", selected.projection.store)
    }

    @Test
    fun `alternate pass identity is separate and duplicate collisions are deterministic`() {
        val duplicate = OcrTextSpan("Offer", Rect(1, 2, 3, 4), 0.9f)
        val primary = CandidateOcrSpanRefFactory.create(
            "s-c-crop", "primary", listOf(duplicate, duplicate)
        )
        val alternate = CandidateOcrSpanRefFactory.create(
            "s-c-crop", "alternate", listOf(duplicate)
        )

        assertNotEquals(primary.first().id, alternate.single().id)
        assertTrue(primary[0].id.endsWith("-0"))
        assertTrue(primary[1].id.endsWith("-1"))
    }

    @Test
    fun `valid candidate local IDs project exact OCR text in visual order`() {
        val result = CandidateOcrRoleProjector.project(
            VisionRoleSpanIds(
                store = listOf("s-c-crop-0"),
                offer = listOf("s-c-crop-1"),
                code = listOf("s-c-crop-2")
            ),
            fixture("PUMA", "Upto 50% off plus extra 33% off", "Code KQSKLBLBIR"),
            "s-c-crop"
        ) as CandidateRoleSelectionDecision.Accepted

        assertEquals("PUMA", result.projection.store)
        assertEquals("Upto 50% off plus extra 33% off", result.projection.offer)
        assertEquals("KQSKLBLBIR", result.projection.code)
    }

    @Test
    fun `unknown and cross candidate IDs are rejected`() {
        val supplied = fixture("KAPIVA", "Upto 40% off", "Code KAPW1M3LAFAHSE")
        val unknown = CandidateOcrRoleProjector.project(
            VisionRoleSpanIds(store = listOf("s-c-crop-99")), supplied, "s-c-crop"
        ) as CandidateRoleSelectionDecision.Rejected
        val cross = CandidateOcrRoleProjector.project(
            VisionRoleSpanIds(store = listOf("s-other-crop-0")), supplied, "s-c-crop"
        ) as CandidateRoleSelectionDecision.Rejected

        assertEquals("VLM_ROLE_UNKNOWN_SPAN_ID", unknown.reason)
        assertEquals("VLM_ROLE_CROSS_CANDIDATE_ID", cross.reason)
    }

    @Test
    fun `one span cannot authorize conflicting coupon roles`() {
        val supplied = fixture("BOMBAY", "Flat 30% off", "Code BOMBAY30")
        val result = CandidateOcrRoleProjector.project(
            VisionRoleSpanIds(
                store = listOf("s-c-crop-0"),
                offer = listOf("s-c-crop-0")
            ),
            supplied,
            "s-c-crop"
        ) as CandidateRoleSelectionDecision.Rejected

        assertEquals("VLM_ROLE_DUPLICATE_CONFLICT", result.reason)
    }

    @Test
    fun `candidate namespace matching rejects prefix collisions`() {
        val supplied = listOf(
            CandidateOcrSpanRef("s-c-crop-10-primary-a-0", "PUMA", 0, 0, 10, 10)
        )

        val result = CandidateOcrRoleProjector.project(
            VisionRoleSpanIds(store = listOf(supplied.single().id)),
            supplied,
            "s-c-crop-1"
        ) as CandidateRoleSelectionDecision.Rejected

        assertEquals("VLM_ROLE_CROSS_CANDIDATE_ID", result.reason)
    }

    @Test
    fun `duplicate persisted span IDs cannot authorize a role`() {
        val span = CandidateOcrSpanRef("s-c-crop-primary-a-0", "PUMA", 0, 0, 10, 10)

        val result = CandidateOcrRoleProjector.project(
            VisionRoleSpanIds(store = listOf(span.id)),
            listOf(span, span.copy(text = "OTHER")),
            "s-c-crop"
        ) as CandidateRoleSelectionDecision.Rejected

        assertEquals("VLM_ROLE_DUPLICATE_SUPPLIED_ID", result.reason)
    }

    @Test
    fun `semantic fixtures remain generic span projection`() {
        listOf(
            Triple("PUMA", "Upto 50% off", "PUMA50"),
            Triple("BOMBAY", "Flat 30% off", "BOMBAY30"),
            Triple("KAPIVA", "Upto 40% off", "KAPIVA40")
        ).forEach { (store, offer, code) ->
            val decision = CandidateOcrRoleProjector.project(
                VisionRoleSpanIds(
                    store = listOf("s-c-crop-0"),
                    offer = listOf("s-c-crop-1"),
                    code = listOf("s-c-crop-2")
                ),
                fixture(store, offer, "Code $code"),
                "s-c-crop"
            )
            assertTrue(decision is CandidateRoleSelectionDecision.Accepted)
        }
    }

    private fun fixture(store: String, offer: String, code: String) = listOf(
        CandidateOcrSpanRef("s-c-crop-0", store, 10, 10, 200, 30),
        CandidateOcrSpanRef("s-c-crop-1", offer, 10, 40, 280, 65),
        CandidateOcrSpanRef("s-c-crop-2", code, 10, 75, 240, 100)
    )
}
