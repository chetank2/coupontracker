package com.example.coupontracker.domain.usecase

import com.example.coupontracker.data.local.CouponCandidateFieldEvidence
import com.example.coupontracker.data.model.Coupon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateFieldReviewPolicyTest {
    @Test fun onlySameSpanRereadsCanRefineAnUnconfirmedGridOption() {
        val raw = row("RAW_CROP_OCR", "Extra 9200 off\nSAND30", strategy = "candidate_crop_deterministic")
            .copy(ocrSpanIdsJson = """["a","b"]""")
        fun hint(field: String, value: String, id: String, strategy: String = "CROP_OCR_READING") =
            row(field, value, status = "REJECTED", reason = "CONFIRM_CROP_READING", strategy = strategy)
                .copy(ocrSpanIdsJson = """["$id"]""")
        val price = hint("OFFER", "Extra ₹200 off", "a", "VISUAL_AMOUNT_REREAD")
        val other = hint("CODE", "SAND3O", "b", "FOCUSED_CODE_OCR")
        val initial = listOf(raw, hint("OFFER", "Extra 9200 off", "a"), hint("CODE", "SAND30", "b"))
        val review = CandidateFieldReviewPolicy.derive(initial + other + price)
        assertNull(review.offer.prefill)
        assertNull(review.code.prefill)
        assertEquals("Extra ₹200 off", review.offer.suggestion)
        assertEquals(listOf("SAND30", "SAND3O"),
            (review.codeClass as CandidateCodeReviewClass.Disputed).alternatives.map { it.value })
        val stale = CandidateFieldReviewPolicy.derive(initial + other.copy(ocrSpanIdsJson = """["a"]""") +
            price.copy(candidateId = "peer"))
        assertEquals("SAND30", stale.code.suggestion)
        assertEquals("Extra 9200 off", stale.offer.suggestion)
    }

    @Test fun localReadingsRequireCurrentOwnedSpansAndAnExplicitChoice() {
        val raw = row("RAW_CROP_OCR", value = "North\nSpring sale").copy(ocrSpanIdsJson = """["a","b"]""")
        val hint = row("STORE", value = "North", status = "REJECTED", strategy = "CROP_OCR_READING",
            reason = "CONFIRM_CROP_READING").copy(ocrSpanIdsJson = """["a"]""")
        val field = CandidateFieldReviewPolicy.derive(listOf(raw, hint)).store
        assertEquals(FieldReviewLabel.CHECK_THIS, field.label)
        assertNull(field.prefill)
        assertEquals("North", field.suggestion)
        for (rows in listOf(listOf(hint), listOf(raw, raw, hint),
            listOf(raw, hint.copy(candidateId = "other")), listOf(raw, hint.copy(sessionId = "other")),
            listOf(raw, hint.copy(ocrSpanIdsJson = """["x"]""")), listOf(raw, hint.copy(source = "MODEL")),
            listOf(raw, hint, hint.copy(proposedValue = "Another")))) {
            assertNull(CandidateFieldReviewPolicy.derive(rows).store.suggestion)
        }
    }


    @Test
    fun `D002 disputed code lists both crop readings neutrally with no prefill`() {
        val review = CandidateFieldReviewPolicy.derive(
            listOf(
                row("STORE", value = "bbnow"),
                row("OFFER", status = "REJECTED", reason = "BLANK_OR_UNSUPPORTED"),
                row(
                    "OFFER",
                    value = "you won flat 150 off on orders above 400 on Bigbasket",
                    status = "REJECTED",
                    strategy = "PARSER",
                    reason = "NOT_SUPPORTED_BY_CROP"
                ),
                row("EXPIRY", value = "1746714999648"),
                row(
                    "CODE",
                    value = "BBNOWCRED3-GZGEZF7BAHEXFY",
                    status = "REJECTED",
                    strategy = "OCR_PRIMARY",
                    reason = "CODE_OCR_AMBIGUOUS_AFTER_ALTERNATE"
                ),
                row(
                    "CODE",
                    value = "BBNOWCRED3-GZGE7F7BAHEXFY",
                    status = "REJECTED",
                    strategy = "OCR_ALTERNATE",
                    reason = "CODE_OCR_AMBIGUOUS_AFTER_ALTERNATE"
                ),
                row("CODE", status = "REJECTED", reason = "BLANK_OR_UNSUPPORTED"),
                row("RAW_CROP_OCR", value = "bbnow you won flat 150 off")
            )
        )

        assertEquals(FieldReviewLabel.STRONG_MATCH, review.store.label)
        assertEquals("bbnow", review.store.prefill)
        assertEquals(FieldReviewLabel.CHECK_THIS, review.offer.label)
        assertNull(review.offer.prefill)
        assertEquals(FieldReviewLabel.STRONG_MATCH, review.expiry.label)
        assertEquals("1746714999648", review.expiry.prefill)
        assertEquals(FieldReviewLabel.CHECK_THIS, review.code.label)
        assertNull(review.code.prefill)
        val disputed = review.codeClass as CandidateCodeReviewClass.Disputed
        assertEquals(
            listOf("BBNOWCRED3-GZGE7F7BAHEXFY", "BBNOWCRED3-GZGEZF7BAHEXFY"),
            disputed.alternatives.map(CandidateCodeAlternative::value)
        )
        assertEquals(setOf("OCR_ALTERNATE"), disputed.alternatives[0].readingSources)
        assertEquals(setOf("OCR_PRIMARY"), disputed.alternatives[1].readingSources)
        assertFalse(review.expiryNotVisible)
    }

    @Test
    fun `one uncertain field leaves the other three strong`() {
        val review = CandidateFieldReviewPolicy.derive(
            listOf(
                row("STORE", value = "CRED"),
                row("OFFER", value = "Flat 80 off"),
                row("EXPIRY", value = "1746728999999"),
                row("CODE", value = "CredSBO", status = "REJECTED", strategy = "OCR_PRIMARY",
                    reason = "CODE_OCR_AMBIGUOUS_AFTER_ALTERNATE"),
                row("CODE", value = "CredS80", status = "REJECTED", strategy = "OCR_ALTERNATE",
                    reason = "CODE_OCR_AMBIGUOUS_AFTER_ALTERNATE")
            )
        )

        assertEquals(FieldReviewLabel.STRONG_MATCH, review.store.label)
        assertEquals(FieldReviewLabel.STRONG_MATCH, review.offer.label)
        assertEquals("Flat 80 off", review.offer.prefill)
        assertEquals(FieldReviewLabel.STRONG_MATCH, review.expiry.label)
        assertEquals(FieldReviewLabel.CHECK_THIS, review.code.label)
        assertEquals(
            listOf("CredS80", "CredSBO"),
            (review.codeClass as CandidateCodeReviewClass.Disputed).alternatives.map { it.value }
        )
    }

    @Test
    fun `hidden, confirmed no-code and unreadable code stay distinct`() {
        val base = listOf(row("STORE", value = "Merchant"), row("OFFER", value = "25% off"))
        val hidden = CandidateFieldReviewPolicy.derive(
            base + row("CODE", absence = Coupon.CodeState.NOT_VISIBLE, source = "VLM_VISUAL_STATE")
        )
        val noCode = CandidateFieldReviewPolicy.derive(
            base + row("CODE", absence = Coupon.CodeState.NO_CODE_NEEDED)
        )
        val unreadable = CandidateFieldReviewPolicy.derive(base)
        val ocrNotVisible = CandidateFieldReviewPolicy.derive(
            base + row("CODE", absence = Coupon.CodeState.NOT_VISIBLE, source = "OCR")
        )
        val rejectedVlmNotVisible = CandidateFieldReviewPolicy.derive(
            base + row(
                "CODE",
                absence = Coupon.CodeState.NOT_VISIBLE,
                source = "VLM_VISUAL_STATE",
                status = "REJECTED"
            )
        )

        assertEquals(CandidateCodeReviewClass.HiddenNotVisible, hidden.codeClass)
        assertEquals(FieldReviewLabel.STRONG_MATCH, hidden.code.label)
        assertEquals(CandidateCodeReviewClass.ConfirmedNoCode, noCode.codeClass)
        assertEquals(FieldReviewLabel.STRONG_MATCH, noCode.code.label)
        assertEquals(CandidateCodeReviewClass.Unreadable, unreadable.codeClass)
        assertEquals(FieldReviewLabel.COULDNT_READ, unreadable.code.label)
        assertEquals(CandidateCodeReviewClass.Unreadable, ocrNotVisible.codeClass)
        assertEquals(CandidateCodeReviewClass.Unreadable, rejectedVlmNotVisible.codeClass)
        listOf(hidden, noCode, unreadable).forEach { assertNull(it.code.prefill) }
    }

    @Test
    fun `readings plus an absence row is disputed and preselects nothing`() {
        val review = CandidateFieldReviewPolicy.derive(
            listOf(
                row("STORE", value = "Merchant"),
                row("OFFER", value = "25% off"),
                row("CODE", absence = Coupon.CodeState.NO_CODE_NEEDED),
                row("CODE", absence = Coupon.CodeState.NOT_VISIBLE, source = "VLM_VISUAL_STATE"),
                row("CODE", value = "SAVE25", status = "REJECTED", strategy = "OCR_PRIMARY",
                    reason = "CODE_OCR_AMBIGUOUS_AFTER_ALTERNATE")
            )
        )

        assertEquals(FieldReviewLabel.CHECK_THIS, review.code.label)
        assertNull(review.code.prefill)
        assertEquals(
            listOf(CandidateCodeAlternative("SAVE25", setOf("OCR_PRIMARY"))),
            (review.codeClass as CandidateCodeReviewClass.Disputed).alternatives
        )
    }

    @Test
    fun `typed expiry review reason is check this and no rows is couldn't read`() {
        listOf(
            "RELATIVE_EXPIRY_TIMESTAMP_WEAK",
            "EXPIRY_SIGNALS_CONFLICT",
            "ABSOLUTE_EXPIRY_PARSE_FAILED",
            "RELATIVE_HOURS_UNSUPPORTED"
        ).forEach { reason ->
            val review = CandidateFieldReviewPolicy.derive(
                listOf(row("EXPIRY", status = "REJECTED", strategy = "PARSER", reason = reason))
            )
            assertEquals(reason, FieldReviewLabel.CHECK_THIS, review.expiry.label)
            assertEquals(reason, review.expiry.reviewReason)
            assertNull(review.expiry.prefill)
        }
        val conflicted = CandidateFieldReviewPolicy.derive(
            listOf(
                row("EXPIRY", value = "1", status = "ACCEPTED"),
                row("EXPIRY", status = "REJECTED", reason = "CONFLICTING_OCR_PROPOSALS")
            )
        )
        assertEquals(FieldReviewLabel.CHECK_THIS, conflicted.expiry.label)
        assertNull(conflicted.expiry.prefill)

        val unsupportedOnly = CandidateFieldReviewPolicy.derive(
            listOf(
                row("EXPIRY", status = "REJECTED", reason = "NOT_SUPPORTED_BY_CROP"),
                row("EXPIRY", status = "REJECTED", reason = "BLANK_OR_UNSUPPORTED")
            )
        )
        assertEquals(FieldReviewLabel.COULDNT_READ, unsupportedOnly.expiry.label)

        val none = CandidateFieldReviewPolicy.derive(emptyList())
        assertEquals(FieldReviewLabel.COULDNT_READ, none.expiry.label)
        assertNull(none.expiry.reviewReason)
    }

    @Test
    fun `accepted VLM expiry not visible is a strong absence`() {
        val review = CandidateFieldReviewPolicy.derive(
            listOf(
                row(
                    "EXPIRY",
                    absence = Coupon.ExpiryState.NOT_VISIBLE,
                    source = "VLM_VISUAL_STATE"
                )
            )
        )
        val ocrAbsence = CandidateFieldReviewPolicy.derive(
            listOf(row("EXPIRY", absence = Coupon.ExpiryState.NOT_VISIBLE, source = "OCR"))
        )

        assertEquals(FieldReviewLabel.STRONG_MATCH, review.expiry.label)
        assertNull(review.expiry.prefill)
        assertTrue(review.expiryNotVisible)
        assertFalse(ocrAbsence.expiryNotVisible)
        assertEquals(FieldReviewLabel.COULDNT_READ, ocrAbsence.expiry.label)
    }

    @Test
    fun `VLM or truncated page readings are never offered`() {
        val review = CandidateFieldReviewPolicy.derive(
            listOf(
                row("CODE", value = "MODEL123", status = "REJECTED", source = "VLM_SPAN_ROLE",
                    strategy = "VLM_SPAN_ROLE"),
                row("CODE", value = "MODEL456", status = "REJECTED", strategy = "VLM_SPAN_ROLE"),
                row("CODE", value = "PAGE999", status = "REJECTED", strategy = "OCR_ALTERNATE",
                    reason = "TRUNCATED_PAGE_READ"),
                row("CODE", value = "PARSE77", status = "REJECTED", strategy = "PARSER")
            )
        )

        assertEquals(CandidateCodeReviewClass.Unreadable, review.codeClass)
        assertEquals(FieldReviewLabel.COULDNT_READ, review.code.label)
    }

    @Test
    fun `same reading from both passes is one choice with two sources`() {
        val review = CandidateFieldReviewPolicy.derive(
            listOf(
                row("CODE", value = "Save-50x", status = "REJECTED", strategy = "OCR_PRIMARY"),
                row("CODE", value = "Save-50x", status = "REJECTED", strategy = "OCR_ALTERNATE"),
                row("CODE", value = "SAVE-50X", status = "REJECTED", strategy = "OCR_ALTERNATE")
            )
        )

        assertEquals(
            listOf(
                CandidateCodeAlternative("SAVE-50X", setOf("OCR_ALTERNATE")),
                CandidateCodeAlternative("Save-50x", setOf("OCR_PRIMARY", "OCR_ALTERNATE"))
            ),
            (review.codeClass as CandidateCodeReviewClass.Disputed).alternatives
        )
    }

    @Test
    fun `missing required fields are couldn't read`() {
        val review = CandidateFieldReviewPolicy.derive(
            listOf(
                row("EXPIRY", value = "1746714999648"),
                row("CODE", value = "ABC123"),
                row("RAW_CROP_OCR", value = "ABC123")
            )
        )

        assertEquals(FieldReviewLabel.COULDNT_READ, review.store.label)
        assertNull(review.store.prefill)
        assertEquals(FieldReviewLabel.COULDNT_READ, review.offer.label)
        assertEquals(FieldReviewLabel.STRONG_MATCH, review.expiry.label)
        assertEquals(CandidateCodeReviewClass.Value("ABC123"), review.codeClass)
        assertEquals(FieldReviewLabel.STRONG_MATCH, review.code.label)
        assertEquals("ABC123", review.code.prefill)
    }

    @Test
    fun pointersNeedUserConfirmationAndNeverReplaceAcceptedValues() {
        val reading = row("STORE", "Sample", status = "REJECTED", strategy = "GEMMA_OCR_POINTER",
            reason = "CONFIRM_CROP_READING")
        val code = reading.copy(fieldType = "CODE")
        val hints = CandidateFieldReviewPolicy.derive(listOf(reading, code))
        assertNull(hints.store.prefill)
        assertEquals(FieldReviewLabel.CHECK_THIS, hints.store.label)
        assertEquals("Sample", hints.store.suggestion)
        assertNull(hints.code.prefill)
        assertEquals(CandidateCodeReviewClass.Unreadable, hints.codeClass)
        assertEquals("Sample", hints.code.suggestion)
        val accepted = CandidateFieldReviewPolicy.derive(listOf(reading, row("STORE", "Verified")))
        assertEquals("Verified", accepted.store.prefill)
        assertNull(accepted.store.suggestion)
        assertNull(CandidateFieldReviewPolicy.derive(listOf(reading, reading)).store.suggestion)
        assertNull(CandidateFieldReviewPolicy.derive(listOf(reading.copy(source = "MODEL"))).store.suggestion)
    }

    @Test fun textModelRequiresRejectedCropOcrAndConfirmation() {
        val pointer = row("CODE", "T7", status = "REJECTED", strategy = "MODEL_OCR_POINTER",
            reason = "CONFIRM_CROP_READING")
        val suggested = CandidateFieldReviewPolicy.derive(listOf(pointer)).code
        assertNull(suggested.prefill)
        assertEquals("T7", suggested.suggestion)
        for (wrong in listOf(pointer.copy(source = "MODEL"), pointer.copy(reason = null),
            pointer.copy(status = "OBSERVED"))) {
            assertNull(CandidateFieldReviewPolicy.derive(listOf(wrong)).code.suggestion)
        }
        val accepted = CandidateFieldReviewPolicy.derive(listOf(pointer, row("CODE", "ABC123")))
        assertEquals("ABC123", accepted.code.prefill)
        assertNull(accepted.code.suggestion)
    }

    @Test fun mixedLookalikesRequireConfirmationWithoutInventingAlternatives() {
        val reader = "candidate_crop_deterministic"
        listOf("XYO2", "XY0A", "X1AB", "IX23").forEach { code ->
            val raw = row("RAW_CROP_OCR", code, strategy = reader)
            val single = row("CODE", code, strategy = reader)
            val check = CandidateFieldReviewPolicy.derive(listOf(raw, single))
            assertEquals(FieldReviewLabel.CHECK_THIS, check.code.label)
            assertNull(check.code.prefill)
            assertEquals(listOf(code), (check.codeClass as CandidateCodeReviewClass.Disputed).alternatives.map { it.value })
            val verified = CandidateFieldReviewPolicy.derive(listOf(raw, single, row("CODE", code, strategy = "OCR_ALTERNATE")))
            assertEquals(code, verified.code.prefill)
        }
        listOf("BLUE", "23201", "F23GA").forEach { code ->
            val rows = listOf(row("RAW_CROP_OCR", code, strategy = reader), row("CODE", code, strategy = reader))
            assertEquals(code, CandidateFieldReviewPolicy.derive(rows).code.prefill)
        }
    }

    @Test fun captionNeedsAdjacentExactOfferAndCurrencyConflictOnlyWithholdsAnUnmarkedAmount() {
        val raw = row("RAW_CROP_OCR", "Arc\nARC\nSave 700", strategy = "candidate_crop_deterministic")
        val conflict = row("OFFER", "Save €900", status = "REJECTED", strategy = "PARSER")
        val rows = listOf(row("STORE", "Arc"), row("OFFER", "Save 700"), conflict)
        val uncertain = CandidateFieldReviewPolicy.derive(rows + raw)
        assertEquals("ARC", uncertain.store.prefill)
        assertEquals(FieldReviewLabel.CHECK_THIS, uncertain.store.label)
        assertNull(uncertain.offer.prefill)
        assertNull(uncertain.offer.suggestion)
        assertEquals(FieldReviewLabel.CHECK_THIS, uncertain.offer.label)
        assertEquals("Arc", CandidateFieldReviewPolicy.derive(rows + raw.copy(proposedValue = "ARC\nPanel\nSave 700")).store.prefill)
        assertEquals("Save 700", CandidateFieldReviewPolicy.derive(rows.dropLast(1) + raw).offer.prefill)
        listOf("Save £700", "Save 70%").forEach { text ->
            assertEquals(text, CandidateFieldReviewPolicy.derive(listOf(row("OFFER", text), raw, conflict)).offer.prefill)
        }
    }

    @Test fun focusedReadingsRequireCurrentCropAndRemainUnselected() {
        val strategy = "candidate_crop_deterministic"
        val original = "EXOI23"
        val raw = row("RAW_CROP_OCR", "Save 7250\n$original", strategy = strategy)
            .copy(ocrSpanIdsJson = """["offer", "code"]""")
        val base = listOf(raw, row("OFFER", "Save 7250"), row("CODE", original, strategy = strategy),
            row("OFFER", "Save ₹7250", status = "REJECTED", strategy = "PARSER"))
        val code = row("CODE", "EX0123", status = "REJECTED", strategy = "FOCUSED_CODE_OCR",
            reason = "CONFIRM_CROP_READING").copy(ocrSpanIdsJson = """["code"]""")
        val price = code.copy(fieldType = "OFFER", proposedValue = "Save ₹250",
            extractionStrategy = "VISUAL_AMOUNT_REREAD", ocrSpanIdsJson = """["offer"]""")
        fun readings(rows: List<CouponCandidateFieldEvidence>) =
            (CandidateFieldReviewPolicy.derive(rows).codeClass as CandidateCodeReviewClass.Disputed)
                .alternatives.map { it.value }
        val rows = base + code + price
        assertEquals(listOf(original, "EX0123"), readings(rows))
        val fields = CandidateFieldReviewPolicy.derive(rows)
        assertNull(fields.offer.prefill)
        assertNull(fields.code.prefill)
        assertEquals("Save ₹250", fields.offer.suggestion)
        listOf("[]", "{}", "broken", """[""]""", """["code", "stale"]""", """[2]""").forEach { ids ->
            assertEquals(listOf(original), readings(base + code.copy(ocrSpanIdsJson = ids)))
            assertNull(CandidateFieldReviewPolicy.derive(base + price.copy(ocrSpanIdsJson = ids)).offer.suggestion)
        }
        listOf(code.copy(sessionId = "old"), code.copy(candidateId = "neighbor"),
            code.copy(source = "MODEL"), code.copy(reason = null), code.copy(proposedValue = "EX012"),
            code.copy(proposedValue = "EX0124"), code.copy(proposedValue = original)).forEach {
            assertEquals(listOf(original), readings(base + it))
        }
        assertNull(CandidateFieldReviewPolicy.derive(rows + price.copy(proposedValue = "Save ₹7250")).offer.suggestion)
    }

    private var sequence = 0

    @Test fun orphanVisualRereadCannotSupplyAnOffer() {
        val hint = row("OFFER", "Save ₹200", status = "REJECTED", strategy = "VISUAL_AMOUNT_REREAD",
            reason = "CONFIRM_CROP_READING")
        val review = CandidateFieldReviewPolicy.derive(listOf(hint))
        assertNull(review.offer.suggestion)
        assertNull(review.offer.prefill)
        assertEquals(FieldReviewLabel.CHECK_THIS, review.offer.label)
        assertNull(CandidateFieldReviewPolicy.derive(listOf(hint.copy(fieldType = "STORE"))).store.suggestion)
        assertNull(CandidateFieldReviewPolicy.derive(listOf(hint, row("OFFER", "Locked"))).offer.suggestion)
    }

    @Test fun onlyOwnedPriceConflictsWithholdAnOffer() {
        fun derive(text: String, offer: String, ids: String = """["one"]"""): CandidateFieldReview {
            val raw = row("RAW_CROP_OCR", text, strategy = "candidate_crop_deterministic")
                .copy(ocrSpanIdsJson = """["one"]""")
            return CandidateFieldReviewPolicy.derive(listOf(raw,
                row("OFFER", offer, strategy = "PARSER").copy(ocrSpanIdsJson = ids))).offer
        }
        for ((text, offer) in listOf(
            "Flat 350/- off" to "Flat ₹350/- off", "45 back" to "55 back",
            "Save ₹30 off Min order: 60" to "Save ₹30 off Min order: ₹60",
            "Flat T250 off" to "Flat T250 off", "{200 off" to "{200 off"
        )) {
            assertEquals(FieldReviewLabel.CHECK_THIS, derive(text, offer).label)
            assertNull(derive(text, offer).prefill)
            assertEquals(offer, derive(text, offer, """["other"]""").prefill)
        }
        for (text in listOf("₹ 200 off", "₹100 off", "€250 off", "USD 20 off", "Rs. 150 off",
            "Get 45% off", "3 items", "Till 7 May", "Code X100", "40 off", "Save 125")) {
            assertEquals(text, derive(text, text).prefill)
        }
    }

    @Test fun splitMarkNeedsAJoinedRereadToDisplaceTheUnmarkedValue() {
        val ids = """["price", "off"]"""
        val base = listOf(row("RAW_CROP_OCR", "Flat R 90 off", strategy = "candidate_crop_deterministic"),
            row("OFFER", "Flat R 90 off", strategy = "ROLE_RESOLVER")).map { it.copy(ocrSpanIdsJson = ids) }
        val hint = row("OFFER", "Flat ₹90 off", status = "REJECTED", strategy = "VISUAL_AMOUNT_REREAD",
            reason = "CONFIRM_CROP_READING").copy(ocrSpanIdsJson = ids)
        val joined = CandidateFieldReviewPolicy.derive(base + hint).offer
        assertNull(joined.prefill)
        assertEquals("Flat ₹90 off", joined.suggestion)
        assertEquals(FieldReviewLabel.CHECK_THIS, joined.label)
        for (invalid in listOf(hint.copy(sessionId = "other"), hint.copy(candidateId = "peer"),
            hint.copy(ocrSpanIdsJson = """["not-owned"]"""))) {
            val original = CandidateFieldReviewPolicy.derive(base + invalid).offer
            assertEquals("Flat R 90 off", original.prefill)
            assertNull(original.suggestion)
        }
    }

    @Test fun independentlyOwnedStoreRowIsNotPartOfTheShorterOffer() {
        val ids = """["a","b"]"""
        val rows = listOf(
            row("RAW_CROP_OCR", "Shop\nFlat ₹20 off", strategy = "candidate_crop_deterministic"),
            row("STORE", "Shop"),
            row("OFFER", "Shop Flat ₹20 off", strategy = "PARSER"),
            row("OFFER", "Flat ₹20 off", status = "REJECTED", strategy = "ROLE_RESOLVER",
                reason = "SUPERSEDED_BY_AGREEMENT")
        ).map { it.copy(ocrSpanIdsJson = ids) }
        val review = CandidateFieldReviewPolicy.derive(rows)
        assertNull(review.offer.prefill)
        assertEquals("Shop", review.store.prefill)
        assertEquals("Shop Flat ₹20 off", CandidateFieldReviewPolicy.derive(rows.dropLast(1)).offer.prefill)
    }

    private fun merchant(
        text: String, store: String, peer: Boolean = false, stale: Boolean = false,
        duplicate: Boolean = false
    ): CandidateFieldReview {
        val raw = row("RAW_CROP_OCR", text, strategy = "candidate_crop_deterministic")
            .copy(ocrSpanIdsJson = """["header","amount"]""")
        val accepted = row("STORE", store, strategy = "PARSER").copy(
            candidateId = if (peer) "another" else raw.candidateId,
            ocrSpanIdsJson = if (stale) """["different"]""" else """["header"]"""
        )
        return CandidateFieldReviewPolicy.derive(listOfNotNull(raw, accepted, raw.takeIf { duplicate })).store
    }

    @Test fun repeatedLogoAndPrintedDomainRemainEditableHintsOnly() {
        for ((header, store, printed) in listOf(
            Triple("SABLE Sable Green Goods", "Sable", "Sable Green Goods"),
            Triple("oak.example|Cards & Gifts", "Cards", "oak.example Cards & Gifts"),
            Triple("oak.example | Mobile Services", "Mobile", "oak.example Mobile Services")
        )) {
            val text = "$header\nUp to ₹50 back"
            val review = merchant(text, store)
            assertEquals(FieldReviewLabel.CHECK_THIS, review.label)
            assertNull(review.prefill)
            assertEquals(printed, review.suggestion)
            for (stale in listOf(merchant(text, store, peer = true), merchant(text, store, stale = true),
                merchant(text, store, duplicate = true))) {
                assertEquals(store, stale.prefill)
                assertNull(stale.suggestion)
            }
        }
    }

    @Test fun logoNoiseAndSpendingConditionsCannotInventAName() {
        for ((header, store) in listOf(
            "SAaBLE Sable Green Goods" to "SAaBLE",
            "oakexample | Cards & Gifts" to "Min",
            "oak.example|Buy Now" to "Buy",
            "SABLE Sable Redeem Code" to "Sable"
        )) {
            val result = merchant("$header\nGet 40 off\nMin order: 180", store)
            assertEquals(FieldReviewLabel.CHECK_THIS, result.label)
            assertNull(result.prefill)
            assertNull(result.suggestion)
        }
    }

    @Test fun competingHeadersAfterTheOfferDoNotSupplyHints() {
        for (other in listOf("SABLE Sable Goods", "ELM Elm Co", "elm.example | Gift Cards")) {
            val review = merchant("SABLE Sable Goods\nGet 30 off\n$other", "Sable")
            assertNull(review.suggestion)
        }
    }

    @Test fun noJoiningCaptionsAcrossRowsOrOtherOffers() {
        for (header in listOf("SABLE\nSable Green Goods", "SABLE Sable Code9", "Sable Green Goods",
            "SABLE Sable Services\nSABLE Sable Services", "SABLE Sable Goods\n20% off\nOther")) {
            val review = merchant("$header\nGet 30 off", "Sable")
            assertEquals("Sable", review.prefill)
            assertNull(review.suggestion)
        }
    }

    private fun row(
        field: String,
        value: String? = null,
        absence: String? = null,
        source: String = "OCR",
        status: String = "ACCEPTED",
        strategy: String = "OCR_PRIMARY",
        reason: String? = null
    ) = CouponCandidateFieldEvidence(
        evidenceId = "e${sequence++}",
        sessionId = "session",
        candidateId = "candidate",
        fieldType = field,
        proposedValue = value,
        absenceState = absence,
        source = source,
        confidence = 0.8,
        extractionStrategy = strategy,
        status = status,
        reason = reason
    )

    @Test fun pairedIdentityPointersAreSuggestionsOnly() {
        val review = CandidateFieldReviewPolicy.derive(listOf(
            row("RAW_CROP_OCR", "Luna\nTravel kit\nFree shipping"),
            row("STORE", "Luna", status = "REJECTED", strategy = "GEMMA_OCR_POINTER", reason = "CONFIRM_CROP_READING"),
            row("OFFER", "Travel kit Free shipping", status = "REJECTED", strategy = "GEMMA_OCR_POINTER",
                reason = "CONFIRM_CROP_READING")
        ))
        assertEquals("Luna", review.store.suggestion)
        assertEquals("Travel kit Free shipping", review.offer.suggestion)
        for (field in listOf(review.store, review.offer)) {
            assertNull(field.prefill)
            assertEquals(FieldReviewLabel.CHECK_THIS, field.label)
        }
        assertEquals(CandidateCodeReviewClass.Unreadable, review.codeClass)
        assertFalse(review.expiryNotVisible)
    }

    @Test fun boxedCodeRequiresTheSameRawRowAndNeverInventsAnAlternative() {
        val raw = row("RAW_CROP_OCR", "Merchant\nXYZ013 O", strategy = "candidate_crop_deterministic")
            .copy(ocrSpanIdsJson = """["store","code"]""")
        val first = row("CODE", "XYZ013", status = "REJECTED", strategy = "HYBRID_CODE_TOKEN",
            reason = "CONFIRM_CROP_READING").copy(ocrSpanIdsJson = """["code"]""")
        val other = first.copy(proposedValue = "XYZOI3", extractionStrategy = "HYBRID_CODE_TESSERACT")
        fun values(vararg rows: CouponCandidateFieldEvidence): List<String> {
            val fields = CandidateFieldReviewPolicy.derive(rows.toList())
            assertNull(fields.code.prefill)
            return (fields.codeClass as? CandidateCodeReviewClass.Disputed)?.alternatives.orEmpty().map { it.value }
        }
        assertEquals(listOf("XYZ013", "XYZOI3"), values(raw, other, first, other))
        for (bad in listOf(other.copy(proposedValue = "XYZOI4"), other.copy(proposedValue = "XYZ0I 3"),
            other.copy(ocrSpanIdsJson = """["store"]"""), other.copy(sessionId = "old"),
            other.copy(candidateId = "peer"), other.copy(reason = null), other.copy(source = "MODEL"))) {
            assertEquals(listOf("XYZ013"), values(raw, first, bad))
        }
        assertTrue(values(raw, other).isEmpty())
        assertTrue(values(raw, first, first, other).isEmpty())
        for (bad in listOf(first.copy(ocrSpanIdsJson = """["store"]"""), first.copy(sessionId = "old"),
            first.copy(proposedValue = "XYZ013O"), first.copy(source = "MODEL"))) {
            assertTrue(values(raw, bad, other).isEmpty())
        }
    }

    @Test fun labelledCodeIsOnlyAnEditableLiteral() {
        val raw = row("RAW_CROP_OCR", "Merchant\nCode: ABZZ-0033 COPY", strategy = "candidate_crop_deterministic")
            .copy(ocrSpanIdsJson = """["title","token"]""")
        val extra = row("CODE", "ABZ7-0033", status = "REJECTED", strategy = "FOCUSED_CODE_OCR",
            reason = "CONFIRM_CROP_READING").copy(ocrSpanIdsJson = """["token"]""")
        fun read(vararg items: CouponCandidateFieldEvidence) = CandidateFieldReviewPolicy.derive(items.toList()).codeClass
        assertEquals(listOf("ABZZ-0033", "ABZ7-0033"),
            (read(raw, extra) as CandidateCodeReviewClass.Disputed).alternatives.map { it.value })
        assertEquals(1, (read(raw, extra.copy(candidateId = "foreign")) as CandidateCodeReviewClass.Disputed).alternatives.size)
        assertEquals(CandidateCodeReviewClass.Unreadable, read(raw.copy(proposedValue = "Code: ABC123\nCode: XY1223")))
        assertEquals(CandidateCodeReviewClass.Unreadable, read(raw.copy(proposedValue = "Merchant\nCode: ABZ- 123")))
        val letters = row("CODE", "ABC-DOO", strategy = "candidate_crop_deterministic")
        assertTrue(read(raw.copy(proposedValue = "Merchant\nCode: ABC-DOO"), letters) is CandidateCodeReviewClass.Disputed)
    }

    @Test fun ownedFooterCanSuggestALongerNameButCannotReplaceTheStore() {
        val store = row("STORE", "Nova").copy(ocrSpanIdsJson = """["a"]""")
        fun review(footer: String) = CandidateFieldReviewPolicy.derive(listOf(
            row("RAW_CROP_OCR", "Nova\nFlat 20% off\n$footer", strategy = "candidate_crop_deterministic")
                .copy(ocrSpanIdsJson = """["a","b","c"]"""), store)).store
        val words = row("RAW_CROP_OCR", "Nova\nFlat 20% off\nQ About Nova Leisure v", strategy = "candidate_crop_deterministic")
            .copy(ocrSpanIdsJson = """["a","b","c","d","e","f","g","h","i"]""")
        assertEquals("Nova Leisure", CandidateFieldReviewPolicy.derive(listOf(words, store)).store.suggestion)
        val check = review("Q About Nova Leisure v")
        assertEquals("Nova Leisure", check.suggestion)
        assertEquals(FieldReviewLabel.CHECK_THIS, check.label)
        assertNull(check.prefill)
        assertNull(review("About Nova Buy Now").suggestion)
        assertNull(review("About Other Leisure").suggestion)
    }

    @Test fun clockSuggestionCannotPrefillAnExpiry() {
        val raw = row("RAW_CROP_OCR", "Expires on 12 Jun, 2027, 11:59 PM", strategy = "candidate_crop_deterministic")
            .copy(ocrSpanIdsJson = """["clock"]""")
        val hint = row("EXPIRY", "1812844740000", status = "REJECTED", strategy = "CROP_OCR_READING",
            reason = "CONFIRM_CROP_READING").copy(ocrSpanIdsJson = """["clock"]""")
        val field = CandidateFieldReviewPolicy.derive(listOf(raw, hint)).expiry
        assertNull(field.prefill)
        assertEquals("1812844740000", field.suggestion)
        assertEquals(FieldReviewLabel.CHECK_THIS, field.label)
    }
}
