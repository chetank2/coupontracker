package com.example.coupontracker.ui.intake

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.LayoutDirection

import com.example.coupontracker.data.local.CouponCandidateFieldEvidence
import com.example.coupontracker.data.local.CouponCandidateBoundaryEvidence
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.domain.processing.CandidateRegionType
import com.example.coupontracker.domain.processing.CouponProcessingSnapshot
import com.example.coupontracker.domain.processing.SourceType
import com.example.coupontracker.domain.usecase.CandidateCodeReviewClass
import com.example.coupontracker.domain.usecase.FieldReviewLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IntakePresentationAdapterTest {
    private val adapter = IntakePresentationAdapter()

    @Test
    fun `missing crop-owned store still opens an editable crop draft`() {
        val presentation = adapter.map(
            snapshot(
                candidates = listOf(candidate()),
                evidence = listOf(
                    evidence("OFFER", value = "25% off"),
                    evidence("RAW_CROP_OCR", value = "25% off")
                )
            )
        )

        assertTrue(presentation is IntakePresentation.SinglePreview)
        val preview = (presentation as IntakePresentation.SinglePreview).candidate
        assertEquals("file://crop", preview.cropUri)
        assertEquals("file://source", preview.sourceUri)
        assertEquals("", preview.coupon?.storeName)
        assertEquals("25% off", preview.coupon?.description)
        assertTrue(preview.selectable)
    }

    @Test
    fun `missing or conflicting crop offer remains blank in editable draft`() {
        val missing = adapter.map(
            snapshot(
                candidates = listOf(candidate()),
                evidence = listOf(
                    evidence("STORE", value = "Merchant"),
                    evidence("RAW_CROP_OCR", value = "Merchant")
                )
            )
        ) as IntakePresentation.SinglePreview
        val conflicting = adapter.map(
            snapshot(
                candidates = listOf(candidate()),
                evidence = listOf(
                    evidence("STORE", value = "Merchant"),
                    evidence("RAW_CROP_OCR", value = "Merchant offer text"),
                    evidence(
                        "OFFER", value = "10% off", status = "REJECTED",
                        reason = "CONFLICTING_OCR_PROPOSALS"
                    ),
                    evidence(
                        "OFFER", value = "20% off", status = "REJECTED",
                        reason = "CONFLICTING_OCR_PROPOSALS"
                    )
                )
            )
        ) as IntakePresentation.SinglePreview

        assertEquals("", missing.candidate.coupon?.description)
        assertEquals("", conflicting.candidate.coupon?.description)
        assertTrue(missing.candidate.selectable)
        assertTrue(conflicting.candidate.selectable)
    }

    @Test
    fun `missing crop remains nullable and never falls back to diagnostic source`() {
        val presentation = adapter.map(
            snapshot(
                candidates = listOf(candidate(cropUri = null)),
                evidence = requiredEvidence()
            )
        ) as IntakePresentation.ReviewRequired

        assertEquals("file://source", presentation.candidates.single().sourceUri)
        assertNull(presentation.candidates.single().cropUri)
        assertNull(presentation.candidates.single().coupon)
        assertFalse(presentation.candidates.single().selectable)
    }

    @Test
    fun `missing zero or inverted typed bounds cannot open review draft`() {
        val invalid = listOf(
            candidate().copy(pixelLeft = null),
            candidate().copy(pixelRight = 10),
            candidate().copy(cropPixelBottom = 5),
            candidate().copy(cropPixelLeft = 20, cropPixelRight = 15)
        )

        invalid.forEach { candidate ->
            val presentation = adapter.map(
                snapshot(candidates = listOf(candidate), evidence = requiredEvidence())
            ) as IntakePresentation.ReviewRequired
            assertFalse(presentation.candidates.single().selectable)
            assertNull(presentation.candidates.single().coupon)
        }
    }

    @Test
    fun `null or blank raw crop OCR cannot open review draft`() {
        listOf(null, "", "   ").forEach { raw ->
            val presentation = adapter.map(
                snapshot(
                    candidates = listOf(candidate()),
                    evidence = listOf(
                        evidence("STORE", value = "Merchant"),
                        evidence("RAW_CROP_OCR", value = raw)
                    )
                )
            ) as IntakePresentation.ReviewRequired
            assertFalse(presentation.candidates.single().selectable)
        }
    }

    @Test
    fun `missing or invalid source dimensions cannot open review draft`() {
        listOf(
            null to null,
            null to 100,
            100 to null,
            0 to 100,
            100 to -1
        ).forEach { (sourceWidth, sourceHeight) ->
            val presentation = adapter.map(
                snapshot(
                    candidates = listOf(candidate()),
                    evidence = requiredEvidence(),
                    sourceWidth = sourceWidth,
                    sourceHeight = sourceHeight
                )
            ) as IntakePresentation.ReviewRequired

            assertFalse(presentation.candidates.single().selectable)
            assertNull(presentation.candidates.single().coupon)
        }
    }

    @Test
    fun `crop outside source dimensions cannot open review draft`() {
        val presentation = adapter.map(
            snapshot(
                candidates = listOf(candidate().copy(cropPixelBottom = 101)),
                evidence = requiredEvidence()
            )
        ) as IntakePresentation.ReviewRequired

        assertFalse(presentation.candidates.single().selectable)
        assertNull(presentation.candidates.single().coupon)
    }

    @Test
    fun `complete candidate remains selectable beside partial exclusion zone`() {
        val presentation = adapter.map(
            snapshot(
                candidates = listOf(
                    candidate(),
                    candidate(
                        id = "partial",
                        status = "PARTIAL_ONLY",
                        regionType = CandidateRegionType.PARTIAL_CARD,
                        completeness = "PARTIAL_BOTTOM",
                        boundaryValidated = false
                    )
                ),
                evidence = requiredEvidence()
            )
        )

        assertTrue(presentation is IntakePresentation.SinglePreview)
        assertEquals(CANDIDATE, (presentation as IntakePresentation.SinglePreview).candidate.candidateId)
    }

    @Test
    fun `multiple complete candidates keep evidence scoped by candidate id`() {
        val presentation = adapter.map(
            snapshot(
                candidates = listOf(candidate(), candidate(id = "second", cropUri = "file://second")),
                evidence = requiredEvidence() + requiredEvidence("second").map { row ->
                    when (row.fieldType) {
                        "STORE" -> row.copy(proposedValue = "Second Merchant")
                        "OFFER" -> row.copy(proposedValue = "Second offer")
                        else -> row
                    }
                }
            )
        ) as IntakePresentation.MultiPreview

        val first = presentation.candidates.single { it.candidateId == CANDIDATE }
        val second = presentation.candidates.single { it.candidateId == "second" }
        assertEquals("Merchant", first.coupon?.storeName)
        assertEquals("25% off", first.coupon?.description)
        assertEquals("Second Merchant", second.coupon?.storeName)
        assertEquals("Second offer", second.coupon?.description)
        assertEquals("file://second", second.cropUri)
    }

    @Test
    fun `partial candidate cannot be selected`() {
        val snapshot = snapshot(
            candidates = listOf(
                candidate(
                    id = "partial",
                    status = "PARTIAL_ONLY",
                    regionType = CandidateRegionType.PARTIAL_CARD,
                    completeness = "PARTIAL_TOP",
                    boundaryValidated = false
                )
            ),
            evidence = requiredEvidence("partial")
        )

        assertNull(adapter.candidate(snapshot, "partial"))
        val review = adapter.map(snapshot) as IntakePresentation.ReviewRequired
        assertTrue(!review.candidates.single().selectable)
    }

    @Test
    fun `accepted exact fields and grounded absence states produce preview`() {
        val presentation = adapter.map(
            snapshot(
                candidates = listOf(candidate()),
                evidence = requiredEvidence() + listOf(
                    evidence("CODE", absence = Coupon.CodeState.NO_CODE_NEEDED),
                    evidence(
                        "EXPIRY",
                        absence = Coupon.ExpiryState.NOT_VISIBLE,
                        source = "VLM_VISUAL_STATE"
                    )
                )
            )
        ) as IntakePresentation.SinglePreview

        assertEquals(Coupon.CodeState.NO_CODE_NEEDED, presentation.candidate.coupon?.codeState)
        assertEquals(Coupon.ExpiryState.NOT_VISIBLE, presentation.candidate.coupon?.expiryState)
    }

    @Test
    fun `unresolved expiry remains editable and preserves accepted visual code not visible`() {
        val presentation = adapter.map(
            snapshot(
                candidates = listOf(candidate(status = "REVIEW_REQUIRED")),
                evidence = listOf(
                    evidence("STORE", value = "Merchant"),
                    evidence("OFFER", value = "25% off"),
                    evidence(
                        "CODE",
                        absence = Coupon.CodeState.NOT_VISIBLE,
                        source = "VLM_VISUAL_STATE"
                    ),
                    evidence(
                        "EXPIRY",
                        value = "Expires in 01 hour",
                        status = "REJECTED",
                        reason = "RELATIVE_HOURS_UNSUPPORTED"
                    ),
                    evidence("RAW_CROP_OCR", value = "Merchant 25% off Expires in 01 hour")
                )
            )
        ) as IntakePresentation.SinglePreview

        assertTrue(presentation.candidate.selectable)
        assertEquals(Coupon.CodeState.NOT_VISIBLE, presentation.candidate.coupon?.codeState)
        assertNull(presentation.candidate.coupon?.expiryDate)
        assertEquals(Coupon.ExpiryState.UNKNOWN, presentation.candidate.coupon?.expiryState)
    }

    @Test
    fun `OCR or rejected visual code not visible cannot authorize absence`() {
        listOf(
            evidence(
                "CODE",
                absence = Coupon.CodeState.NOT_VISIBLE,
                source = "OCR"
            ),
            evidence(
                "CODE",
                absence = Coupon.CodeState.NOT_VISIBLE,
                source = "VLM_VISUAL_STATE",
                status = "REJECTED"
            )
        ).forEach { unsupportedCodeEvidence ->
            val presentation = adapter.map(
                snapshot(
                    candidates = listOf(candidate(status = "REVIEW_REQUIRED")),
                    evidence = listOf(
                        evidence("STORE", value = "Merchant"),
                        evidence("OFFER", value = "25% off"),
                        unsupportedCodeEvidence,
                        evidence("RAW_CROP_OCR", value = "Merchant 25% off")
                    )
                )
            ) as IntakePresentation.SinglePreview

            assertEquals(Coupon.CodeState.UNKNOWN, presentation.candidate.coupon?.codeState)
        }
    }

    @Test
    fun `full image sentinel never becomes a preview`() {
        val presentation = adapter.map(
            snapshot(
                candidates = listOf(
                    candidate(
                        regionType = CandidateRegionType.FULL_IMAGE_SENTINEL,
                        boundaryValidated = true
                    ).copy(layoutRevision = 4)
                ),
                evidence = requiredEvidence(),
                layoutRevision = 4
            )
        )

        assertTrue(presentation is IntakePresentation.ReviewRequired)
        presentation as IntakePresentation.ReviewRequired
        assertTrue(presentation.candidates.isEmpty())
        assertEquals(SESSION, presentation.userCropTarget?.sessionId)
        assertEquals(4, presentation.userCropTarget?.layoutRevision)
    }

    @Test
    fun `unresolved candidate exposes crop only with durable authoritative source`() {
        val unresolved = candidate(boundaryValidated = false)

        val recoverable = adapter.map(
            snapshot(candidates = listOf(unresolved), evidence = requiredEvidence())
        ) as IntakePresentation.ReviewRequired
        val missingDurableSource = adapter.map(
            snapshot(
                candidates = listOf(unresolved),
                evidence = requiredEvidence(),
                normalizedSourceUri = null
            )
        ) as IntakePresentation.ReviewRequired
        val missingHash = adapter.map(
            snapshot(
                candidates = listOf(unresolved),
                evidence = requiredEvidence(),
                sourceContentHash = null
            )
        ) as IntakePresentation.ReviewRequired
        val missingDimensions = adapter.map(
            snapshot(
                candidates = listOf(unresolved),
                evidence = requiredEvidence(),
                sourceWidth = null
            )
        ) as IntakePresentation.ReviewRequired

        assertEquals(0, recoverable.userCropTarget?.layoutRevision)
        assertNull(missingDurableSource.userCropTarget)
        assertNull(missingHash.userCropTarget)
        assertNull(missingDimensions.userCropTarget)
    }

    @Test
    fun `layout timeout keeps the durable source available for manual crop recovery`() {
        val timedOut = snapshot(
            candidates = listOf(candidate(boundaryValidated = false)),
            evidence = requiredEvidence()
        ).let { snapshot ->
            snapshot.copy(
                session = snapshot.session.copy(
                    failureCode = "VLM_TIMEOUT",
                    failureReason = "Coupon layout verification timed out"
                )
            )
        }

        val presentation = adapter.map(timedOut) as IntakePresentation.ReviewRequired

        assertEquals("Coupon layout verification timed out", presentation.reason)
        assertEquals(SESSION, presentation.userCropTarget?.sessionId)
        assertEquals(0, presentation.userCropTarget?.layoutRevision)
        assertFalse(presentation.candidates.single().selectable)
    }

    @Test
    fun `mixed review candidate keeps crop and typed reason visible`() {
        val mixed = candidate(
            status = "REVIEW_REQUIRED",
            boundaryValidated = false
        ).copy(rejectionReason = "MIXED_CANDIDATE_CROP")

        val presentation = adapter.map(
            snapshot(candidates = listOf(mixed), evidence = requiredEvidence())
        ) as IntakePresentation.ReviewRequired

        assertEquals("file://crop", presentation.candidates.single().cropUri)
        assertEquals("MIXED_CANDIDATE_CROP", presentation.candidates.single().reason)
        assertFalse(presentation.candidates.single().selectable)
    }

    @Test
    fun `selectable candidate exposes review fields and disputed code keeps UNKNOWN`() {
        val presentation = adapter.map(
            snapshot(
                candidates = listOf(candidate(status = "REVIEW_REQUIRED")),
                evidence = listOf(
                    evidence("STORE", value = "bbnow"),
                    evidence("EXPIRY", value = "1746714999648"),
                    evidence("CODE", absence = Coupon.CodeState.NO_CODE_NEEDED),
                    evidence(
                        "CODE", value = "BBNOWCRED3-GZGEZF7BAHEXFY", status = "REJECTED",
                        reason = "CODE_OCR_AMBIGUOUS_AFTER_ALTERNATE", strategy = "OCR_PRIMARY"
                    ),
                    evidence(
                        "CODE", value = "BBNOWCRED3-GZGE7F7BAHEXFY", status = "REJECTED",
                        reason = "CODE_OCR_AMBIGUOUS_AFTER_ALTERNATE", strategy = "OCR_ALTERNATE"
                    ),
                    evidence("RAW_CROP_OCR", value = "bbnow BBNOWCRED3")
                )
            )
        ) as IntakePresentation.SinglePreview

        val review = requireNotNull(presentation.candidate.reviewFields)
        assertEquals(FieldReviewLabel.STRONG_MATCH, review.store.label)
        assertEquals(FieldReviewLabel.COULDNT_READ, review.offer.label)
        assertEquals(FieldReviewLabel.STRONG_MATCH, review.expiry.label)
        assertEquals(FieldReviewLabel.CHECK_THIS, review.code.label)
        assertEquals(
            listOf("BBNOWCRED3-GZGE7F7BAHEXFY", "BBNOWCRED3-GZGEZF7BAHEXFY"),
            (review.codeClass as CandidateCodeReviewClass.Disputed).alternatives.map { it.value }
        )
        assertNull(presentation.candidate.coupon?.redeemCode)
        assertEquals(Coupon.CodeState.UNKNOWN, presentation.candidate.coupon?.codeState)
        assertEquals("bbnow", presentation.candidate.coupon?.storeName)
        assertEquals(1746714999648L, presentation.candidate.coupon?.expiryDate?.time)
    }

    @Test
    fun `non-selectable candidate has no review fields`() {
        val presentation = adapter.map(
            snapshot(
                candidates = listOf(candidate(boundaryValidated = false)),
                evidence = requiredEvidence()
            )
        ) as IntakePresentation.ReviewRequired

        assertFalse(presentation.candidates.single().selectable)
        assertNull(presentation.candidates.single().reviewFields)
    }

    @Test
    fun `full source review fits each current crop and keeps the saved crop URI`() {
        val left = candidate().copy(
            pixelLeft = 15, pixelTop = 15, pixelRight = 35, pixelBottom = 35,
            cropPixelLeft = 10, cropPixelTop = 10, cropPixelRight = 40, cropPixelBottom = 40
        )
        val right = candidate(id = "second", cropUri = "file://second").copy(
            pixelLeft = 65, pixelTop = 15, pixelRight = 85, pixelBottom = 35,
            cropPixelLeft = 60, cropPixelTop = 10, cropPixelRight = 90, cropPixelBottom = 40
        )
        val current = snapshot(
            candidates = listOf(left, right),
            evidence = requiredEvidence() + requiredEvidence("second"),
        )
        val leftReview = requireNotNull(adapter.candidate(current, CANDIDATE))
        val rightReview = requireNotNull(adapter.candidate(current, "second"))
        assertEquals("file://crop", leftReview.coupon?.imageUri)
        assertEquals("file://second", rightReview.coupon?.imageUri)

        val drawable = Size(100f, 100f)
        val viewport = Size(200f, 100f)
        val leftSource = requireNotNull(leftReview.reviewSourceImage)
        val rightSource = requireNotNull(rightReview.reviewSourceImage)
        assertEquals("file://normalized", leftSource.uri)
        assertEquals(leftSource.uri, rightSource.uri)
        assertEquals(Rect(60f, 10f, 90f, 40f), leftSource.selection?.fit(drawable, viewport, LayoutDirection.Ltr))
        assertEquals(Rect(110f, 10f, 140f, 40f), rightSource.selection?.fit(drawable, viewport, LayoutDirection.Ltr))

        val noSource = current.copy(session = current.session.copy(normalizedSourceUri = null))
        val fallback = requireNotNull(adapter.candidate(noSource, CANDIDATE))
        assertNull(fallback.reviewSourceImage)
        assertEquals("file://crop", fallback.coupon?.imageUri)
    }

    @Test
    fun `measured but uneditable crops offer recovery instead of phantom drafts`() {
        val rejected = candidate(status = "REVIEW_REQUIRED").copy(rejectionReason = "MIXED_CANDIDATE_CROP")
        val observed = evidence("RAW_CROP_OCR", value = "Controls", status = "OBSERVED")
        val broken = snapshot(listOf(rejected, candidate(id = "controls")), listOf(observed))
        assertEquals(0, adapter.editableCount(broken))
        assertEquals(SESSION, (adapter.map(broken) as IntakePresentation.ReviewRequired).userCropTarget?.sessionId)
        val saved = broken.copy(session = broken.session.copy(persistedCouponCount = 1))
        assertNull((adapter.map(saved) as IntakePresentation.ReviewRequired).userCropTarget)
        assertEquals(1, adapter.editableCount(snapshot(listOf(candidate(), candidate(id = "controls")), requiredEvidence())))
    }

    @Test fun onlyDistinctCurrentLinksCompleteAnUploadedGroup() {
        val first = candidate(status = "COMMITTED").copy(selectedCouponId = 21L)
        val other = candidate("next", status = "COMMITTED").copy(selectedCouponId = 44L)
        val original = snapshot(listOf(first, other), emptyList())
        val complete = original.copy(session = original.session.copy(status = "COMPLETED", persistedCouponCount = 2))
        assertTrue(adapter.map(complete) is IntakePresentation.SavedGroup)
        listOf(
            other.copy(layoutRevision = 1), other.copy(sessionId = "outside"),
            other.copy(selectedCouponId = 21L), other.copy(selectedCouponId = 0L),
            other.copy(selectedCouponId = null), other.copy(supersededByCandidateId = "new")
        ).forEach { invalid ->
            assertFalse(adapter.map(complete.copy(candidates = listOf(first, invalid))) is IntakePresentation.SavedGroup)
        }
    }

    @Test fun reviewCouponCannotBypassWithheldFieldsOrUseAnotherSession() {
        val reader = "candidate_crop_deterministic"
        val rows = listOf(
            evidence("RAW_CROP_OCR", "Sample\nFlat 250 off\nABC0D", strategy = reader),
            evidence("STORE", "sample"), evidence("OFFER", "Flat 250 off"),
            evidence("CODE", "ABC0D", strategy = reader),
            evidence("OFFER", "Flat ₹250 off", status = "REJECTED", strategy = "PARSER")
        )
        val input = snapshot(listOf(candidate()), rows)
        val draft = requireNotNull(adapter.candidate(input, CANDIDATE)?.coupon)
        assertEquals("Sample", draft.storeName)
        assertEquals("", draft.description)
        assertNull(draft.redeemCode)
        assertEquals(Coupon.CodeState.UNKNOWN, draft.codeState)
        val different = input.copy(fieldEvidence = rows.dropLast(1) + rows.last().copy(sessionId = "elsewhere"))
        assertEquals("Flat 250 off", adapter.candidate(different, CANDIDATE)?.coupon?.description)
    }

    private fun snapshot(
        candidates: List<CouponProcessingCandidate>,
        evidence: List<CouponCandidateFieldEvidence>,
        sourceUri: String? = "file://source",
        originalSourceUri: String? = "file://original",
        normalizedSourceUri: String? = "file://normalized",
        sourceContentHash: String? = "source-hash",
        sourceWidth: Int? = 100,
        sourceHeight: Int? = 100,
        layoutRevision: Int = 0
    ) = CouponProcessingSnapshot(
        session = CouponProcessingSession(
            sessionId = SESSION,
            sourceUri = sourceUri,
            originalSourceUri = originalSourceUri,
            normalizedSourceUri = normalizedSourceUri,
            sourceType = SourceType.GALLERY.name,
            status = "REVIEW_REQUIRED",
            configuredMode = "AUTHORITATIVE_REVIEW_ONLY",
            effectiveMode = "AUTHORITATIVE_REVIEW_ONLY",
            rolloutMode = "AUTHORITATIVE_REVIEW_ONLY",
            sourceWidth = sourceWidth,
            sourceHeight = sourceHeight,
            sourceContentHash = sourceContentHash,
            layoutRevision = layoutRevision
        ),
        candidates = candidates,
        fieldEvidence = evidence,
        boundaryEvidence = candidates.map { candidate ->
            CouponCandidateBoundaryEvidence(
                evidenceId = "${candidate.candidateId}:boundary",
                sessionId = SESSION,
                candidateId = candidate.candidateId,
                layoutRevision = candidate.layoutRevision,
                source = "VISUAL_SURFACE",
                normalizedLeft = 0.1,
                normalizedTop = 0.1,
                normalizedRight = 0.9,
                normalizedBottom = 0.9,
                pixelLeft = 10,
                pixelTop = 10,
                pixelRight = 90,
                pixelBottom = 90,
                confidence = 0.9,
                status = if (candidate.boundaryValidated) "ACCEPTED" else "OBSERVED"
            )
        }
    )

    private fun candidate(
        id: String = CANDIDATE,
        status: String = "VALIDATED",
        regionType: CandidateRegionType = CandidateRegionType.CARD,
        completeness: String = "COMPLETE",
        boundaryValidated: Boolean = true,
        cropUri: String? = "file://crop"
    ) = CouponProcessingCandidate(
        sessionId = SESSION,
        candidateId = id,
        status = status,
        regionType = regionType.name,
        completeness = completeness,
        boundaryValidated = boundaryValidated,
        ownershipAmbiguous = !boundaryValidated,
        cropArtifactUri = cropUri,
        pixelLeft = 10,
        pixelTop = 10,
        pixelRight = 90,
        pixelBottom = 90,
        cropPixelLeft = 5,
        cropPixelTop = 5,
        cropPixelRight = 95,
        cropPixelBottom = 95
    )

    private fun requiredEvidence(candidateId: String = CANDIDATE) = listOf(
        evidence("STORE", value = "Merchant", candidateId = candidateId),
        evidence("OFFER", value = "25% off", candidateId = candidateId),
        evidence("CODE", absence = Coupon.CodeState.NO_CODE_NEEDED, candidateId = candidateId),
        evidence(
            "EXPIRY",
            absence = Coupon.ExpiryState.NOT_VISIBLE,
            source = "VLM_VISUAL_STATE",
            candidateId = candidateId
        ),
        evidence("RAW_CROP_OCR", value = "Merchant 25% off", candidateId = candidateId)
    )

    private fun evidence(
        field: String,
        value: String? = null,
        absence: String? = null,
        source: String = "OCR",
        candidateId: String = CANDIDATE,
        status: String = "ACCEPTED",
        reason: String? = null,
        strategy: String = "test"
    ) = CouponCandidateFieldEvidence(
        evidenceId = "$candidateId:$field:${value ?: absence}",
        sessionId = SESSION,
        candidateId = candidateId,
        fieldType = field,
        proposedValue = value,
        absenceState = absence,
        source = source,
        confidence = 0.9,
        extractionStrategy = strategy,
        status = status,
        reason = reason
    )

    private companion object {
        const val SESSION = "session"
        const val CANDIDATE = "candidate"
    }
}
