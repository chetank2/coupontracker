package com.example.coupontracker.extraction.model

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.example.couponprototype.CouponFieldHarness
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.data.preferences.SecurePreferencesManager
import com.example.coupontracker.domain.processing.CandidateCompleteness
import com.example.coupontracker.extraction.candidate.LayoutAdjudicationJsonParser
import com.example.coupontracker.extraction.candidate.VisualRole
import com.example.coupontracker.extraction.vision.GemmaVisionPrompts
import com.example.coupontracker.extraction.vision.VisionCodeObservation
import com.example.coupontracker.extraction.vision.VisionFieldJsonParser
import com.example.coupontracker.extraction.vision.VisionVerificationConfig
import com.example.coupontracker.llm.gemma.GemmaVisionBlockReason
import com.example.coupontracker.llm.gemma.GemmaVisionGateDecision
import com.example.coupontracker.llm.gemma.GemmaVisionGenerationBudgetPolicy
import com.example.coupontracker.llm.gemma.GemmaVisionRuntime
import com.example.coupontracker.llm.gemma.LiteRtVisionReply
import com.example.coupontracker.llm.gemma.LiteRtVisionRequest
import com.example.coupontracker.model.CouponVisionModelStore
import com.example.coupontracker.model.ModelInputException
import com.example.coupontracker.model.VisionCapability
import com.example.coupontracker.model.VisionSelection
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Each image sequence uses one immutable choice. A changed or unavailable choice cannot fall through to Gemma. */
@Singleton
class SelectedCouponVision @Inject constructor(
    private val store: CouponVisionModelStore,
    private val preferences: SecurePreferencesManager,
    private val runtime: GemmaVisionRuntime
) {
    internal val selection get() = store.selection

    internal suspend fun gate(choice: VisionSelection, role: VisionCapability): GemmaVisionGateDecision {
        val verified = choice.active?.capability
        val denied = when {
            !preferences.isGemmaVisionVerifierEnabled() -> GemmaVisionBlockReason.USER_DISABLED
            verified == null -> GemmaVisionBlockReason.MODEL_NOT_INSTALLED
            role != verified && !(verified == VisionCapability.LAYOUT_AND_FIELDS && (role.layout || role.fields)) ->
                GemmaVisionBlockReason.INCOMPATIBLE_RUNTIME
            !store.current(choice) -> GemmaVisionBlockReason.RUNTIME_NOT_READY
            else -> null
        }
        return GemmaVisionGateDecision(requested = true, allowed = denied == null, blockReason = denied)
    }

    internal suspend fun infer(
        choice: VisionSelection, role: VisionCapability, bitmap: Bitmap, prompt: String,
        options: GemmaVisionRuntime.VisionRequestOptions
    ): String {
        val offer = role == VisionCapability.OFFER_ONLY
        if (offer) require(prompt == CouponFieldHarness.OFFER_PROMPT)
        val reply = if (offer) LiteRtVisionReply.OFFER_LINE else LiteRtVisionReply.JSON
        check(gate(choice, role).allowed)
        val request = LiteRtVisionRequest(
            requireNotNull(choice.active).filename, prompt, reply,
            minOf(reply.maxTokens, options.generationBudget.maxOutputTokens),
            if (offer) 512 else options.maxImageEdge
        )
        val value = runtime.inferLiteRt(bitmap, request, options.responseTimeoutMs) {
            check(gate(choice, role).allowed)
            options.onAdmitted()
            check(gate(choice, role).allowed)
        }
        check(gate(choice, role).allowed)
        return value
    }
}

/** Identical instructions with changing pixels. No imported coupon is ever used during setup. */
internal class VisionCapabilityCheck(private val runtime: GemmaVisionRuntime, private val filename: String) {
    suspend fun verify(role: VisionCapability) {
        try {
            if (role == VisionCapability.OFFER_ONLY) {
                sample("", "25% off") { offer(it, mapOf(1 to "25% off"), 1) }
                sample("40% off", "") { offer(it, mapOf(0 to "40% off"), 0) }
                sample("Orders", "Account") { offer(it, mapOf(0 to "Orders", 1 to "Account"), null) }
            }
            if (role.layout) {
                sample("Market", "25% off") { layout(it, VisualRole.COUPON) }
                sample("Orders", "Account") { layout(it, VisualRole.NON_COUPON) }
            }
            if (role.fields) {
                sample("Market", "25% off", "Code ABC123", "Expires 31 Dec") { fields(it, true) }
                sample("Market", "25% off") { fields(it, false) }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            throw ModelInputException("This model didn’t pass the selected image checks. Try another capability or model.")
        }
    }

    private suspend fun sample(top: String, bottom: String, vararg extra: String, test: suspend (Bitmap) -> Unit) {
        currentCoroutineContext().ensureActive()
        val bitmap = Bitmap.createBitmap(512, 384, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                typeface = Typeface.DEFAULT_BOLD
                textSize = 48f
            }
            canvas.drawText(top, 40f, 100f, pen)
            canvas.drawText(bottom, 40f, 300f, pen)
            pen.textSize = 34f
            extra.forEachIndexed { index, line -> canvas.drawText(line, 40f, 165f + index * 50f, pen) }
            test(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    private suspend fun offer(image: Bitmap, lines: Map<Int, String>, expected: Int?) {
        val request = LiteRtVisionRequest(filename, CouponFieldHarness.OFFER_PROMPT, LiteRtVisionReply.OFFER_LINE)
        val raw = runtime.inferLiteRt(image, request, VisionVerificationConfig.FIELD_LABEL_RESPONSE_TIMEOUT_MS)
        check(CouponFieldHarness.offerPointer(raw, lines) == expected)
    }

    private suspend fun layout(image: Bitmap, expected: VisualRole) {
        val request = LiteRtVisionRequest(
            filename, GemmaVisionPrompts.layoutAdjudication(listOf("R1")), LiteRtVisionReply.JSON,
            GemmaVisionGenerationBudgetPolicy.measuredClassification(1).maxOutputTokens
        )
        val raw = runtime.inferLiteRt(image, request, VisionVerificationConfig.LAYOUT_RESPONSE_TIMEOUT_MS)
        val row = LayoutAdjudicationJsonParser().parse(raw, setOf("R1")).proposals.single()
        check(row.visualRole == expected && row.completeness == CandidateCompleteness.COMPLETE)
    }

    private suspend fun fields(image: Bitmap, printed: Boolean) {
        val parser = VisionFieldJsonParser()
        suspend fun ask(prompt: String, count: Int = 0): String = runtime.inferLiteRt(
            image, LiteRtVisionRequest(
                filename, prompt, LiteRtVisionReply.JSON,
                GemmaVisionGenerationBudgetPolicy.fieldSpanLabeling(count).maxOutputTokens,
                VisionVerificationConfig.LAYOUT_MAX_IMAGE_EDGE
            ), VisionVerificationConfig.FIELD_LABEL_RESPONSE_TIMEOUT_MS
        )
        val prompt = GemmaVisionCouponModel.buildMultimodalPrompt(
            GemmaVisionPrompts.cropEvidenceLabels(null, "S1", listOf("S2"), false),
            """ALIASES:["S1","S2"]
S1|40,52,245,100|Market
S2|40,252,250,300|25% off"""
        )
        val evidence = parser.parseStrictFieldLabels(
            ask(prompt, 2), deferCodeRole = true, boundStore = listOf("S1"), boundOffer = listOf("S2")
        )
        check(evidence.fieldFailures.isEmpty() && evidence.layoutState == Coupon.LayoutState.COMPLETE &&
            evidence.roleSpanIds.store == listOf("S1") &&
            evidence.roleSpanIds.offer == listOf("S2") && evidence.fields.expiry.state ==
            if (printed) Coupon.ExpiryState.PRESENT else Coupon.ExpiryState.NOT_VISIBLE)
        check(parser.parseImageOnlyCodeArea(ask(GemmaVisionPrompts.CODE_AREA_IMAGE_ONLY)) ==
            if (printed) VisionCodeObservation.TOKEN_VISIBLE else VisionCodeObservation.OFFER_ONLY)
        check(parser.parseImageOnlyExpiry(ask(GemmaVisionPrompts.EXPIRY_IMAGE_ONLY)) ==
            if (printed) Coupon.ExpiryState.PRESENT else Coupon.ExpiryState.NOT_VISIBLE)
        val ids = mapOf("sample:0" to 0, "sample:1" to 1)
        val fields = setOf("description")
        val lines = mapOf("sample:0" to "Market", "sample:1" to "25% off")
        val pointers = CouponFieldHarness.parse(ask(CouponFieldHarness.prompt(fields, lines), 2), fields, ids)
        check(pointers == mapOf("description" to listOf(1)))
    }
}
