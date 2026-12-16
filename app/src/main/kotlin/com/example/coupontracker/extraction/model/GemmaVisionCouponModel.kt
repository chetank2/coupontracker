package com.example.coupontracker.extraction.model

import android.graphics.Bitmap
import android.util.Log
import com.example.coupontracker.contract.CouponJsonContract
import com.example.coupontracker.extraction.vision.GemmaVisionPrompts
import com.example.coupontracker.extraction.vision.VisionRuntimePolicy
import com.example.coupontracker.llm.gemma.GemmaVisionRuntime
import com.example.coupontracker.llm.gemma.GemmaVisionGenerationBudget
import com.example.coupontracker.llm.gemma.GemmaVisionGenerationBudgetPolicy
import com.example.coupontracker.llm.gemma.GemmaVisionRuntime.VisionRequestOptions
import javax.inject.Inject
import kotlin.system.measureTimeMillis

/**
 * CouponExtractionModel adapter over the Gemma 3 Vision MediaPipe path.
 * Composition: GemmaVisionRuntime.runVisionInference(...) → CouponJsonContract.enforce(...).
 */
class GemmaVisionCouponModel @Inject constructor(
    private val runtime: GemmaVisionRuntime
) : CouponExtractionModel, RawVisionExtractionModel {

    override val mode: ModelMode = ModelMode.VLM_GEMMA

    override suspend fun extractFromText(
        ocrText: String,
        prompt: String,
        grammar: String?
    ): ModelExtractionResult {
        throw UnsupportedOperationException(
            "GemmaVisionCouponModel is vision-only; use GemmaTextCouponModel for text."
        )
    }

    override suspend fun extractFromImage(
        image: Bitmap,
        ocrText: String?,
        prompt: String
    ): ModelExtractionResult {
        val rawResult = extractRawFromImage(image, ocrText, prompt)
        return ModelExtractionResult(
            canonicalJson = CouponJsonContract.enforce(rawResult.canonicalJson),
            latencyMs = rawResult.latencyMs,
            usedFallback = false
        )
    }

    override suspend fun extractRawFromImage(
        image: Bitmap,
        ocrText: String?,
        prompt: String
    ): ModelExtractionResult {
        return extractRawFromImage(
            image = image,
            ocrText = ocrText,
            prompt = prompt,
            responseTimeoutMs = null
        )
    }

    suspend fun prepareVisionRuntime(
        stage: String = "vision",
        budget: GemmaVisionGenerationBudget =
            GemmaVisionGenerationBudgetPolicy.fieldSpanLabeling(0)
    ) {
        runtime.prepare(stage, budget)
    }

    suspend fun extractLayoutFromImage(
        image: Bitmap,
        prompt: String,
        ocrText: String? = null,
        policy: VisionRuntimePolicy = VisionRuntimePolicy.default()
    ): ModelExtractionResult {
        // Layout is visual topology only. Omitting global OCR both preserves that
        // authority boundary and leaves the bounded context budget for complete JSON.
        return extractRawFromImage(
            image = image,
            ocrText = null,
            prompt = prompt,
            options = VisionRequestOptions(
                stage = "layout",
                maxImageEdge = policy.layoutMaxImageEdge,
                responseTimeoutMs = policy.layoutResponseTimeoutMs,
                generationBudget = GemmaVisionGenerationBudgetPolicy.legacyLayout()
            )
        )
    }

    suspend fun extractRawFromImage(
        image: Bitmap,
        ocrText: String?,
        prompt: String,
        responseTimeoutMs: Long?
    ): ModelExtractionResult {
        return extractRawFromImage(
            image = image,
            ocrText = ocrText,
            prompt = prompt,
            options = VisionRequestOptions(
                responseTimeoutMs = responseTimeoutMs
                    ?: VisionRuntimePolicy.default().fieldLabelResponseTimeoutMs,
                generationBudget = GemmaVisionGenerationBudgetPolicy.fieldSpanLabeling(
                    ocrText.orEmpty().lineSequence().count { it.isNotBlank() }
                )
            )
        )
    }

    suspend fun extractRawFromImage(
        image: Bitmap,
        ocrText: String?,
        prompt: String,
        options: VisionRequestOptions
    ): ModelExtractionResult {
        lateinit var raw: String
        val latency = measureTimeMillis {
            val preserveFieldLabelContext = isFieldLabelPrompt(prompt)
            val ocrAnchors = compactOcrAnchors(
                ocrText = ocrText,
                preserveFieldLabelContext = preserveFieldLabelContext
            )
            val wireRows = if (options.stage == "field_labels" &&
                prompt.startsWith(GemmaVisionPrompts.CROP_EVIDENCE_PREFIX) &&
                ocrAnchors.isNotEmpty() && ocrAnchors == "\n$ocrText"
            ) {
                uniqueFieldRows(ocrAnchors, options.generationBudget.maxItems) ?: ocrAnchors
            } else ocrAnchors
            val multimodalPrompt = buildPromptWithAnchors(prompt, wireRows)
            if (preserveFieldLabelContext) {
                Log.d(
                    TAG,
                    "Running Gemma Vision field request promptChars=${multimodalPrompt.length} " +
                        "aliasCount=${fieldRoleAliasCount(ocrAnchors)}"
                )
            } else {
                Log.d(
                    TAG,
                    "Running Gemma Vision with compact prompt chars=${multimodalPrompt.length} " +
                        "anchorChars=${ocrAnchors.length}"
                )
            }
            raw = runtime.runVisionInferenceOrThrow(
                bitmap = image,
                prompt = multimodalPrompt,
                options = options
            )
        }
        val rawResponse = raw.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Gemma Vision returned an empty response.")
        return ModelExtractionResult(
            canonicalJson = rawResponse,
            latencyMs = latency,
            usedFallback = false
        )
    }

    companion object {
        internal fun buildMultimodalPrompt(basePrompt: String, ocrText: String?): String =
            buildPromptWithAnchors(basePrompt, compactOcrAnchors(
                ocrText = ocrText,
                preserveFieldLabelContext = isFieldLabelPrompt(basePrompt)
            ))

        private fun buildPromptWithAnchors(basePrompt: String, compactOcrAnchors: String): String = buildString {
            append(basePrompt)
            compactOcrAnchors.takeIf { it.isNotBlank() }?.let { anchors ->
                append("\nOCR:")
                append(anchors)
            }
        }

        internal fun compactOcrAnchors(
            ocrText: String?,
            preserveFieldLabelContext: Boolean = false
        ): String {
            if (ocrText.isNullOrBlank()) return ""
            if (preserveFieldLabelContext) {
                val fieldRows = compactFieldRoleRows(ocrText)
                if (fieldRows.isNotBlank() || ocrText.trimStart().startsWith("ALIASES:")) {
                    return fieldRows
                }
            }
            val normalized = ocrText
                .replace(Regex("""[ \t]+"""), " ")
                .lines()
                .map { it.trim().trim('|', '-', '•') }
                .filter { it.length >= MIN_ANCHOR_LENGTH }
                .filterNot(::isUiOrChromeNoise)

            val relevant = normalized.filter(::isCouponRelevantAnchor)
            val fieldLabelContext = if (preserveFieldLabelContext) {
                normalized
                    .filter(::isLikelyFieldLabelContextLine)
                    .take(MAX_FIELD_LABEL_CONTEXT_LINES)
            } else {
                emptyList()
            }
            val selected = (fieldLabelContext + relevant.ifEmpty { normalized })
                .distinctBy { it.lowercase() }
                .take(MAX_ANCHOR_LINES)

            return selected
                .joinToString(separator = "\n", prefix = "\n")
                .take(MAX_ANCHOR_CHARS)
        }

        /** Only the default reader gets shorter rows. Keep the original request for budgeting and restoration. */
        private fun uniqueFieldRows(anchors: String, expected: Int): String? {
            val lines = anchors.removePrefix("\n").lines()
            if (expected !in 1..MAX_ANCHOR_LINES || lines.size != expected + 1 ||
                !FIELD_ROLE_ALLOWLIST.matches(lines.first())
            ) return null
            // compactFieldRoleRows already checked the exact aliases, order and character limit.
            val seen = mutableSetOf<String>()
            val result = StringBuilder()
            for (row in lines.drop(1)) {
                val parts = row.split('|')
                if (parts.size != 3) return null
                val (alias, bounds, text) = parts
                val (left, top, right, bottom) = bounds.split(',').map { it.toIntOrNull() ?: return null }
                if (left < 0 || top < 0 || right <= left || bottom <= top ||
                    text.isBlank() || text != text.trim() || text.any(Char::isISOControl) ||
                    FIELD_MARKER.containsMatchIn(text)
                ) return null
                val key = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFKC)
                    .lowercase().filter(Char::isLetterOrDigit)
                if (key.isEmpty() || !seen.add(key)) return null
                result.append('\n').append(alias).append('|').append(text)
            }
            return result.toString()
        }

        /** Preserves complete request-local alias rows; never slices an OCR row mid-value. */
        internal fun compactFieldRoleRows(ocrText: String): String {
            val lines = ocrText.lineSequence()
                .map(String::trim)
                .filter(String::isNotBlank)
                .toList()
            val allowlist = lines.firstOrNull()?.takeIf(FIELD_ROLE_ALLOWLIST::matches)
                ?: return ""
            val rows = lines.drop(1)
                .filter(FIELD_ROLE_ROW::matches)
                .distinctBy { it.substringBefore('|') }
                .toList()
            val allowedAliases = REQUEST_ALIAS.findAll(allowlist).map { it.value }.toList()
            if (allowedAliases != rows.map { it.substringBefore('|') }) return ""

            val completePayload = (listOf(allowlist) + rows).joinToString("\n")
            return completePayload.takeIf { it.length <= MAX_ANCHOR_CHARS }
                ?.let { "\n$it" }
                .orEmpty()
        }

        internal fun fieldRoleAliasCount(compactRows: String): Int = compactRows
            .lineSequence()
            .map(String::trim)
            .count(FIELD_ROLE_ROW::matches)

        internal fun isFieldLabelPrompt(prompt: String): Boolean {
            if (prompt.startsWith(GemmaVisionPrompts.CROP_EVIDENCE_PREFIX)) return true
            if (prompt.startsWith(GemmaVisionPrompts.CROP_FIELD_LABELS.substringBefore("Example format:"))) return true
            val normalized = prompt.lowercase()
            return "field" in normalized &&
                "cs" in normalized && "es" in normalized &&
                "no_code_needed" in normalized
        }

        private fun isCouponRelevantAnchor(line: String): Boolean {
            val lower = line.lowercase()
            return COUPON_ANCHOR_KEYWORDS.any(lower::contains) ||
                COUPON_CODE_PATTERN.containsMatchIn(line) ||
                MONEY_OR_PERCENT_PATTERN.containsMatchIn(line)
        }

        private fun isLikelyFieldLabelContextLine(line: String): Boolean {
            if (isCouponRelevantAnchor(line)) return true
            if (looksLikeExpiryOrMetadata(line)) return false
            val letters = line.filter(Char::isLetter)
            if (letters.length < 3) return false
            val tokens = line.split(Regex("""\s+"""))
                .map { it.trim(',', '.', ':', ';') }
                .filter { it.any(Char::isLetter) }
            if (tokens.isEmpty() || tokens.size > MAX_FIELD_LABEL_CONTEXT_TOKENS) return false
            val alphaNumeric = line.filter { it.isLetterOrDigit() || it.isWhitespace() }
            val allCapsWords = tokens.count { token ->
                token.filter(Char::isLetter).let { word ->
                    word.length >= 3 && word.all(Char::isUpperCase)
                }
            }
            val titleCaseWords = tokens.count { token ->
                token.firstOrNull(Char::isLetter)?.isUpperCase() == true &&
                    token.dropWhile { !it.isLetter() }.drop(1).all { !it.isLetter() || it.isLowerCase() }
            }
            val compact = alphaNumeric.replace(Regex("""\s+"""), "")
            return allCapsWords >= 1 ||
                titleCaseWords >= 1 ||
                (tokens.size <= 4 && compact.length in 4..36)
        }

        private fun looksLikeExpiryOrMetadata(line: String): Boolean {
            val lower = line.lowercase()
            return lower.contains("expires") ||
                lower.contains("valid") ||
                lower.contains("terms") ||
                lower.contains("conditions") ||
                Regex("""^\d{1,2}\s*(?:days?|hours?|hrs?)$""", RegexOption.IGNORE_CASE).matches(line)
        }

        private fun isUiOrChromeNoise(line: String): Boolean {
            val lower = line.lowercase()
            if (lower in UI_NOISE_WORDS) return true
            if (STATUS_BAR_PATTERN.matches(line)) return true
            if (RATING_ONLY_PATTERN.matches(line)) return true
            return UI_NOISE_WORDS.any { noise ->
                lower == noise || lower.startsWith("$noise ") || lower.endsWith(" $noise")
            }
        }

        private const val TAG = "GemmaVisionCouponModel"
        private const val MIN_ANCHOR_LENGTH = 3
        private const val MAX_ANCHOR_LINES = 8
        private const val MAX_ANCHOR_CHARS = 360
        private const val MAX_FIELD_LABEL_CONTEXT_LINES = 5
        private const val MAX_FIELD_LABEL_CONTEXT_TOKENS = 5
        private val COUPON_ANCHOR_KEYWORDS = listOf(
            "you won",
            "cashback",
            "off",
            "code",
            "coupon",
            "expires",
            "valid",
            "minimum",
            "min ",
            "save",
            "flat"
        )
        private val UI_NOISE_WORDS = setOf(
            "details",
            "redeem",
            "redeem now",
            "copy",
            "rate this voucher",
            "vouchers",
            "active",
            "lifetime",
            "lte",
            "volte",
            "5g",
            "4g"
        )
        private val STATUS_BAR_PATTERN = Regex("""(?i)^\s*(?:\d{1,2}:\d{2}|[45]g|lte|volte|wi-?fi|wifi|\d{1,3}%|[a-z]{1,2})\s*$""")
        private val RATING_ONLY_PATTERN = Regex("""^\s*[★☆]?\s*\d(?:\.\d{1,2})?\s*$""")
        private val REQUEST_ALIAS = Regex("S[1-9][0-9]*")
        private val FIELD_MARKER = Regex("""(?i)\bS[0-9]+\b|ALIASES:""")
        private val FIELD_ROLE_ALLOWLIST = Regex(
            """ALIASES:\[(?:"S[1-9][0-9]*"(?:,"S[1-9][0-9]*")*)?]"""
        )
        private val FIELD_ROLE_ROW = Regex("""S[1-9][0-9]*\|-?\d+,-?\d+,-?\d+,-?\d+\|[^\r\n]+""")
        private val COUPON_CODE_PATTERN = Regex("""\b(?=[A-Z0-9-]*\d)[A-Z0-9][A-Z0-9-]{5,39}\b""")
        private val MONEY_OR_PERCENT_PATTERN = Regex("""(?:₹|rs\.?|inr|\d+\s*%)""", RegexOption.IGNORE_CASE)
    }
}
