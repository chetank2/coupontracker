package com.example.coupontracker.domain.usecase

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.couponprototype.CropOcr
import com.example.couponprototype.RawOcrEngineCapture
import com.example.couponprototype.RawOcrNode
import com.example.coupontracker.data.local.CouponCandidateBoundaryEvidence
import com.example.coupontracker.data.local.CouponCandidateOcrSpan
import com.example.coupontracker.data.local.CouponDatabase
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.repository.CouponReminderScheduler
import com.example.coupontracker.data.repository.CouponRepositoryImpl
import com.example.coupontracker.domain.processing.CANDIDATE_PIPELINE_VERSION
import com.example.coupontracker.domain.processing.CouponProcessingSnapshot
import com.example.coupontracker.extraction.candidate.CandidateCropVisualStateVerifier
import com.example.coupontracker.extraction.candidate.CandidateFieldOwnershipPolicy
import com.example.coupontracker.extraction.candidate.CandidateVisualVerification
import com.example.coupontracker.ocr.BoxedOcrResult
import com.example.coupontracker.ocr.OcrEngine
import com.example.coupontracker.ui.intake.IntakePresentationAdapter
import com.example.coupontracker.ui.screen.ReviewCodeDraft
import com.example.coupontracker.worker.CandidateCropExtractionService
import com.example.coupontracker.worker.CandidateCropReadyAnalysis
import io.mockk.*
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** Private offline replay. Pin the external input digests, use a fresh private directory for results. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GalleryFiveReviewedReplayTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Test fun measuredCropsToReview() = runBlocking {
        assumeNotNull(System.getenv("GALLERY_FIVE_INPUT"), System.getenv("GALLERY_FIVE_OUTPUT"),
            System.getenv("GALLERY_FIVE_TESSERACT"))
        val input = File(requireNotNull(System.getenv("GALLERY_FIVE_INPUT")))
        val output = File(requireNotNull(System.getenv("GALLERY_FIVE_OUTPUT")))
        val fixtures = GalleryFiveReplayFixtures(input).load()
        mockkConstructor(CropOcr::class)
        val databases = mutableMapOf<String, CouponDatabase>()
        try {
            every { anyConstructed<CropOcr>().rawConfigurationTesseract(any(), any()) } answers {
                hostRead(firstArg())
            }
            every { anyConstructed<CropOcr>().mlkit(any()) } throws IllegalStateException("Unavailable")
            for (mode in listOf("words", "lines")) {
                val db = Room.inMemoryDatabaseBuilder(context, CouponDatabase::class.java)
                    .allowMainThreadQueries().build()
                databases[mode] = db
                val raw = JSONObject()
                for (group in fixtures.groupBy { it.session }.values) {
                    val first = group.first()
                    val session = CouponProcessingSession(
                        first.session, sourceUri = first.source.toURI().toString(),
                        sourceType = "GALLERY", status = "REVIEW_REQUIRED",
                        pipelineVersion = CANDIDATE_PIPELINE_VERSION, configuredMode = "AUTHORITATIVE_REVIEW_ONLY",
                        effectiveMode = "AUTHORITATIVE_REVIEW_ONLY", rolloutMode = "AUTHORITATIVE_REVIEW_ONLY",
                        totalItems = 1, processedItems = 1, lastCompletedStage = "CANDIDATE_REVIEW_READY",
                        sourceContentHash = first.digest, reviewCandidateCount = group.size,
                        sourceWidth = first.width, sourceHeight = first.height
                    )
                    db.couponProcessingSessionDao().insert(session)
                    for (crop in group) raw.put(crop.id, project(db, session, crop, mode))
                }
                check(db.couponDao().getAllCoupons().first().isEmpty())
                output.resolve("$mode.json").apply { check(createNewFile()) }.writeText(raw.toString())
            }
            // No answers or simulated writes until both machine projections are frozen.
            for ((mode, db) in databases) {
                val edits = reviewed(db, fixtures, input.resolve("answers.json"))
                output.resolve("$mode-edits.json").apply { check(createNewFile()) }.writeText(edits.toString())
            }
        } finally {
            databases.values.forEach { it.close() }
            unmockkConstructor(CropOcr::class)
        }
    }

    private suspend fun project(
        db: CouponDatabase, session: CouponProcessingSession, fixture: GalleryCrop, mode: String
    ): JSONObject = with(fixture) {
        val bytes = jpeg()
        val artifact = File(requireNotNull(System.getenv("GALLERY_FIVE_OUTPUT")), "$id.jpg")
        if (artifact.createNewFile()) artifact.writeBytes(bytes) else check(artifact.readBytes().contentEquals(bytes))
        val jpeg = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        val sourceSpans = if (mode == "words") words else lines
        val ocr = mockk<OcrEngine>()
        coEvery { ocr.recognizeBoxed(any()) } answers {
            val reading = if (firstArg<Bitmap>() === jpeg) sourceSpans else emptyList()
            BoxedOcrResult(reading.joinToString(" ") { it.text }, reading, "MLKIT")
        }
        coEvery { ocr.recognizeIndependentBoxed(any(), any()) } returns null
        coEvery { ocr.recognizeIndependentWord(any(), any()) } returns null
        val verifier = mockk<CandidateCropVisualStateVerifier>()
        coEvery { verifier.verify(any(), any(), any()) } returns
            CandidateVisualVerification.ReviewRequired("FIELD_MODEL_UNAVAILABLE")
        val service = CandidateCropExtractionService(ocr, verifier)
        val analysis = try {
            service.analyze(jpeg, timestamp, true, false, "MEDIASTORE_MEDIUM", 0.8, id,
                reviewContext = context, reviewGrid = grid) { error("Unexpected inference") }
        } finally { jpeg.recycle() }
        check(analysis is CandidateCropReadyAnalysis) { "No clean crop for $id ($mode)" }
        val sid = fixture.session
        val evidence = with(analysis) {
            val ownership = CandidateFieldOwnershipPolicy.evaluate(spans, listOf(info.storeName, offerText)
                .filter(String::isNotBlank), code.takeIf { codeSupported }, expirySupported)
            val owned = codeSupported && ownership.codeOwned
            service.buildEvidence(sid, id, cropOcr, info.storeName.takeIf { storeSupported },
                offerText.takeIf { offerSupported }, code.takeIf { owned }, when {
                    owned -> Coupon.CodeState.PRESENT
                    noCodeGrounded -> Coupon.CodeState.NO_CODE_NEEDED
                    else -> Coupon.CodeState.UNKNOWN
                }, info.expiryDate?.time?.toString().takeIf { expirySupported && ownership.expiryOwned },
                "MEDIASTORE_MEDIUM", 0.8, spans, crop.width(), crop.height(), timestamp.time,
                fieldProposals, ocrSpanIdPrefix, acceptedSpanIdsByField, ocrSpanIds, expiryReviewReason, reviewReadings)
        }
        val candidate = CouponProcessingCandidate(
            sid, id, "REVIEW_REQUIRED", regionType = "CARD", completeness = "COMPLETE",
            cropArtifactUri = artifact.toURI().toString(), boundaryValidated = true, ownershipAmbiguous = false,
            pixelLeft = bounds.left, pixelTop = bounds.top, pixelRight = bounds.right, pixelBottom = bounds.bottom,
            cropPixelLeft = crop.left, cropPixelTop = crop.top, cropPixelRight = crop.right, cropPixelBottom = crop.bottom
        )
        val boundary = CouponCandidateBoundaryEvidence("$id:boundary", sid, id, 0, "RECORDED_LAYOUT",
            bounds.left.toDouble() / width, bounds.top.toDouble() / height, bounds.right.toDouble() / width,
            bounds.bottom.toDouble() / height, bounds.left, bounds.top, bounds.right, bounds.bottom, 0.0, "ACCEPTED")
        db.couponProcessingCandidateDao().insertAll(listOf(candidate))
        db.couponCandidateBoundaryEvidenceDao().insert(boundary)
        db.couponCandidateOcrSpanDao().insertAll(analysis.spanRefs.map {
            CouponCandidateOcrSpan(it.id, sid, id, it.text, it.left, it.top, it.right, it.bottom,
                it.left + crop.left, it.top + crop.top, it.right + crop.left, it.bottom + crop.top, it.confidence)
        })
        db.couponCandidateFieldEvidenceDao().insertAll(evidence)
        val snapshot = CouponProcessingSnapshot(session, listOf(candidate), evidence, listOf(boundary))
        val fields = CandidateFieldReviewPolicy.derive(evidence)
        val presentation = requireNotNull(IntakePresentationAdapter().candidate(snapshot, id))
        check(presentation.reviewFields == fields)
        val record = JSONObject()
        val draft = ReviewCodeDraft(requireNotNull(presentation.coupon).redeemCode.orEmpty(), fields)
        val options = List(draft.count) { requireNotNull(draft.pending).also { draft.next() } }
        record.put("disputedOptions", options.size)
        record.put("options", JSONArray(options))
        check(analysis.spanRefs.map { it.id } == analysis.ocrSpanIds)
        listOf(fields.store, fields.offer, fields.code, fields.expiry).forEach {
            record.put(it.field.name, JSONObject().put("label", it.label.name)
                .put("prefill", it.prefill).put("suggestion", it.suggestion))
        }
        record
    }

    private suspend fun reviewed(db: CouponDatabase, fixtures: List<GalleryCrop>, answers: File): JSONObject {
        val edits = JSONObject()
        val repository = CouponRepositoryImpl(db.couponDao(), mockk<CouponReminderScheduler>(relaxed = true))
        val sessions = db.couponProcessingSessionDao()
        val candidates = db.couponProcessingCandidateDao()
        val fields = db.couponCandidateFieldEvidenceDao()
        val boundaries = db.couponCandidateBoundaryEvidenceDao()
        val commit = CommitProcessingCandidateUseCase(db, sessions, candidates, fields,
            db.couponCandidateOcrSpanDao(), boundaries, repository)
        val resolve = ResolveCandidateReviewUseCase(db, sessions, candidates, fields, boundaries, commit)
        val reference = JSONArray(answers.readText())
        val empty = (0 until reference.length()).map { reference.getJSONObject(it) }
            .single { it.getJSONArray("answers").length() == 0 }
        check(fixtures.none { it.digest == empty.getString("sha256") })
        val ids = mutableSetOf<Long>()
        val retries = fixtures.map { item ->
            val sid = item.session
            val id = item.id
            val candidate = requireNotNull(candidates.get(sid, id))
            val group = (0 until reference.length()).map { reference.getJSONObject(it) }
                .single { it.getString("sha256") == item.digest }
            val answer = group.getJSONArray("answers").getJSONObject(item.index)
            val code = if (answer.isNull("code")) null else answer.getString("code")
            val expiry = if (answer.isNull("expiryText")) null else
                referenceDate(answer.getString("expiryText"), item.timestamp)
            val snapshot = CouponProcessingSnapshot(requireNotNull(sessions.getById(sid)), listOf(candidate),
                fields.getForCandidate(sid, id), boundaries.getForCandidate(sid, id))
            val presentation = requireNotNull(IntakePresentationAdapter().candidate(snapshot, id))
            val draft = requireNotNull(presentation.coupon)
            val review = requireNotNull(presentation.reviewFields)
            val entered = JSONObject()
            fun edit(name: String, shown: String?, suggestion: String?, value: String?): String? {
                val action = when {
                    shown != null && shown == value -> "unchanged"
                    value == null -> "confirmed_empty"
                    shown.isNullOrEmpty() && value == suggestion -> "confirmed_suggestion"
                    else -> "edited"
                }
                entered.put(name, action)
                return when (action) {
                    "unchanged" -> shown
                    "confirmed_suggestion" -> suggestion
                    else -> value
                }
            }
            val codeDraft = ReviewCodeDraft(draft.redeemCode.orEmpty(), review)
            val choice = (0 until codeDraft.count).firstOrNull {
                if (codeDraft.pending == code) true else {
                    codeDraft.next()
                    false
                }
            }
            when {
                choice != null -> {
                    codeDraft.confirm { check(it == code) }
                    entered.put("code", "confirmed_option")
                }
                draft.redeemCode != code || codeDraft.pending != null -> {
                    codeDraft.edit(code.orEmpty())
                    entered.put("code", "edited")
                }
                else -> entered.put("code", if (code == null) "confirmed_empty" else "unchanged")
            }
            val absence = if (code == null) CandidateReviewCodeAbsence.NOT_VISIBLE else null
            check(codeDraft.pending == null && !codeDraft.needsAbsenceChoice(absence))
            val coupon = draft.copy(
                storeName = requireNotNull(edit("store", draft.storeName,
                    review.store.suggestion.takeIf { review.store.label == FieldReviewLabel.CHECK_THIS }, answer.getString("store"))),
                description = requireNotNull(edit("offer", draft.description,
                    review.offer.suggestion.takeIf { review.offer.label == FieldReviewLabel.CHECK_THIS }, answer.getString("offer"))),
                redeemCode = codeDraft.accepted.ifBlank { null },
                expiryDate = edit("expiry", draft.expiryDate?.time?.toString(), null, expiry?.time?.toString())
                    ?.let { Date(it.toLong()) },
                extractionSource = Coupon.ExtractionSource.USER_EDITED
            )
            edits.put(id, entered)
            val simulated = CandidateReviewSaveCommand(coupon,
                codeAbsence = absence,
                expiryCorrection = expiry?.takeIf { it != draft.expiryDate }?.let {
                    PickedExpiryCorrection(sid, id, candidate.layoutRevision, it.time)
                })
            for (invalid in listOf(candidate.copy(ownershipAmbiguous = true), candidate.copy(layoutRevision = 1))) {
                candidates.update(invalid)
                check(resolve.accept(sid, id, simulated) is CandidateReviewResult.Invalid)
                candidates.update(candidate)
            }
            check(resolve.accept(sid, id, simulated.copy(coupon = coupon.copy(description = "")))
                is CandidateReviewResult.Invalid)
            check(db.couponDao().getAllCoupons().first().size == ids.size)
            val result = resolve.accept(sid, id, simulated)
            check(result is CandidateReviewResult.Accepted && !result.alreadyCommitted && ids.add(result.couponId))
            val saved = requireNotNull(repository.getCouponById(result.couponId))
            check(saved.storeName == answer.getString("store") && saved.description == answer.getString("offer") &&
                saved.expiryDate == expiry && saved.redeemCode == code) { "Reviewed fields changed for $id" }
            check(saved.codeState == if (code == null) Coupon.CodeState.NOT_VISIBLE else Coupon.CodeState.PRESENT)
            check(saved.expiryState == if (expiry == null) Coupon.ExpiryState.UNKNOWN else Coupon.ExpiryState.PRESENT)
            check(fields.getForCandidate(sid, id).count { it.source == "USER" && it.status == "ACCEPTED" } == 4)
            suspend {
                check(resolve.accept(sid, id, simulated) == result.copy(alreadyCommitted = true))
                check(repository.getCouponById(result.couponId) == saved)
            }
        }
        retries.forEach { it() }
        check(ids.size == 7 && db.couponDao().getAllCoupons().first().map { it.id }.toSet() == ids)
        return edits
    }

    private fun referenceDate(text: String, capture: Date): Date {
        val zone = ZoneId.of("Asia/Kolkata")
        val start = capture.toInstant().atZone(zone)
        Regex("""Expires in (\d+) days""").matchEntire(text)?.let {
            return Date.from(start.plusDays(it.groupValues[1].toLong()).toInstant())
        }
        val label = text.removePrefix("Valid till ")
        val short = label.count { it == ' ' } == 1
        val date = LocalDate.parse(if (short) "$label ${start.year}" else label,
            DateTimeFormatter.ofPattern("d MMM uuuu", Locale.ENGLISH))
        val day = date.atStartOfDay(zone)
        return Date.from((if (short) day.plusDays(1).minusNanos(1) else day).toInstant())
    }

    // Keep the production ink test, original JPEG, band extraction and both scaled digit reads.
    private fun hostRead(bitmap: Bitmap): RawOcrEngineCapture {
        val process = ProcessBuilder(System.getenv("GALLERY_FIVE_TESSERACT"),
            "stdin", "stdout", "-l", "eng", "--psm", "11", "tsv").start()
        process.outputStream.use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        val words = process.inputStream.bufferedReader().use { it.readLines() }.mapNotNull { row ->
            val columns = row.split('\t')
            if (columns.first() == "5") RawOcrNode(columns[11], null, null) else null
        }
        check(process.waitFor() == 0)
        return RawOcrEngineCapture("TESSERACT", "host", JSONObject(), null, 0L, 0L,
            words.joinToString(" ") { it.text }, emptyList(), emptyList(), words, emptyList())
    }
}
