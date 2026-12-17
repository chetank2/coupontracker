package com.example.coupontracker.extraction.candidate

import android.graphics.Rect
import com.example.coupontracker.worker.recheckOwnership
import com.example.coupontracker.llm.gemma.GemmaVisionControl
import com.example.coupontracker.llm.gemma.GemmaVisionRuntime
import com.example.coupontracker.llm.gemma.GemmaVisionGateDecision
import com.example.coupontracker.llm.gemma.GemmaVisionRuntimeRecoveryPendingException
import io.mockk.every
import io.mockk.mockk
import com.example.couponprototype.*
import com.example.coupontracker.data.local.CouponCandidateBoundaryEvidence
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.model.CouponVisionModel
import com.example.coupontracker.model.VisionCapability
import com.example.coupontracker.model.VisionSelection
import com.example.coupontracker.worker.CandidateCropReadyAnalysis
import com.example.coupontracker.worker.CandidateCropReviewAnalysis
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class HybridCandidateAdapterTest {
    private val session = CouponProcessingSession(
        sessionId = "s", sourceType = "GALLERY", status = "EXTRACTING", pipelineVersion = "candidate-v2",
        configuredMode = "AUTHORITATIVE_REVIEW_ONLY", effectiveMode = "AUTHORITATIVE_REVIEW_ONLY",
        rolloutMode = "AUTHORITATIVE_REVIEW_ONLY", sourceWidth = 1000, sourceHeight = 1500,
        timestampSource = "MEDIASTORE_MEDIUM", captureTimestamp = 1_800_000_000_000, timestampConfidence = 0.7
    )
    private val candidate = CouponProcessingCandidate(
        "s", "r0-test", "EXTRACTING", "CARD", "COMPLETE",
        pixelLeft = 40, pixelTop = 100, pixelRight = 640, pixelBottom = 800,
        cropPixelLeft = 40, cropPixelTop = 100, cropPixelRight = 640, cropPixelBottom = 800,
        ownershipSource = HybridCandidateAdapter.SOURCE, boundaryValidated = true, ownershipAmbiguous = false,
        ownershipProofJson = """{"measurement":{"left":[40,100,41,800],"right":[639,100,640,800],
            "top":[40,100,640,101],"bottom":[40,799,640,800],"basis":"SURFACE_CLOSURE_VERIFIED"}}"""
    )
    private val edge = CouponCandidateBoundaryEvidence(
        "edge", "s", "r0-test", 0, "VISUAL_SURFACE", 0.04, 0.07, 0.64, 0.53, 40, 100, 640, 800, 1.0, "ACCEPTED"
    )
    private val proposal get() = HybridCandidateAdapter.persistedProposal(candidate, session, edge)
    private fun line(text: String, y: Int) = OcrLine(text, Rect(45, y, 440, y + 35))
    private val lines = listOf(line("Sample Shop", 40), line("20% off", 100), line("Expires in 2 hours", 230), line("Use now", 300))
    private fun known(i: Int) = FieldDiagnostic(FieldDiagnosticState.SUPPORTED, lines[i].text, evidence = listOf(
        OcrEvidenceRef(OcrEvidenceKind.MLKIT_LINE, lines[i].text, lines[i].bounds, i)
    ))
    private val unknown = FieldDiagnostic(FieldDiagnosticState.UNRESOLVED,
        failure = FieldFailureReason.STORE_AMBIGUOUS)
    private val row get() = CandidateResult(proposal, CandidateFieldDiagnostics(
        unknown, known(1), known(2), FieldDiagnostic(FieldDiagnosticState.NO_VALUE_EMITTED,
            evidence = known(3).evidence), FieldParseResult(),
        RedeemCodeState.NOT_VISIBLE, "Use now"
    ), OcrRead("mlkit", lines), OcrRead("tess", lines))

    @Test fun recoveredPriceNeedsTheObservedGlyphAndMatchingWholeNumber() {
        val body = line("You won 250 off", 100)
        val printed = "You won ₹250 off"
        val number = OcrLine("§250", Rect(160, 100, 250, 135))
        val evidence = listOf(
            OcrEvidenceRef(OcrEvidenceKind.MLKIT_LINE, body.text, body.bounds, 0),
            OcrEvidenceRef(OcrEvidenceKind.PIXEL_CURRENCY_RECOVERY, bounds = Rect(165, 105, 182, 129)),
            OcrEvidenceRef(OcrEvidenceKind.TESSERACT_LINE, number.text, number.bounds, 0)
        )
        fun proven(value: String = printed, refs: List<OcrEvidenceRef> = evidence, observed: OcrLine = number): Boolean {
            val result = row.copy(mlkit = OcrRead(CropOcr.MLKIT_ID, listOf(body)),
                tesseract = OcrRead(CropOcr.TESSERACT_ID, listOf(observed)),
                diagnostics = row.diagnostics.copy(description = FieldDiagnostic(
                    FieldDiagnosticState.SUPPORTED, value, evidence = refs)))
            return HybridCandidateAdapter.recoveredPrice(result, listOf(0), value)
        }
        assertTrue(proven())
        assertFalse(proven("You won ₹280 off"))
        assertFalse(proven(refs = evidence.dropLast(1)))
        assertFalse(proven(observed = number.copy(text = "§255")))
        assertFalse(proven(refs = evidence + evidence[1]))
    }

    @Test fun labelledCodeCanOnlySuggestAnObservedSameTokenAlternative() = runTest {
        val bounds = Rect(160, 300, 340, 335)
        val local = lines.take(3) + line("Code: ABCZ-123", 300).copy(tokens = listOf(OcrToken("ABCZ-123", bounds)))
        val input = row.copy(mlkit = OcrRead("mlkit", local),
            tesseract = OcrRead(CropOcr.TESSERACT_ID, listOf(OcrLine("ABC7-123", bounds))),
            diagnostics = row.diagnostics.copy(redeemCode = unknown, redeemCodeState = null, redeemCodeEvidenceText = null))
        val focused = HybridCandidateAdapter.project(input.copy(tesseract = OcrRead("tess", emptyList())),
            session, "review", singleCard = true, readCode = { box, token ->
                assertEquals("ABCZ-123", token)
                assertEquals(bounds, box)
                listOf("ABC7-123", "ABC7-125", "ABCZ-123")
            }) { null } as CandidateCropReadyAnalysis
        assertEquals("ABC7-123", focused.reviewReadings.single { it.focusedCode }.text)
        assertFalse(focused.codeSupported)
        val result = HybridCandidateAdapter.project(input, session, "crop", singleCard = true) { null } as CandidateCropReadyAnalysis
        assertNull(result.code)
        assertEquals("ABC7-123", result.reviewReadings.single { it.focusedCode }.text)
    }

    @Test fun textChoiceHasPriorityAndUnsupportedVisionNeverFallsBack() {
        assertEquals(FieldReader.GEMMA_VISION, FieldReader.choose(false, VisionSelection()))
        assertEquals(FieldReader.UNSUPPORTED, FieldReader.choose(false, VisionSelection(broken = true)))
        for ((role, expected) in mapOf(
            VisionCapability.OFFER_ONLY to FieldReader.OFFER_LINE, VisionCapability.LAYOUT to FieldReader.UNSUPPORTED,
            VisionCapability.FIELDS to FieldReader.SELECTED_VISION, VisionCapability.LAYOUT_AND_FIELDS to FieldReader.SELECTED_VISION
        )) {
            val choice = VisionSelection(CouponVisionModel("a".repeat(64) + ".litertlm", 12, role, true))
            assertEquals(FieldReader.SELECTED_TEXT, FieldReader.choose(true, choice))
            assertEquals(expected, FieldReader.choose(false, choice))
        }
    }

    @Test fun imageOnlyOfferUsesContainedOcrForConfirmationAndNeverAssignsTheOffer() = runTest {
        val ticket = listOf(line("Nova", 2), line("Nova", 46), line("20% off", 140), lines[2], lines[3])
        val primary = OcrRead("mlkit", ticket)
        val secondary = OcrRead("tess", ticket.map { if (it.text == "20% off") line("20% OFF", 140) else it })
        val diagnostics = CandidateCropFieldParser.diagnostics(primary, secondary, 600, cropHeight = 700)
        val input = CandidateResult(proposal, diagnostics, primary, secondary)
        assertEquals(diagnostics.store.failure.toString(), "Nova", diagnostics.store.value)
        for (response in listOf("20% off", "20% off Sample Shop", "10% off")) {
            var calls = 0
            val result = HybridCandidateAdapter.project(input, session, "crop", FieldReader.OFFER_LINE) { request ->
                calls++
                assertEquals(CouponFieldHarness.OFFER_PROMPT, request.prompt)
                assertEquals(FieldReply.OFFER_LINE, request.format)
                response
            } as CandidateCropReadyAnalysis
            assertEquals(diagnostics.description.failure.toString(), 1, calls)
            assertFalse(result.offerSupported)
            assertTrue(result.offerText.isEmpty())
            if (response == "20% off") {
                val pointer = result.reviewReadings.single { it.reader != null }
                assertEquals(FieldReader.OFFER_LINE, pointer.reader)
                assertEquals(listOf(result.ocrSpanIds[2]), pointer.spanIds)
                assertEquals(lines[1].text, pointer.text)
            } else assertTrue(result.reviewReadings.none { it.reader != null })
        }
    }

    @Test fun multilineDisputeNeedsAllPricesAndIndependentIdentity() = runTest {
        val body = listOf(
            line("Expires in 5 days", 5),
            OcrLine("Nova audio worth 4500", Rect(100, 130, 520, 160)),
            OcrLine("NOVA", Rect(20, 150, 90, 172)),
            OcrLine("now 7250", Rect(100, 170, 380, 198)),
            line("Nova ★ 4.31", 220),
            line("Code: TESTME", 275),
            line("Use now", 330)
        )
        val witnesses = listOf(
            OcrLine("Nova audio worth", Rect(100, 130, 390, 160)),
            OcrLine("£6500", Rect(400, 130, 520, 160)),
            OcrLine("now", Rect(100, 170, 195, 198)),
            OcrLine("¥250", Rect(208, 170, 380, 198)),
            OcrLine("Nova", Rect(45, 220, 115, 253))
        )
        val unavailable = unknown.copy(failure = FieldFailureReason.STORE_ANCHOR_MISSING)
        val initial = row.diagnostics.copy(
            store = unavailable, description = unknown.copy(failure = FieldFailureReason.DESCRIPTION_MISSING),
            redeemCode = known(1), redeemCodeState = null, redeemCodeEvidenceText = null
        )
        val primary = OcrRead("primary", body)
        val secondary = OcrRead("secondary", witnesses)
        val disputed = CandidateCropFieldParser.amountReviewDescription(primary, secondary, initial, 600, 500)
        assertNotNull(disputed.description.amountDispute)
        fun resolve(read: OcrRead) = CandidateCropFieldParser.recoverDisputedOfferIdentity(primary, read, disputed)
        val result = resolve(secondary)
        assertEquals("Nova", result.store.value)
        assertNull(result.description.value)
        assertNull(resolve(OcrRead("secondary", witnesses.dropLast(1))).store.value)
        assertNull(resolve(OcrRead("secondary", witnesses + witnesses.last())).store.value)
        val input = CandidateResult(proposal, result, primary, secondary)
        suspend fun offer(second: String?) = CouponFieldHarness.visualOffer(input) { slot ->
            val text = if (slot.slot == 1) "4500" else second
            text?.let { OcrEvidenceRef(OcrEvidenceKind.TESSERACT_LINE, it, slot.amountBounds) }
        }
        assertEquals("Nova audio worth ₹4500 now ₹250", offer("250"))
        assertNull(offer(null))
        assertNull(offer("251"))
        assertNull(CouponFieldHarness.visualOffer(input) { slot ->
            OcrEvidenceRef(OcrEvidenceKind.TESSERACT_LINE, "3500", slot.amountBounds)
        })
    }

    @Test fun onlyAnUncorroboratedSecondaryPrefixCanReachReview() {
        val box = Rect(4, 5, 70, 52)
        fun slot(primary: String, alternate: String) = DisputedAmount(
            1, AmountDisputeKind.CURRENCY_UNPROVEN, box, box,
            listOf(CodeDisputeRead("MLKIT", primary), CodeDisputeRead("TESSERACT", alternate)),
            listOf("", "$", "₹"), "83", emptyList()
        )
        assertTrue(HybridCandidateAdapter.reviewableCurrency(slot("83", "$83")))
        assertFalse(HybridCandidateAdapter.reviewableCurrency(slot("$83", "$83")))
        assertFalse(HybridCandidateAdapter.reviewableCurrency(slot("783", "$83")))
        assertFalse(HybridCandidateAdapter.reviewableCurrency(slot("83", "$85")))
        assertFalse(HybridCandidateAdapter.reviewableCurrency(slot("83", "83")))
    }

    @Test fun priceSuggestionPreservesRawSpansWithoutCallingEitherModel() = runTest {
        val raw = line("Save 7200", 100)
        val ref = OcrEvidenceRef(OcrEvidenceKind.MLKIT_LINE, raw.text, raw.bounds, 1)
        val dispute = unknown.copy(failure = FieldFailureReason.DESCRIPTION_CURRENCY_UNREAD, evidence = listOf(
            ref, OcrEvidenceRef(OcrEvidenceKind.PIXEL_CURRENCY_VETO, bounds = raw.bounds)
        ))
        val actual = lines.toMutableList().apply { set(1, raw) }
        val native = listOf(OcrLine("Save", Rect(45,100,150,135)), OcrLine("#200", Rect(180,100,300,135)))
        val input = row.copy(diagnostics = row.diagnostics.copy(store = known(0), description = dispute),
            mlkit = OcrRead("mlkit", actual), tesseract = OcrRead("tess", native))
        val stale = input.copy(mlkit = OcrRead("mlkit", lines))
        val different = input.copy(tesseract = OcrRead("tess", native.drop(1)))
        for (invalid in listOf(stale, different)) {
            assertNull(CouponFieldHarness.visualOffer(invalid) { error("Mismatched source") })
        }
        assertNull(CouponFieldHarness.visualOffer(input) {
            OcrEvidenceRef(OcrEvidenceKind.TESSERACT_LINE, "200", Rect(0, 0, 45, 20))
        })
        for (reader in FieldReader.values()) {
            var providerCalls = 0
            val result = HybridCandidateAdapter.project(input, session, "visual", reader, provePrice = { slot ->
                OcrEvidenceRef(OcrEvidenceKind.TESSERACT_LINE, "200", slot.amountBounds)
            }) { providerCalls++; null } as CandidateCropReadyAnalysis
            assertEquals("Locked or disputed fields must not reach the model", 0, providerCalls)
            assertFalse(result.offerSupported)
            assertTrue(result.offerText.isEmpty())
            val offer = result.reviewReadings.single { it.visualAmount }
            assertEquals("Save ₹200", offer.text)
            assertEquals(listOf(result.ocrSpanIds[1]), offer.spanIds)
            assertEquals(raw.text, result.spanRefs[1].text)
            assertNull(offer.reader)
        }
    }

    @Test fun offerReviewLabelsUnresolvedRolesTogetherAndNeverAcceptsModelDigits() = runTest {
        val text = "You won Bright bonus worth 250"
        val raw = line(text, 100).copy(tokens = listOf(OcrToken("250", Rect(360, 100, 440, 135))))
        val caption = line("Bright 4.5", 155)
        val rows = listOf(raw, caption, lines[2], line("Code: SAMPLE", 300))
        val store = FieldDiagnostic(FieldDiagnosticState.SUPPORTED, "Bright", evidence = listOf(
            OcrEvidenceRef(OcrEvidenceKind.MLKIT_LINE, caption.text, caption.bounds, 1)))
        val description = unknown.copy(failure = FieldFailureReason.DESCRIPTION_CURRENCY_UNREAD,
            evidence = listOf(OcrEvidenceRef(OcrEvidenceKind.MLKIT_LINE, text, raw.bounds, 0)))
        val candidate = row.copy(mlkit = OcrRead("mlkit", rows), tesseract = OcrRead("tess", rows),
            diagnostics = row.diagnostics.copy(store = store, description = description, redeemCode = unknown,
                redeemCodeState = null, redeemCodeEvidenceText = null))
        for (proof in listOf(null, "₹250", "₹275")) {
            var calls = 0
            val analysis = HybridCandidateAdapter.project(candidate, session, "review", singleCard = true,
                readAmount = { _, _ -> proof }) {
                calls++
                assertFalse(it.prompt.contains("Expires in"))
                assertTrue(it.prompt.contains("description, redeem_code"))
                """{"description":["A"],"redeem_code":["B"]}"""
            } as CandidateCropReadyAnalysis
            assertEquals(1, calls)
            assertFalse(analysis.offerSupported)
            assertEquals("Code: SAMPLE", analysis.reviewReadings.single { it.field == "CODE" }.text)
            val offer = analysis.reviewReadings.singleOrNull { it.visualAmount }
            if (proof == "₹250") {
                assertEquals("You won Bright bonus worth ₹250", offer?.text)
                assertEquals(listOf(analysis.ocrSpanIds.first()), offer?.spanIds)
            } else assertTrue(analysis.reviewReadings.none { it.field == "OFFER" })
        }
    }

    @Test fun onlySideBySideControlsCanBeDropped() {
        val bounds = Rect(0, 0, 850, 300)
        val controls = listOf(
            OcrLine("Details", Rect(20, 70, 190, 101)),
            OcrLine("Use now", Rect(260, 72, 520, 99))
        )
        assertTrue(CandidateCropFieldParser.footerOnly(bounds, controls))
        assertFalse(CandidateCropFieldParser.footerOnly(bounds, controls + line("Extra detail", 150)))
        assertFalse(CandidateCropFieldParser.footerOnly(bounds, controls.take(1) + line("Use now", 145)))
        assertFalse(CandidateCropFieldParser.footerOnly(bounds, controls.take(1) + line("Use now", 70)))
    }

    @Test fun strongTypedBoundaryAndCurrentRevisionRequired() {
        assertTrue(proposal.fieldStageAuthorized)
        assertEquals(Rect(40, 100, 41, 800), proposal.closure?.left)
        listOf(candidate.copy(ownershipAmbiguous = true), candidate.copy(pixelTop = 101),
            candidate.copy(cropPixelTop = 99), candidate.copy(sessionId = "different"),
            candidate.copy(layoutRevision = 1), candidate.copy(completeness = "OCCLUDED"),
            candidate.copy(ownershipSource = "NONE"), candidate.copy(boundaryValidated = false)
        ).forEach { other ->
            assertThrows(IllegalArgumentException::class.java) {
                HybridCandidateAdapter.persistedProposal(other, session, edge)
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            HybridCandidateAdapter.persistedProposal(candidate, session, edge.copy(status = "OBSERVED"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            HybridCandidateAdapter.persistedProposal(candidate, session.copy(rolloutMode = "SHADOW"), edge)
        }
    }

    @Test fun modelCanOnlySuggestOcrIdsAndWeakTimestampsNeverResolve() = runTest {
        val a = HybridCandidateAdapter.project(row, session, "local") {
            """{"store":["test:0"]}"""
        } as CandidateCropReadyAnalysis
        assertFalse(a.storeSupported)
        assertEquals("20% off", a.offerText)
        assertEquals(session.captureTimestamp!! + 7_200_000L, a.info.expiryDate?.time)
        val hint = a.reviewReadings.single { it.field == "STORE" }
        assertEquals("Sample Shop", hint.text)
        assertEquals(listOf(a.ocrSpanIds.first()), hint.spanIds)
        assertFalse(a.noCodeGrounded)
        val weak = HybridCandidateAdapter.project(row, session.copy(timestampSource = "IMPORT_TIME_LOW"), "local") {
            """{"store":["foreign:0"]}"""
        } as CandidateCropReadyAnalysis
        assertNull(weak.info.expiryDate)
        assertFalse(weak.expirySupported)
        assertEquals("Expires in 2 hours", weak.reviewReadings.single().text)
    }

    @Test fun customModelProposesOnlyInCropIdsForUncertainFields() = runTest {
        for (reply in listOf("""{"store":["foreign:0"]}""", """{"store":["invented"]}""",
            """{"description":["test:1"]}""", "not JSON", null)) {
            val result = HybridCandidateAdapter.project(row, session, "id", FieldReader.SELECTED_TEXT) { reply }
                as CandidateCropReadyAnalysis
            assertTrue(result.reviewReadings.none { it.reader == FieldReader.SELECTED_TEXT })
            assertFalse(result.storeSupported)
            assertEquals("20% off", result.offerText)
        }
        val result = HybridCandidateAdapter.project(row, session, "id", FieldReader.SELECTED_TEXT) {
            assertTrue(it.prompt.contains("1. \"Sample Shop\""))
            "1"
        } as CandidateCropReadyAnalysis
        assertEquals("Sample Shop", result.reviewReadings.single { it.reader == FieldReader.SELECTED_TEXT }.text)
        assertFalse(result.storeSupported)
        HybridCandidateAdapter.project(row.copy(diagnostics = row.diagnostics.copy(store = known(0))),
            session, "id", FieldReader.SELECTED_TEXT) { error("Resolved crop must skip text inference") }
    }

    @Test fun ordinaryLabelsRequireANonblankContainedUnlockedLine() = runTest {
        val complete = row.copy(diagnostics = row.diagnostics.copy(store = known(0)))
        val clipped = lines[0].copy(bounds = Rect(-1, 40, 440, 75))
        val blank = lines[0].copy(text = "  ")
        for (reader in FieldReader.values()) {
            for (input in listOf(complete, row.copy(mlkit = OcrRead("mlkit", listOf(clipped) + lines.drop(1))),
                row.copy(mlkit = OcrRead("mlkit", listOf(blank) + lines.drop(1))))) {
                var calls = 0
                val result = HybridCandidateAdapter.project(input, session, "local", reader) {
                    calls++
                    null
                } as CandidateCropReadyAnalysis
                assertEquals(reader.name, 0, calls)
                assertTrue(result.reviewReadings.none { it.reader != null })
                assertEquals(lines[1].text, result.offerText)
            }
        }
        for (reader in listOf(FieldReader.GEMMA_VISION, FieldReader.SELECTED_VISION, FieldReader.SELECTED_TEXT)) {
            var calls = 0
            val result = HybridCandidateAdapter.project(row, session, "local", reader) {
                calls++
                if (reader == FieldReader.SELECTED_TEXT) "1" else """{"store":["test:0"]}"""
            } as CandidateCropReadyAnalysis
            assertEquals(1, calls)
            val hint = result.reviewReadings.single { it.reader == reader }
            assertEquals(listOf(result.ocrSpanIds.first()), hint.spanIds)
            assertFalse(result.storeSupported)
        }
    }

    @Test fun identityProviderFailureCannotInventLocalEvidenceAndCancellationPropagates() = runTest {
        var calls = 0
        val unavailable = HybridCandidateAdapter.project(unfamiliar, session, "local", singleCard = true) {
            calls++
            error("Unavailable")
        }
        assertEquals(1, calls)
        assertTrue(unavailable is CandidateCropReviewAnalysis)
        val cancelled = runCatching {
            HybridCandidateAdapter.project(unfamiliar, session, "local", singleCard = true) {
                calls++
                throw java.util.concurrent.CancellationException()
            }
        }
        assertTrue(cancelled.exceptionOrNull() is java.util.concurrent.CancellationException)
        assertEquals(2, calls)
    }

    @Test fun lockedOfferAndExpiryCannotBeReusedAsMerchant() = runTest {
        for (choice in listOf("2", "3", "4")) {
            val result = HybridCandidateAdapter.project(row, session, "local", FieldReader.SELECTED_TEXT) {
                choice
            } as CandidateCropReadyAnalysis
            assertTrue(result.reviewReadings.none { it.field == "STORE" })
            assertEquals("20% off", result.offerText)
        }
    }

    @Test fun siblingCropsKeepDistinctPointersAfterAFieldFails() = runTest {
        for ((i, name) in listOf("First Shop", "Second Shop").withIndex()) {
            val local = listOf(line(name, 40)) + lines.drop(1)
            val input = row.copy(
                proposal = proposal.copy(id = "crop$i"),
                diagnostics = row.diagnostics.copy(expiry = unknown),
                mlkit = OcrRead("mlkit", local), tesseract = OcrRead("tess", local)
            )
            var calls = 0
            val result = HybridCandidateAdapter.project(input, session, "crop$i", FieldReader.SELECTED_TEXT) {
                assertTrue(it.prompt.contains(name))
                calls++
                if ("store name" in it.prompt) {
                    if (i == 0) error("First crop store failed")
                    "1"
                } else "3"
            } as CandidateCropReadyAnalysis
            assertEquals(2, calls)
            assertEquals("20% off", result.offerText)
            assertFalse(result.storeSupported || result.expirySupported)
            val notes = result.reviewReadings
            assertEquals(if (i == 0) null else name, notes.singleOrNull { it.field == "STORE" }?.text)
            assertEquals("Expires in 2 hours", notes.single { it.field == "EXPIRY" }.text)
            assertTrue(notes.flatMap { it.spanIds }.all { it in result.ocrSpanIds && it.contains("crop$i") })
        }
    }

    @Test fun noIdentityAndMultipleOffersAreRejectedBeforeModel() = runTest {
        val mixed = row.copy(mlkit = OcrRead("mlkit", listOf(
            line("Save 20% today", 80), line("Code: FIRST20", 120),
            line("Free delivery offer", 480), line("Code: SECOND22", 520)
        )))
        val noIdentity = row.copy(diagnostics = row.diagnostics.copy(description = unknown))
        for (input in listOf(mixed, noIdentity)) {
            assertTrue(HybridCandidateAdapter.project(input, session, "local") {
                fail("Unexpected inference")
                null
            } is CandidateCropReviewAnalysis)
        }
    }

    private val unfamiliar get() = row.copy(
        mlkit = OcrRead("mlkit", listOf(line("aurora", 40), line("Studio 2 Essentials", 170),
            line("Complimentary personal styling", 215), line("NORTH83 ▢", 340), line("Claim now", 420))),
        diagnostics = CandidateFieldDiagnostics(
            unknown, unknown.copy(failure = FieldFailureReason.DESCRIPTION_MISSING),
            FieldDiagnostic(FieldDiagnosticState.NO_VALUE_EMITTED),
            unknown.copy(failure = FieldFailureReason.CODE_UNREADABLE), FieldParseResult()
        )
    )
    private val valid = """{"store":["A"],"description":["B","C"]}"""
    private val both = """{"store":["test:0"],"description":["test:1","test:2"]}"""

    @Test fun oneOwnedUnfamiliarCardGetsEditableReadingsOnly() = runTest {
        val input = unfamiliar
        val supportedCode = FieldDiagnostic(FieldDiagnosticState.SUPPORTED, "NORTH83", evidence = listOf(
            OcrEvidenceRef(OcrEvidenceKind.MLKIT_LINE, "NORTH83 ▢", input.mlkit.lines[3].bounds, 3)
        ))
        for (reader in listOf(FieldReader.GEMMA_VISION, FieldReader.SELECTED_VISION)) {
            for (code in listOf(input.diagnostics.redeemCode, supportedCode)) {
                var calls = 0
                val result = HybridCandidateAdapter.project(input.copy(diagnostics = input.diagnostics.copy(redeemCode = code)),
                    session, "scoped", reader, singleCard = true) { request ->
                    calls++
                    assertEquals(FieldReply.JSON, request.format)
                    assertEquals(reader == FieldReader.SELECTED_VISION, request.prompt.contains("test:2"))
                    assertFalse(request.prompt.contains("NORTH83") || request.prompt.contains("Claim now"))
                    if (reader == FieldReader.GEMMA_VISION) valid else both
                } as CandidateCropReadyAnalysis
                assertEquals(1, calls)
                assertTrue(result.reviewReadings.all { it.reader == reader })
                assertEquals(listOf("aurora", "Studio 2 Essentials Complimentary personal styling"),
                    result.reviewReadings.map { it.text })
                assertEquals(result.ocrSpanIds.take(3), result.reviewReadings.flatMap { it.spanIds })
                assertFalse(result.completeMeasuredFields || result.storeSupported || result.offerSupported ||
                    result.expirySupported || result.noCodeGrounded || result.codeSupported)
                assertTrue(result.info.storeName.isBlank() && result.offerText.isBlank())
                assertNull(result.code)
                assertEquals(5, result.spans.size)
            }
        }
    }

    @Test fun unownedClippedMixedAndUncorroboratedCardsNeverAskForIdentity() = runTest {
        val input = unfamiliar
        val lines = input.mlkit.lines
        fun change(i: Int, value: String) = input.copy(mlkit = OcrRead("a",
            lines.mapIndexed { n, l -> if (i == n) l.copy(text = value) else l }))
        val bad = listOf(
            change(4, "Use now"), change(4, "Sign in"), change(2, "Enter phone number"),
            change(2, "NORTH42"), change(3, "unreadable"), change(1, "Claim now"),
            change(2, "Studio 2 Essentials"), change(0, "Expires today"),
            input.copy(mlkit = OcrRead("a", lines + line("Redeem now", 520))),
            input.copy(mlkit = OcrRead("a", lines + line("Code: OTHER89", 530))),
            input.copy(mlkit = OcrRead("a", listOf(lines.first().copy(bounds = Rect(-1,1,10,15))) + lines.drop(1))),
            input.copy(mlkit = OcrRead("a", listOf(lines.first().copy(bounds = lines[1].bounds)) + lines.drop(1))),
            input.copy(diagnostics = input.diagnostics.copy(redeemCode = known(1))),
            input.copy(diagnostics = input.diagnostics.copy(expiry = known(2))),
            input.copy(diagnostics = input.diagnostics.copy(description =
                unknown.copy(failure = FieldFailureReason.DESCRIPTION_CURRENCY_UNREAD)))
        )
        suspend fun refuse(r: CandidateResult, reader: FieldReader, only: Boolean) {
            var calls = 0
            assertTrue(HybridCandidateAdapter.project(r, session, "scope", reader, singleCard = only) {
                calls++; both
            } is CandidateCropReviewAnalysis)
            assertEquals("Case ${bad.indexOf(r)}", 0, calls)
        }
        bad.forEach { refuse(it, FieldReader.GEMMA_VISION, true) }
        refuse(input, FieldReader.GEMMA_VISION, false)
        for (r in listOf(FieldReader.SELECTED_TEXT, FieldReader.UNSUPPORTED, FieldReader.OFFER_LINE)) refuse(input, r, true)
    }

    @Test fun identityChecksUseRealParserResultsAndDoNotAssignFields() = runTest {
        val read = unfamiliar.mlkit
        val secondary = OcrRead("secondary", emptyList())
        val diagnostics = CandidateCropFieldParser.diagnostics(read, secondary, 600, cropHeight = 700)
        val input = CandidateResult(proposal, diagnostics, read, secondary)
        assertNull(input.reviewCandidate())
        val result = HybridCandidateAdapter.project(input, session, "scope", singleCard = true) { valid }
        assertTrue(result is CandidateCropReadyAnalysis)
        assertEquals(2, (result as CandidateCropReadyAnalysis).reviewReadings.size)
        assertTrue(result.acceptedSpanIdsByField.isEmpty())
        assertTrue(HybridCandidateAdapter.project(input, session.copy(rolloutMode = "SHADOW"), "scope",
            singleCard = true) { fail("Shadow must not ask"); null } is CandidateCropReviewAnalysis)
    }

    @Test fun singleOfferWithSeparateDatePreservesTheOriginalIndices() = runTest {
        val input = unfamiliar.copy(mlkit = OcrRead("mlkit", listOf(
            line("Expires in 3 days", 4), line("Oak House", 68), line("Complimentary breakfast", 140),
            line("TRAVEL88", 200), line("Redeem now", 300))))
        val result = HybridCandidateAdapter.project(input, session, "scope", singleCard = true) { request ->
            assertFalse(request.prompt.contains("Expires"))
            """{"store":["A"],"description":["B"]}"""
        } as CandidateCropReadyAnalysis
        assertEquals(listOf("Oak House", "Complimentary breakfast"), result.reviewReadings.map { it.text })
        assertFalse(result.expirySupported)
    }

    @Test fun identityNeedsBothOrderedRolesAndCompleteOffer() = runTest {
        for (answer in listOf(null, "invalid", both.replace("test:2", "test:3"),
            both.replace("test:0", "other:0"), """{"store":["test:0"],"description":["test:1"]}""",
            """{"store":["test:2"],"description":["test:0","test:1"]}""",
            """{"store":[],"description":["test:1","test:2"]}""")) {
            var calls = 0
            assertTrue(HybridCandidateAdapter.project(unfamiliar, session, "scope", FieldReader.SELECTED_VISION, singleCard = true) {
                calls++; answer
            } is CandidateCropReviewAnalysis)
            assertEquals(1, calls)
        }
    }

    @Test fun isolatedCodeUsesOnlyWholeSameCellReadingsWithOrWithoutVerification() = runTest {
        val token = OcrToken("NORTH13", Rect(45, 340, 235, 375))
        val icon = OcrToken("O", Rect(310, 340, 332, 375))
        val lines = unfamiliar.mlkit.lines.toMutableList()
        lines[3] = line("NORTH13 O", 340).copy(tokens = listOf(token, icon))
        lines[4] = lines[4].copy(tokens = listOf(OcrToken("Claim", lines[4].bounds)))
        val input = unfamiliar.copy(mlkit = OcrRead(CropOcr.MLKIT_ID, lines))
        val cell = requireNotNull(UnlabelledRedeemCodeLocator.locate(lines, 600, 700).finalCell)
        assertFalse(Rect.intersects(cell, icon.bounds))
        fun probe(value: String) = RedeemCodeProbeObservation(CropOcr.TESSERACT_ID,
            RedeemCodeProbeVariant.ORIGINAL, RedeemCodeProbePageMode.SINGLE_LINE,
            value, value.trim(), org.json.JSONObject(), cell, 1L)
        val alternative = probe("NORTHI3\n")
        val unrelated = listOf(probe("NORT HI3"), probe("NORTHI3O"), probe("NORTHI9"),
            alternative.copy(engine = "model"), alternative.copy(bounds = icon.bounds))
        val invalid = input.copy(codeProbes = unrelated)
        var calls = 0
        var modelCalls = 0
        suspend fun hints(candidate: CandidateResult, reread: suspend (Rect) -> String?) =
            (HybridCandidateAdapter.project(candidate, session, "scope", singleCard = true, reviewWord = reread) {
                modelCalls++
                assertFalse(it.prompt.contains("NORTH"))
                valid
            } as CandidateCropReadyAnalysis).let { result ->
                assertFalse(result.codeSupported)
                assertNull(result.code)
                result.reviewReadings.filter { it.field == "CODE" }.onEach {
                    assertEquals(listOf(result.ocrSpanIds[3]), it.spanIds)
                    assertNull(it.reader)
                }.map { it.text }
            }
        val pair = listOf("NORTH13", "NORTHI3")
        for (candidate in listOf(
            input.copy(codeProbes = unrelated + alternative + alternative),
            input.copy(tesseract = OcrRead(CropOcr.TESSERACT_ID, listOf(
                OcrLine("NORTHI3", token.bounds), OcrLine("O", icon.bounds))))
        )) assertEquals(pair, hints(candidate) { fail("Already observed"); null })
        assertEquals(pair, hints(invalid) { assertEquals(cell, it); calls++; "NORTHI3" })
        assertEquals(1, calls)
        assertEquals(pair.take(1), hints(invalid) { "NORTHI 3" })
        assertEquals(pair.take(1), hints(invalid) { error("Unavailable") })
        val cancelled = runCatching { hints(invalid) { throw java.util.concurrent.CancellationException() } }
        assertTrue(cancelled.exceptionOrNull() is java.util.concurrent.CancellationException)
        assertEquals(0, modelCalls)
        for (reader in FieldReader.values()) {
            var rereads = 0
            val local = HybridCandidateAdapter.project(input, session, "scope", reader, singleCard = true,
                reviewWord = { rereads++; "NORTHI3" }) { modelCalls++; valid } as CandidateCropReadyAnalysis
            assertEquals(reader.name, 0, modelCalls)
            assertEquals(1, rereads)
            assertFalse(local.codeSupported || local.storeSupported || local.offerSupported || local.completeMeasuredFields)
            assertTrue(local.acceptedSpanIdsByField.isEmpty())
            assertTrue(local.reviewReadings.all { it.reader == null })
            assertEquals(listOf("aurora", "Studio 2 Essentials Complimentary personal styling") + pair,
                local.reviewReadings.map { it.text })
            assertEquals(listOf(0, 1, 2, 3, 3).map { local.ocrSpanIds[it] },
                local.reviewReadings.flatMap { it.spanIds })
        }
        val untrusted = input.copy(proposal = proposal.copy(fieldAdmission = FieldAdmission.MEASURE_ONLY))
        for (invalidInput in listOf(untrusted, input.copy(proposal = proposal.copy(source = "OTHER")))) {
            assertTrue(HybridCandidateAdapter.project(invalidInput, session, "scope", singleCard = true,
                reviewWord = { fail("Untrusted cell"); null }) { modelCalls++; valid } is CandidateCropReviewAnalysis)
        }
        assertEquals(0, modelCalls)
    }

    @Test fun missingTokenRequiresOneCompleteVisionPartition() = runTest {
        for (answer in listOf("""{"valid":true}""", """{"store":["A"],"description":["B"]}""",
            """{"store":["B"],"description":["A","C"]}""",
            """{"store":["A"],"description":["C","B"]}""", valid.replace("C", "foreign:2"), both, "malformed", null)) {
            var calls = 0
            val result = HybridCandidateAdapter.project(unfamiliar, session, "scope", singleCard = true) {
                calls++
                answer
            }
            assertEquals(1, calls)
            assertTrue(result is CandidateCropReviewAnalysis)
        }
    }

    @Test fun queuedDefaultFieldChecksUserChoiceOwnerAndEndpointBeforeDispatch() = runTest {
        val control = mockk<GemmaVisionControl>()
        val runtime = mockk<GemmaVisionRuntime>()
        val adapter = HybridCandidateAdapter(mockk(), control, runtime, mockk(), mockk())
        var admitted = 0
        for (lost in listOf("owner", "selection", "toggle", "endpoint", "none")) {
            every { control.gate() } returns GemmaVisionGateDecision(true, lost != "toggle")
            every { runtime.isReady() } returns (lost != "endpoint")
            val error = runCatching {
                adapter.admitOwnedField({ lost != "owner" }, { lost != "selection" }) { admitted++ }
            }.exceptionOrNull()
            if (lost == "none") assertNull(error)
            else assertTrue(error is GemmaVisionRuntimeRecoveryPendingException)
        }
        assertEquals(1, admitted)
    }
    @Test fun recheckUsesWitnessedCaptionOnlyForOwnership() = runTest {
        val rows = listOf(line("You won 200 off on Bright", 100), line("Bright4.7", 151), lines[2])
        val candidate = row.copy(mlkit = OcrRead("mlkit", rows), tesseract = OcrRead("tess", rows),
            diagnostics = row.diagnostics.copy(
                description = FieldDiagnostic(FieldDiagnosticState.SUPPORTED, rows[0].text, evidence = listOf(
                    OcrEvidenceRef(OcrEvidenceKind.TESSERACT_LINE, rows[0].text, rows[0].bounds, 0))),
                redeemCode = unknown, redeemCodeState = null, redeemCodeEvidenceText = null))
        val analysis = HybridCandidateAdapter.project(candidate, session, "crop", singleCard = true) { null }
            as CandidateCropReadyAnalysis
        assertFalse(analysis.storeSupported)
        assertFalse(analysis.offerSupported)
        assertTrue(analysis.expirySupported)
        assertTrue(analysis.recheckOwnership("crop", 600, 700, true).expiryOwned)
        assertFalse(analysis.recheckOwnership("other", 600, 700, true).expiryOwned)
        assertFalse(analysis.recheckOwnership("crop", 600, 700, false).expiryOwned)
        assertFalse(analysis.copy(reviewReadings = emptyList()).recheckOwnership("crop", 600, 700, true).expiryOwned)
    }

    @Test fun logoRemainsInRawEvidenceButCannotSplitVerifiedReviewFieldsAgain() = runTest {
        val rows = listOf(OcrLine("Expires in 2 hours", Rect(350, 20, 565, 50)),
            OcrLine("You won 40% off on Cool", Rect(200, 300, 565, 334)),
            OcrLine("Cool", Rect(200, 351, 345, 378)),
            OcrLine("\$Cool", Rect(20, 355, 95, 372)), OcrLine("Code: ABCD20", Rect(30, 500, 148, 535)))
        fun supported(i: Int, value: String = rows[i].text) = FieldDiagnostic(FieldDiagnosticState.SUPPORTED,
            value, evidence = listOf(OcrEvidenceRef(OcrEvidenceKind.MLKIT_LINE, rows[i].text, rows[i].bounds, i)))
        val input = row.copy(mlkit = OcrRead("mlkit", rows), tesseract = OcrRead("tess", rows),
            diagnostics = CandidateFieldDiagnostics(supported(2), supported(1), supported(0),
                supported(4, "ABCD20"), FieldParseResult()))
        val analysis = HybridCandidateAdapter.project(input, session, "crop", singleCard = true) { null }
            as CandidateCropReadyAnalysis
        assertEquals(rows.size, analysis.spanRefs.size)
        assertNotNull(analysis.reviewProjection)
        val rechecked = analysis.recheckOwnership("crop", 600, 700, true)
        assertTrue(rechecked.codeOwned && rechecked.expiryOwned && rechecked.primaryFieldsOwned)
        assertFalse(analysis.copy(spanRefs = analysis.spanRefs.reversed()).recheckOwnership("crop", 600, 700, true).codeOwned)
        assertFalse(analysis.copy(code = "DIFFERENT").recheckOwnership("crop", 600, 700, true).codeOwned)
        assertFalse(analysis.recheckOwnership("crop", 601, 700, true).codeOwned)
        assertFalse(analysis.copy(acceptedSpanIdsByField = emptyMap()).recheckOwnership("crop", 600, 700, true).codeOwned)
    }

}
