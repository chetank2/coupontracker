package com.example.coupontracker.extraction

import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.couponprototype.*
import com.example.coupontracker.data.local.CouponCandidateBoundaryEvidence
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.local.CouponProcessingSession
import com.example.coupontracker.extraction.candidate.HybridCandidateAdapter
import com.example.coupontracker.extraction.candidate.FieldReader
import com.example.coupontracker.llm.gemma.GemmaVisionRuntime
import com.example.coupontracker.model.CouponModelStore
import com.example.coupontracker.network.SecureModelDownloader
import com.example.coupontracker.worker.CandidateCropReadyAnalysis
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Opt-in, synthetic crop in an isolated debug installation with an empty model slot. */
@RunWith(AndroidJUnit4::class)
class SelectableCouponModelTest {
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

    private fun input(): File {
        val args = InstrumentationRegistry.getArguments()
        val name = args.getString("couponModelFile")
        assumeTrue(!name.isNullOrBlank())
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.filesDir, "model-test").canonicalFile
        val file = File(root, requireNotNull(name)).canonicalFile
        check(file.parentFile == root && file.isFile)
        return file
    }

    @Test fun installedModelLabelsAnUncertainCrop() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val file = input()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val runtime = GemmaVisionRuntime(context)
        fun store() = CouponModelStore(context, SecureModelDownloader(context), runtime)
        val models = store()
        check(models.installed == null)
        try {
            file.inputStream().use {
                models.install(it, file.length(), file.name, args.getString("couponModelSha256").orEmpty()) {}
            }
            val selected = requireNotNull(models.installed)
            check(selected.selected && store().installed == selected)
            var calls = 0
            val analysis = HybridCandidateAdapter.project(row, session, "test", FieldReader.SELECTED_TEXT) { request ->
                models.suggest(selected, request) { calls++ }
            } as CandidateCropReadyAnalysis
            check(calls == 1 && !analysis.storeSupported && analysis.offerText == "20% off")
            check(analysis.reviewReadings.singleOrNull { it.reader == FieldReader.SELECTED_TEXT }?.text == "Sample Shop") {
                "Model did not point to the merchant of the synthetic crop"
            }
            models.select(false)
            check(store().installed?.selected == false)
        } finally {
            models.remove()
        }
    }
}
