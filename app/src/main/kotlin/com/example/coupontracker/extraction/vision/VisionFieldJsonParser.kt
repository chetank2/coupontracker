package com.example.coupontracker.extraction.vision

import android.graphics.Rect
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.llm.gemma.StrictJsonEnvelopeFailure
import com.example.coupontracker.llm.gemma.StrictJsonEnvelopeNormalizer
import com.example.coupontracker.llm.gemma.StrictJsonEnvelopeResult
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import javax.inject.Inject

enum class VisionFieldLabelSchemaFailureCode {
    JSON_OBJECT_INVALID,
    JSON_FRAMING_INVALID,
    JSON_SYNTAX_INVALID,
    ROOT_KEYS_MISMATCH,
    LAYOUT_STATE_INVALID,
    CODE_STATE_INVALID,
    EXPIRY_STATE_INVALID,
    VISIBILITY_TYPE_INVALID,
    CONFIDENCE_TYPE_INVALID,
    CONFIDENCE_RANGE_INVALID,
    ROLE_ARRAY_KIND_INVALID,
    ROLE_ID_INVALID
}

enum class VisionRoleArrayJsonKind {
    NULL,
    STRING,
    NUMBER,
    BOOLEAN,
    OBJECT,
    OTHER
}

class VisionFieldLabelSchemaException(
    val failureCode: VisionFieldLabelSchemaFailureCode,
    val roleKey: String? = null,
    val roleJsonKind: VisionRoleArrayJsonKind? = null,
    val rootShape: String? = null
) : IllegalArgumentException(
    listOfNotNull(failureCode.name, roleKey, roleJsonKind?.name).joinToString(":")
) {
    val diagnosticCode: String get() = listOfNotNull(message, rootShape).joinToString(":")
}

class VisionFieldJsonParser @Inject constructor() {

    fun parse(raw: String): VisionFieldExtraction {
        val root = JSONObject(extractJsonObject(raw, "vision field response"))
        if (root.has("ls") || root.has("s") || root.has("sv") || root.has("cs") || root.has("es")) {
            val labels = parseCompactFieldLabels(root, raw)
            val card = labels.toLegacyCard()
            return VisionFieldExtraction(
                cards = listOf(card),
                activeCard = card,
                confidence = labels.confidence,
                rawEvidence = raw
            )
        }
        if (root.has("fields")) {
            val labels = parseFieldLabels(root, raw)
            val card = labels.toLegacyCard()
            return VisionFieldExtraction(
                cards = listOf(card),
                activeCard = card,
                confidence = labels.confidence,
                rawEvidence = raw
            )
        }
        val cardsArray = root.optJSONArray("cards")
            ?: throw IllegalArgumentException("Vision field response missing cards[]")
        val cards = buildList {
            for (i in 0 until cardsArray.length()) {
                val item = cardsArray.optJSONObject(i)
                    ?: throw IllegalArgumentException("Malformed card at index $i")
                add(parseCard(item))
            }
        }
        require(cards.isNotEmpty()) { "Vision field response contains no cards" }

        val activeCard = cards.firstOrNull { it.active }
            ?: cards.maxWithOrNull(
                compareBy<VisionCouponCard> { it.layoutState == Coupon.LayoutState.MODAL_FOREGROUND }
                    .thenBy { it.confidence }
            )
        return VisionFieldExtraction(
            cards = cards,
            activeCard = activeCard,
            confidence = parseConfidence(root, cards.map { it.confidence }.average().toFloat()),
            rawEvidence = raw
        )
    }

    fun parseLayout(raw: String): VisionLayoutResult {
        val root = JSONObject(extractJsonObject(raw, "layout response"))
        rejectFinalFields(root)
        val cardsArray = root.firstArray("cards", "couponCards", "regions", "items")
            ?: throw IllegalArgumentException("Vision layout response missing cards[]")
        val cards = buildList {
            for (i in 0 until cardsArray.length()) {
                val item = cardsArray.optJSONObject(i)
                    ?: throw IllegalArgumentException("Malformed layout card at index $i")
                rejectFinalFields(item)
                add(parseLayoutCard(item, i))
            }
        }
        require(cards.isNotEmpty()) { "Vision layout response contains no cards" }
        val layoutState = parseState(
            raw = root.optString("layoutState", root.optString("layout", Coupon.LayoutState.LOW_CONFIDENCE)),
            valid = VALID_LAYOUT_STATES,
            field = "layoutState"
        )
        val active = cards.firstOrNull { it.active || it.modal }
            ?: cards.maxWithOrNull(compareBy<VisionLayoutCard> { it.confidence }.thenBy { it.bounds.h * it.bounds.w })
        val confidence = parseConfidence(root, cards.map { it.confidence }.average().toFloat())
        return VisionLayoutResult(
            cards = cards,
            activeCard = active,
            confidence = confidence,
            layoutState = layoutState,
            rawEvidence = raw
        )
    }

    fun parseLayoutIntent(raw: String): VisionLayoutIntent {
        val root = JSONObject(extractJsonObject(raw, "layout intent response"))
        val layoutState = parseStateOrDefault(
            raw = root.optNullableToken("ls", "layoutState", "layout"),
            valid = VALID_LAYOUT_STATES,
            default = Coupon.LayoutState.LOW_CONFIDENCE
        )
        val cardsArray = root.firstArray("cards", "couponCards", "regions", "items")
        val cardHasForegroundIntent = if (cardsArray == null) {
            false
        } else {
            (0 until cardsArray.length()).any { index ->
                val item = cardsArray.optJSONObject(index) ?: return@any false
                val itemLayoutState = parseStateOrDefault(
                    raw = item.optNullableToken("ls", "layoutState", "layout"),
                    valid = VALID_LAYOUT_STATES,
                    default = Coupon.LayoutState.LOW_CONFIDENCE
                )
                itemLayoutState == Coupon.LayoutState.MODAL_FOREGROUND ||
                    item.optBoolean("active", false) ||
                    item.optBoolean("foreground", false) ||
                    item.optBoolean("modal", false)
            }
        }
        return VisionLayoutIntent(
            layoutState = layoutState,
            confidence = parseConfidence(root, 0.5f),
            foregroundOrModal = layoutState == Coupon.LayoutState.MODAL_FOREGROUND || cardHasForegroundIntent,
            rawEvidence = raw
        )
    }

    fun parseFieldLabels(raw: String): VisionFieldLabelResult {
        val root = JSONObject(extractJsonObject(raw, "field-label response"))
        if (root.has("ls") || root.has("s") || root.has("cs") || root.has("es")) {
            return parseStrictCompactFieldLabels(root, raw)
        }
        return parseFieldLabels(root, raw)
    }

    private fun strictEnvelope(raw: String): StrictJsonEnvelopeResult.Complete =
        when (val inspected = StrictJsonEnvelopeNormalizer.inspect(raw)) {
            is StrictJsonEnvelopeResult.Complete -> inspected
            StrictJsonEnvelopeResult.Incomplete -> throw VisionFieldLabelSchemaException(
                VisionFieldLabelSchemaFailureCode.JSON_SYNTAX_INVALID
            )
            is StrictJsonEnvelopeResult.Rejected -> throw VisionFieldLabelSchemaException(
                when (inspected.failure) {
                    StrictJsonEnvelopeFailure.FRAMING_INVALID ->
                        VisionFieldLabelSchemaFailureCode.JSON_FRAMING_INVALID
                    StrictJsonEnvelopeFailure.SYNTAX_INVALID ->
                        VisionFieldLabelSchemaFailureCode.JSON_SYNTAX_INVALID
                }
            )
        }

    internal fun parseImageOnlyCodeArea(raw: String): VisionCodeObservation {
        val root = JSONObject(strictEnvelope(raw).canonicalJson)
        if (root.namesSet() != setOf("codeArea")) {
            throw VisionFieldLabelSchemaException(VisionFieldLabelSchemaFailureCode.ROOT_KEYS_MISMATCH)
        }
        return requireCodeObservation(root.get("codeArea"))
    }

    internal fun parseImageOnlyExpiry(raw: String): String {
        val root = JSONObject(strictEnvelope(raw).canonicalJson)
        if (root.namesSet() != setOf("expiry")) {
            throw VisionFieldLabelSchemaException(VisionFieldLabelSchemaFailureCode.ROOT_KEYS_MISMATCH)
        }
        return root.get("expiry").let { value ->
            when (value) {
                Coupon.ExpiryState.PRESENT, Coupon.ExpiryState.NOT_VISIBLE, Coupon.ExpiryState.UNKNOWN -> value as String
                else -> throw VisionFieldLabelSchemaException(VisionFieldLabelSchemaFailureCode.EXPIRY_STATE_INVALID)
            }
        }
    }

    private fun requireCodeObservation(value: Any): VisionCodeObservation =
        VisionCodeObservation.entries.firstOrNull { it.name == value }
            ?: throw VisionFieldLabelSchemaException(VisionFieldLabelSchemaFailureCode.CODE_STATE_INVALID, "codeArea")

    /** Active field-Gemma contract. Legacy schemas remain available only to legacy callers. */
    fun parseStrictFieldLabels(
        raw: String,
        confirmedCodeAlias: String? = null,
        confirmedCodeText: String? = null,
        hasUniqueExpiryOcr: Boolean = false,
        deferCodeRole: Boolean = false,
        noCodeGrounded: Boolean = false,
        boundStore: List<String> = emptyList(),
        boundOffer: List<String> = emptyList(),
        allowRoleEchoes: Boolean = false,
        storeGrounded: Boolean = false,
        printedExpiryEvidence: Set<String> = emptySet(),
        validateFieldsSeparately: Boolean = false
    ): VisionFieldLabelResult {
        val envelope = strictEnvelope(raw)
        val root = JSONObject(envelope.canonicalJson)
        if (root.has("codeArea") || root.has("codePrinted") || root.has("expiryPrinted") ||
            root.has("codeVisible") || root.has("expiryVisible") ||
            root.opt("expiry").isVisibilityValue() || root.opt("code").isVisibilityValue() ||
            root.opt("store").isVisibilityValue() || root.opt("offer").isVisibilityValue()
        ) {
            return parseCropEvidence(
                root, envelope.canonicalJson, confirmedCodeAlias, deferCodeRole, noCodeGrounded,
                boundStore, boundOffer, allowRoleEchoes, storeGrounded,
                confirmedCodeText, printedExpiryEvidence, validateFieldsSeparately
            )
        }
        if (deferCodeRole) {
            if (root.namesSet() != NAMED_CROP_FIELD_KEYS - "code") {
                throw VisionFieldLabelSchemaException(VisionFieldLabelSchemaFailureCode.ROOT_KEYS_MISMATCH)
            }
            root.put("code", Coupon.CodeState.UNKNOWN)
        }
        return parseStrictCompactFieldLabels(
            root = if (root.namesSet() == NAMED_CROP_FIELD_KEYS) {
                expandNamedCropFields(root, confirmedCodeAlias, confirmedCodeText, hasUniqueExpiryOcr)
            } else root,
            raw = envelope.canonicalJson
        )
    }

    private fun Any?.isVisibilityValue(): Boolean = this is Boolean || this === JSONObject.NULL

    private fun parseCropEvidence(
        root: JSONObject,
        raw: String,
        confirmedCodeAlias: String?,
        deferCodeRole: Boolean,
        noCodeGrounded: Boolean,
        boundStore: List<String>,
        boundOffer: List<String>,
        allowRoleEchoes: Boolean,
        storeGrounded: Boolean,
        confirmedCodeText: String?,
        printedExpiryEvidence: Set<String>,
        validateFieldsSeparately: Boolean
    ): VisionFieldLabelResult {
        val expiryKey = listOf("expiryPrinted", "expiryVisible", "expiry").firstOrNull(root::has) ?: "expiry"
        val codeKey = listOf("codeArea", "codePrinted", "codeVisible", "code").firstOrNull(root::has) ?: "code"
        val keys = setOf("layout", "offer", expiryKey) +
            (if (storeGrounded) emptySet() else setOf("store")) +
            (if (deferCodeRole) emptySet() else setOf(codeKey))
        if (root.namesSet() != keys) {
            throw VisionFieldLabelSchemaException(VisionFieldLabelSchemaFailureCode.ROOT_KEYS_MISMATCH)
        }
        fun visibility(key: String): Boolean? = when (root.get(key)) {
            true, "PRESENT", "true" -> true
            false, "NOT_VISIBLE", "false" -> false
            JSONObject.NULL, "UNKNOWN", "null" -> null
            else -> throw VisionFieldLabelSchemaException(VisionFieldLabelSchemaFailureCode.VISIBILITY_TYPE_INVALID, key)
        }
        fun selectedAliases(key: String, bound: List<String>): List<String> = when (val value = root.get(key)) {
            true -> bound.ifEmpty {
                throw VisionFieldLabelSchemaException(VisionFieldLabelSchemaFailureCode.ROLE_ID_INVALID, key)
            }
            false, JSONObject.NULL -> emptyList()
            else -> {
                val values = when {
                    value is String && (value.isAliasList() || allowRoleEchoes) -> listOf(value)
                    value is JSONArray -> (0 until value.length()).map { index ->
                        when (val selection = value.get(index)) {
                            is String -> selection
                            is Int -> if (selection > 0) "S$selection" else invalidRoleId(key)
                            else -> invalidRoleId(key)
                        }
                    }
                    else -> root.requiredStrictStringArray(key)
                }
                values.flatMap { if (it.isAliasList()) it.split(',').map(String::trim) else listOf(it) }.distinct()
            }
        }
        val failures = mutableMapOf<String, String>()
        fun <T> readField(field: String, fallback: T, read: () -> T): T = try {
            read()
        } catch (error: VisionFieldLabelSchemaException) {
            if (!validateFieldsSeparately) throw error
            failures[field] = "VLM_MALFORMED_RESPONSE:${error.diagnosticCode}"
            fallback
        }
        val store = if (storeGrounded) emptyList() else readField("STORE", emptyList()) {
            selectedAliases("store", boundStore)
        }
        val offer = readField("OFFER", emptyList()) { selectedAliases("offer", boundOffer) }
        if (confirmedCodeAlias != null && (confirmedCodeAlias in store || confirmedCodeAlias in offer)) {
            readField("CODE", Unit) { invalidRoleId("code") }
        }
        val codeObservation = if (codeKey == "codeArea") readField("CODE", null) {
            requireCodeObservation(root.get(codeKey))
        } else null
        val codeVisible = readField("CODE", null) {
            when {
                deferCodeRole -> null
                codeKey == "codeArea" -> when (codeObservation) {
                    VisionCodeObservation.TOKEN_VISIBLE -> true
                    VisionCodeObservation.OFFER_ONLY, VisionCodeObservation.READABLE_NO_TOKEN -> false
                    VisionCodeObservation.UNCLEAR, null -> null
                }
                confirmedCodeAlias != null && root.get(codeKey) == confirmedCodeText -> true
                else -> visibility(codeKey)
            }
        }
        val codeState = when (codeVisible) {
            true -> Coupon.CodeState.PRESENT
            false -> if (noCodeGrounded) Coupon.CodeState.NO_CODE_NEEDED else Coupon.CodeState.NOT_VISIBLE
            null -> Coupon.CodeState.UNKNOWN
        }
        val expiryEcho = root.get(expiryKey) as? String
        val expiryVisible = readField("EXPIRY", null) {
            if (expiryEcho != null && printedExpiryEvidence.any {
                    it.equals(expiryEcho.trim(), ignoreCase = true)
                }) true else visibility(expiryKey)
        }
        val expiryState = when (expiryVisible) {
            true -> Coupon.ExpiryState.PRESENT
            false -> Coupon.ExpiryState.NOT_VISIBLE
            null -> Coupon.ExpiryState.UNKNOWN
        }
        val compact = JSONObject()
            .put("ls", root.get("layout"))
            .put("cs", codeState)
            .put("es", expiryState)
            .put("sv", storeGrounded || store.isNotEmpty())
            .put("dv", offer.isNotEmpty())
            .put("cv", codeVisible == true || codeState == Coupon.CodeState.NO_CODE_NEEDED)
            .put("ev", expiryVisible == true)
            .put("conf", 0.0)
            .put("sr", JSONArray(store))
            .put("dr", JSONArray(offer))
            .put("cr", JSONArray(listOfNotNull(confirmedCodeAlias.takeIf { codeVisible == true })))
            .put("er", JSONArray())
        return parseStrictCompactFieldLabels(compact, raw).copy(
            expiryUsesCropOcr = true, fieldFailures = failures.toMap(), codeObservation = codeObservation
        )
    }

    private fun invalidRoleId(key: String): Nothing =
        throw VisionFieldLabelSchemaException(VisionFieldLabelSchemaFailureCode.ROLE_ID_INVALID, key)

    private fun String.isAliasList(): Boolean =
        split(',').all { it.trim().matches(Regex("S[1-9][0-9]*")) }

    private fun expandNamedCropFields(
        root: JSONObject,
        confirmedCodeAlias: String?,
        confirmedCodeText: String?,
        hasUniqueExpiryOcr: Boolean
    ): JSONObject {
        val store = root.get("store")
        val offer = root.get("offer")
        val code = root.get("code")
        val expiry = root.get("expiry")
        // Echoes only confirm the existing crop evidence. They never supply field text.
        val confirmsCode = confirmedCodeAlias != null && code is String &&
            (code == Coupon.CodeState.PRESENT || code == confirmedCodeAlias ||
                (code == confirmedCodeText && code !in VALID_CODE_STATES))
        val codeState = when {
            code is JSONArray || confirmsCode -> Coupon.CodeState.PRESENT
            code in setOf(Coupon.CodeState.UNKNOWN, Coupon.CodeState.NOT_VISIBLE, Coupon.CodeState.NO_CODE_NEEDED) -> code
            else -> throw VisionFieldLabelSchemaException(
                VisionFieldLabelSchemaFailureCode.CODE_STATE_INVALID,
                rootShape = "namedCodeKind=${if (code is String) "STRING" else "NON_STRING"};ocrBinding=${confirmedCodeAlias != null}"
            )
        }
        val expiryState = when {
            expiry is JSONArray -> Coupon.ExpiryState.PRESENT
            expiry == Coupon.ExpiryState.PRESENT && !hasUniqueExpiryOcr -> JSONObject.NULL
            else -> expiry
        }
        return JSONObject()
            .put("ls", root.get("layout"))
            .put("cs", codeState)
            .put("es", expiryState)
            .put("sv", store is JSONArray && store.length() > 0)
            .put("dv", offer is JSONArray && offer.length() > 0)
            .put("cv", codeState == Coupon.CodeState.PRESENT || codeState == Coupon.CodeState.NO_CODE_NEEDED)
            .put("ev", expiryState == Coupon.ExpiryState.PRESENT)
            .put("conf", 0.0)
            .put("sr", store)
            .put("dr", offer)
            .put("cr", when {
                code is JSONArray -> code
                confirmsCode -> JSONArray(listOfNotNull(confirmedCodeAlias))
                else -> JSONArray()
            })
            .put("er", expiry as? JSONArray ?: JSONArray())
    }

    private fun parseStrictCompactFieldLabels(
        root: JSONObject,
        raw: String
    ): VisionFieldLabelResult {
        if (root.namesSet() != STRICT_COMPACT_FIELD_LABEL_KEYS) {
            val keys = root.namesSet()
            val known = keys.intersect(NAMED_CROP_FIELD_KEYS + STRICT_COMPACT_FIELD_LABEL_KEYS)
            throw VisionFieldLabelSchemaException(
                VisionFieldLabelSchemaFailureCode.ROOT_KEYS_MISMATCH,
                rootShape = "known=${known.sorted().joinToString(",")};other=${keys.size - known.size}"
            )
        }
        val confidence = root.requireStrictDiagnosticConfidence()
        val layoutState = root.requireStrictState(
            key = "ls",
            valid = VALID_LAYOUT_STATES,
            failureCode = VisionFieldLabelSchemaFailureCode.LAYOUT_STATE_INVALID
        )
        val codeState = root.requireStrictState(
            key = "cs",
            valid = VALID_CODE_STATES,
            failureCode = VisionFieldLabelSchemaFailureCode.CODE_STATE_INVALID
        )
        val expiryState = root.requireStrictState(
            key = "es",
            valid = VALID_EXPIRY_STATES,
            failureCode = VisionFieldLabelSchemaFailureCode.EXPIRY_STATE_INVALID
        )
        val roleSpanIds = VisionRoleSpanIds(
            store = root.requiredStrictStringArray("sr"),
            offer = root.requiredStrictStringArray("dr"),
            code = root.requiredStrictStringArray("cr"),
            expiry = root.requiredStrictStringArray("er")
        )
        val storeVisible = root.requireStrictBoolean("sv")
        val offerVisible = root.requireStrictBoolean("dv")
        val codeVisible = root.requireStrictBoolean("cv")
        val expiryVisible = root.requireStrictBoolean("ev")
        return VisionFieldLabelResult(
            fields = VisionCouponFields(
                store = VisionFieldLabel(
                    state = if (storeVisible) "PRESENT" else "UNKNOWN",
                    text = null,
                    evidence = emptyList(),
                    confidence = confidence,
                    visible = storeVisible
                ),
                description = VisionFieldLabel(
                    state = if (offerVisible) "PRESENT" else "UNKNOWN",
                    text = null,
                    evidence = emptyList(),
                    confidence = confidence,
                    visible = offerVisible
                ),
                code = VisionFieldLabel(
                    state = codeState,
                    text = null,
                    evidence = emptyList(),
                    confidence = confidence,
                    visible = codeVisible
                ),
                expiry = VisionFieldLabel(
                    state = expiryState,
                    text = null,
                    evidence = emptyList(),
                    confidence = confidence,
                    visible = expiryVisible
                )
            ),
            noise = emptyList(),
            layoutState = layoutState,
            confidence = confidence,
            rawEvidence = raw,
            roleSpanIds = roleSpanIds
        )
    }

    private fun parseCompactFieldLabels(root: JSONObject, raw: String): VisionFieldLabelResult {
        val confidence = parseConfidence(root, 0.5f)
        val isReviewOnly = confidence <= MIN_USABLE_CONFIDENCE
        val layoutState = parseState(
            raw = root.optNullableToken("ls", "layoutState") ?: Coupon.LayoutState.LOW_CONFIDENCE,
            valid = VALID_LAYOUT_STATES,
            field = "ls"
        )
        val codeState = parseState(
            raw = root.optNullableToken("cs", "codeState") ?: Coupon.CodeState.UNKNOWN,
            valid = VALID_CODE_STATES,
            field = "cs"
        )
        val rawExpiryState = root.optNullableToken("es", "expiryState")
        val malformedExpiryState = !rawExpiryState.isNullOrBlank() &&
            rawExpiryState.normalizeCompactExpiryToken() !in VALID_EXPIRY_STATES
        val expiryState = if (isReviewOnly) {
            Coupon.ExpiryState.UNKNOWN
        } else {
            parseCompactExpiryState(rawExpiryState)
        }
        val store = root.optNullableString("s")
            ?.takeUnless { isReviewOnly || it.isPlaceholderFieldLabel("store") }
        val description = root.optNullableString("d")
            ?.takeUnless { isReviewOnly || it.isPlaceholderFieldLabel("description", "offer") }
        val rawCode = root.optNullableString("c")
            ?.takeUnless { it.isPlaceholderFieldLabel("code", "couponCode", "promoCode") }
        val rawExpiry = root.optNullableString("e")
            ?.takeUnless { malformedExpiryState }
            ?.takeUnless { it.isPlaceholderFieldLabel("expiry", "validUntil", "expiryDate") }
        val storeVisible = root.optNullableBoolean("sv", "storeVisible")
        val descriptionVisible = root.optNullableBoolean("dv", "descriptionVisible", "offerVisible")
        val codeVisible = root.optNullableBoolean("cv", "codeVisible")
        val expiryVisible = root.optNullableBoolean("ev", "expiryVisible")
        val code = rawCode?.takeUnless { isReviewOnly || codeState != Coupon.CodeState.PRESENT }
        val expiry = rawExpiry?.takeUnless { isReviewOnly }
        val safeCodeState = when {
            isReviewOnly && codeState == Coupon.CodeState.NO_CODE_NEEDED && codeVisible == true -> {
                Coupon.CodeState.NO_CODE_NEEDED
            }
            isReviewOnly -> Coupon.CodeState.UNKNOWN
            else -> codeState
        }
        val safeExpiryState = when {
            isReviewOnly -> Coupon.ExpiryState.UNKNOWN
            else -> expiryState
        }
        return VisionFieldLabelResult(
            fields = VisionCouponFields(
                store = VisionFieldLabel(
                    state = if (store.isNullOrBlank()) Coupon.ExpiryState.UNKNOWN else "PRESENT",
                    text = store,
                    evidence = listOfNotNull(store),
                    confidence = confidence,
                    visible = storeVisible
                ),
                description = VisionFieldLabel(
                    state = if (description.isNullOrBlank()) Coupon.ExpiryState.UNKNOWN else "PRESENT",
                    text = description,
                    evidence = listOfNotNull(description),
                    confidence = confidence,
                    visible = descriptionVisible
                ),
                code = VisionFieldLabel(
                    state = safeCodeState,
                    text = code,
                    evidence = listOfNotNull(code),
                    confidence = confidence,
                    visible = codeVisible
                ),
                expiry = VisionFieldLabel(
                    state = safeExpiryState,
                    text = expiry,
                    evidence = listOfNotNull(expiry),
                    confidence = confidence,
                    visible = expiryVisible
                )
            ),
            noise = emptyList(),
            layoutState = layoutState,
            confidence = confidence,
            rawEvidence = raw,
            roleSpanIds = VisionRoleSpanIds(
                store = root.optJSONArray("sr").toStringList(),
                offer = root.optJSONArray("dr").toStringList(),
                code = root.optJSONArray("cr").toStringList(),
                expiry = root.optJSONArray("er").toStringList()
            )
        )
    }

    private fun parseFieldLabels(root: JSONObject, raw: String): VisionFieldLabelResult {
        val fields = root.optJSONObject("fields")
            ?: throw IllegalArgumentException("Vision field-label response missing fields{}")
        val layoutState = parseState(
            raw = root.optString("layoutState", root.optString("layout", Coupon.LayoutState.LOW_CONFIDENCE)),
            valid = VALID_LAYOUT_STATES,
            field = "layoutState"
        )
        return VisionFieldLabelResult(
            fields = VisionCouponFields(
                store = parseTextField(fields.requiredObject("store"), "store"),
                description = parseTextField(fields.requiredObject("description"), "description"),
                code = parseCodeField(fields.requiredObject("code")),
                expiry = parseExpiryField(fields.requiredObject("expiry"))
            ),
            noise = root.optJSONArray("noise").toStringList(),
            layoutState = layoutState,
            confidence = parseConfidence(root, 0.5f),
            rawEvidence = raw,
            roleSpanIds = VisionRoleSpanIds(
                store = root.optJSONArray("storeSpanIds").toStringList(),
                offer = root.optJSONArray("offerSpanIds").toStringList(),
                code = root.optJSONArray("codeSpanIds").toStringList(),
                expiry = root.optJSONArray("expirySpanIds").toStringList()
            )
        )
    }

    private fun parseCard(json: JSONObject): VisionCouponCard {
        val codeState = parseState(
            raw = json.optString("codeState", Coupon.CodeState.UNKNOWN),
            valid = VALID_CODE_STATES,
            field = "codeState"
        )
        val expiryState = parseState(
            raw = json.optString("expiryState", Coupon.ExpiryState.UNKNOWN),
            valid = VALID_EXPIRY_STATES,
            field = "expiryState"
        )
        val layoutState = parseState(
            raw = json.optString("layoutState", json.optString("layout", Coupon.LayoutState.LOW_CONFIDENCE)),
            valid = VALID_LAYOUT_STATES,
            field = "layoutState"
        )
        val fields = json.optJSONObject("fields")
        val confidence = parseConfidence(json, 0.5f)
        return VisionCouponCard(
            storeName = json.firstString("storeName", "merchant", "brand") ?: fields?.optJSONObject("store")?.firstString("text"),
            description = json.firstString("description", "offer", "benefit") ?: fields?.optJSONObject("description")?.firstString("text"),
            redeemCode = json.firstString("redeemCode", "code", "couponCode", "promoCode") ?: fields?.optJSONObject("code")?.firstString("text"),
            expiryText = json.firstString("expiryText", "expiry", "validUntil") ?: fields?.optJSONObject("expiry")?.firstString("text"),
            codeState = codeState,
            expiryState = expiryState,
            layoutState = layoutState,
            confidence = confidence,
            evidence = json.firstString("evidence", "reason", "visibleText"),
            bounds = parsePixelBounds(json.optJSONObject("box") ?: json.optJSONObject("bounds")),
            active = json.optBoolean("active", false) || json.optBoolean("foreground", false),
            normalizedBounds = parseNormalizedBounds(
                box = json.optJSONObject("normalizedBounds") ?: json.optJSONObject("bounds"),
                required = false,
                context = "Vision card"
            ),
            fieldEvidence = parseFieldEvidence(fields),
            fieldVisibility = parseFieldVisibility(fields),
            noise = json.optJSONArray("noise").toStringList()
        )
    }

    private fun parseLayoutCard(json: JSONObject, index: Int): VisionLayoutCard {
        val explicitBounds = json.opt("bounds")
        val boundsValue = explicitBounds ?: json.opt("box")
        val allowThousandScale = explicitBounds != null && explicitBounds != JSONObject.NULL
        val bounds = when (boundsValue) {
            is JSONObject -> parseNormalizedBounds(
                box = boundsValue,
                required = true,
                context = "Layout card $index",
                allowThousandScale = allowThousandScale
            )
            is JSONArray -> parseNormalizedBoundsArray(
                values = boundsValue,
                context = "Layout card $index",
                allowThousandScale = allowThousandScale
            )
            else -> null
        }
            ?: throw IllegalArgumentException("Layout card $index missing bounds")
        require(bounds.isUsable()) { "Layout card $index has unusable normalized bounds" }
        val layoutState = parseState(
            raw = json.optString("layoutState", json.optString("layout", Coupon.LayoutState.COMPLETE)),
            valid = VALID_LAYOUT_STATES,
            field = "layoutState"
        )
        val confidence = parseConfidence(json, 0.5f)
        require(confidence >= MIN_LAYOUT_CONFIDENCE) { "Layout card $index confidence too low" }
        return VisionLayoutCard(
            id = json.firstString("id"),
            bounds = bounds,
            confidence = confidence,
            layoutState = layoutState,
            active = json.optBoolean("active", false) || json.optBoolean("foreground", false),
            modal = json.optBoolean("modal", false) || layoutState == Coupon.LayoutState.MODAL_FOREGROUND
        )
    }

    private fun parseTextField(json: JSONObject?, field: String): VisionFieldLabel {
        return parseField(
            json = json,
            field = field,
            validStates = VALID_TEXT_FIELD_STATES
        )
    }

    private fun parseCodeField(json: JSONObject?): VisionFieldLabel {
        return parseField(
            json = json,
            field = "code",
            validStates = VALID_CODE_STATES
        )
    }

    private fun parseExpiryField(json: JSONObject?): VisionFieldLabel {
        return parseField(
            json = json,
            field = "expiry",
            validStates = VALID_EXPIRY_STATES
        )
    }

    private fun parseField(json: JSONObject?, field: String, validStates: Set<String>): VisionFieldLabel {
        require(json != null) { "Vision field-label response missing fields.$field" }
        require(json.has("state")) { "Vision field-label response missing fields.$field.state" }
        require(json.has("confidence")) { "Vision field-label response missing fields.$field.confidence" }
        val evidenceJson = json.optJSONArray("evidence")
            ?: throw IllegalArgumentException("Vision field-label response missing fields.$field.evidence[]")
        val state = parseState(
            raw = json.optString("state", Coupon.CodeState.UNKNOWN),
            valid = validStates,
            field = "$field.state"
        )
        val evidence = evidenceJson.toStringList()
        val text = json.firstString("text", "value")
        if (state == "PRESENT") {
            require(!text.isNullOrBlank()) { "$field PRESENT requires text" }
            require(!text.isPlaceholderFieldLabel(field, "value", "text")) { "$field PRESENT contains placeholder text" }
            require(evidence.isNotEmpty()) { "$field PRESENT requires evidence[]" }
            require(evidence.none { it.isPlaceholderFieldLabel(field, "value", "text") }) {
                "$field PRESENT contains placeholder evidence"
            }
        }
        return VisionFieldLabel(
            state = state,
            text = text,
            evidence = evidence,
            confidence = parseConfidence(json, 0.5f),
            visible = json.optNullableBoolean("visible", "isVisible", "visuallyVisible")
        )
    }

    private fun VisionFieldLabelResult.toLegacyCard(): VisionCouponCard {
        val joinedEvidence = buildList {
            addAll(fields.store.evidence)
            addAll(fields.description.evidence)
            addAll(fields.code.evidence)
            addAll(fields.expiry.evidence)
        }.joinToString(separator = "\n").takeIf { it.isNotBlank() }
        return VisionCouponCard(
            storeName = fields.store.text,
            description = fields.description.text,
            redeemCode = fields.code.text,
            expiryText = fields.expiry.text,
            codeState = fields.code.state,
            expiryState = fields.expiry.state,
            layoutState = layoutState,
            confidence = confidence,
            evidence = joinedEvidence,
            bounds = null,
            active = true,
            fieldEvidence = mapOf(
                "store" to fields.store.evidence,
                "description" to fields.description.evidence,
                "code" to fields.code.evidence,
                "expiry" to fields.expiry.evidence
            ),
            fieldVisibility = buildMap {
                fields.store.visible?.let { put("store", it) }
                fields.description.visible?.let { put("description", it) }
                fields.code.visible?.let { put("code", it) }
                fields.expiry.visible?.let { put("expiry", it) }
            },
            noise = noise
        )
    }

    private fun parseState(raw: String, valid: Set<String>, field: String): String {
        val normalized = raw.normalizeToken()
        require(normalized in valid) { "Invalid $field: $raw" }
        return normalized
    }

    private fun parseStateOrDefault(raw: String?, valid: Set<String>, default: String): String {
        val normalized = raw?.normalizeToken().orEmpty()
        return normalized.takeIf { it in valid } ?: default
    }

    private fun parseCompactExpiryState(raw: String?): String {
        if (raw.isNullOrBlank()) return Coupon.ExpiryState.UNKNOWN
        val normalized = raw.normalizeCompactExpiryToken()
        return when {
            normalized in VALID_EXPIRY_STATES -> normalized
            else -> Coupon.ExpiryState.UNKNOWN
        }
    }

    private fun String.normalizeCompactExpiryToken(): String {
        return when (normalizeToken()) {
            "TRUE", "VISIBLE" -> Coupon.ExpiryState.PRESENT
            "FALSE", "HIDDEN", "ABSENT" -> Coupon.ExpiryState.NOT_VISIBLE
            else -> normalizeToken()
        }
    }

    private fun looksLikeExpiryText(value: String): Boolean {
        val normalized = value.trim().lowercase(Locale.ROOT)
        return normalized.contains("expir") ||
            normalized.contains("expira") ||
            normalized.contains("vence") ||
            normalized.contains("valid") ||
            Regex("""\b\d{1,2}\s*(?:day|days|hour|hours)\b""").containsMatchIn(normalized) ||
            Regex("""\b\d{1,2}\s*(?:dia|dias|hora|horas)\b""").containsMatchIn(normalized) ||
            Regex("""\b\d{1,2}\s+(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)\b""")
                .containsMatchIn(normalized)
    }

    private fun parsePixelBounds(box: JSONObject?): Rect? {
        if (box == null) return null
        val x = box.optDouble("x", Double.NaN)
        val y = box.optDouble("y", Double.NaN)
        val width = box.optDouble("width", box.optDouble("w", Double.NaN))
        val height = box.optDouble("height", box.optDouble("h", Double.NaN))
        if (!x.isFinite() || !y.isFinite() || !width.isFinite() || !height.isFinite()) return null
        if (x in 0.0..1.0 && y in 0.0..1.0 && width in 0.0..1.0 && height in 0.0..1.0) return null
        return Rect(x.toInt(), y.toInt(), (x + width).toInt(), (y + height).toInt())
    }

    private fun parseConfidence(json: JSONObject, fallback: Float): Float {
        val raw = when {
            json.has("confidence") && !json.isNull("confidence") -> json.opt("confidence")
            json.has("conf") && !json.isNull("conf") -> json.opt("conf")
            else -> fallback
        }
        val parsed = when (raw) {
            is Number -> raw.toFloat()
            is String -> raw.trim().toFloatOrNull() ?: confidenceLabelToScore(raw)
            else -> fallback
        }
        val value = if (parsed > 1f && parsed <= 100f) parsed / 100f else parsed
        require(value.isFinite()) { "Invalid confidence" }
        require(value in MIN_USABLE_CONFIDENCE..1f) { "Unusable confidence: $value" }
        return value
    }

    private fun parseDiagnosticConfidence(json: JSONObject, key: String): Float {
        val raw = json.opt(key)
        require(raw is Number) { "$key must be a numeric diagnostic" }
        val value = raw.toFloat()
        require(value.isFinite() && value in 0f..1f) { "Invalid diagnostic confidence: $value" }
        return value
    }

    private fun confidenceLabelToScore(raw: String): Float {
        return when (raw.trim().normalizeToken()) {
            "HIGH", "HIGH_CONFIDENCE" -> 0.85f
            "MEDIUM", "MEDIUM_CONFIDENCE" -> 0.5f
            "LOW", "LOW_CONFIDENCE", "UNKNOWN" -> 0f
            else -> 0f
        }
    }

    private fun parseNormalizedBounds(
        box: JSONObject?,
        required: Boolean,
        context: String,
        allowThousandScale: Boolean = false
    ): VisionNormalizedBounds? {
        if (box == null) {
            require(!required) { "$context missing normalized bounds" }
            return null
        }
        val x = box.optDouble("x", Double.NaN)
        val y = box.optDouble("y", Double.NaN)
        val width = box.optDouble("w", box.optDouble("width", Double.NaN))
        val height = box.optDouble("h", box.optDouble("height", Double.NaN))
        if (!x.isFinite() || !y.isFinite() || !width.isFinite() || !height.isFinite()) {
            require(!required) { "$context has malformed normalized bounds" }
            return null
        }
        val bounds = if (allowThousandScale) {
            normalizeCoordinateScale(x.toFloat(), y.toFloat(), width.toFloat(), height.toFloat())
        } else {
            normalizeBoundsWithMinorDrift(x.toFloat(), y.toFloat(), width.toFloat(), height.toFloat())
        }
        if (!required && !bounds.isUsable()) return null
        return bounds
    }

    /** Compatibility for compact VLM output. Array order is strictly x,y,w,h. */
    private fun parseNormalizedBoundsArray(
        values: JSONArray,
        context: String,
        allowThousandScale: Boolean
    ): VisionNormalizedBounds {
        require(values.length() == 4) { "$context has malformed normalized bounds array" }
        val coordinates = (0 until 4).map { index -> values.optDouble(index, Double.NaN) }
        require(coordinates.all { it.isFinite() }) {
            "$context has malformed normalized bounds array"
        }
        return if (allowThousandScale) {
            normalizeCoordinateScale(
                x = coordinates[0].toFloat(),
                y = coordinates[1].toFloat(),
                w = coordinates[2].toFloat(),
                h = coordinates[3].toFloat()
            )
        } else {
            normalizeBoundsWithMinorDrift(
                x = coordinates[0].toFloat(),
                y = coordinates[1].toFloat(),
                w = coordinates[2].toFloat(),
                h = coordinates[3].toFloat()
            )
        }
    }

    /**
     * Gemma sometimes uses the standard 0..1000 vision-coordinate convention.
     * Scale it only when every component and both far edges consistently fit
     * that space; mixed or out-of-range coordinates remain unusable.
     */
    private fun normalizeCoordinateScale(
        x: Float,
        y: Float,
        w: Float,
        h: Float
    ): VisionNormalizedBounds {
        val values = listOf(x, y, w, h)
        if (values.any { it > 1f }) {
            val fitsThousandScale = values.all { it in 0f..THOUSAND_SCALE } &&
                values.all { it == 0f || it >= 1f } &&
                x + w <= THOUSAND_SCALE &&
                y + h <= THOUSAND_SCALE
            if (!fitsThousandScale) return VisionNormalizedBounds(x, y, w, h)
            return normalizeBoundsWithMinorDrift(
                x = x / THOUSAND_SCALE,
                y = y / THOUSAND_SCALE,
                w = w / THOUSAND_SCALE,
                h = h / THOUSAND_SCALE
            )
        }
        return normalizeBoundsWithMinorDrift(x, y, w, h)
    }

    private fun normalizeBoundsWithMinorDrift(
        x: Float,
        y: Float,
        w: Float,
        h: Float
    ): VisionNormalizedBounds {
        val right = x + w
        val bottom = y + h
        val hasOnlyMinorDrift = x >= -NORMALIZED_BOUNDS_DRIFT &&
            y >= -NORMALIZED_BOUNDS_DRIFT &&
            right <= 1f + NORMALIZED_BOUNDS_DRIFT &&
            bottom <= 1f + NORMALIZED_BOUNDS_DRIFT
        if (!hasOnlyMinorDrift) {
            return VisionNormalizedBounds(x, y, w, h)
        }

        val clampedX = x.coerceIn(0f, 1f)
        val clampedY = y.coerceIn(0f, 1f)
        val clampedRight = right.coerceIn(clampedX, 1f)
        val clampedBottom = bottom.coerceIn(clampedY, 1f)
        return VisionNormalizedBounds(
            x = clampedX,
            y = clampedY,
            w = clampedRight - clampedX,
            h = clampedBottom - clampedY
        )
    }

    private fun parseFieldEvidence(fields: JSONObject?): Map<String, List<String>> {
        if (fields == null) return emptyMap()
        return buildMap {
            for (field in listOf("store", "description", "code", "expiry")) {
                val evidence = fields.optJSONObject(field)?.optJSONArray("evidence").toStringList()
                if (evidence.isNotEmpty()) put(field, evidence)
            }
        }
    }

    private fun parseFieldVisibility(fields: JSONObject?): Map<String, Boolean> {
        if (fields == null) return emptyMap()
        return buildMap {
            for (field in listOf("store", "description", "code", "expiry")) {
                fields.optJSONObject(field)
                    ?.optNullableBoolean("visible", "isVisible", "visuallyVisible")
                    ?.let { put(field, it) }
            }
        }
    }

    private fun rejectFinalFields(json: JSONObject) {
        val forbidden = listOf("storeName", "merchant", "brand", "description", "offer", "benefit", "redeemCode", "code", "couponCode", "promoCode", "expiry", "expiryText", "validUntil", "fields")
        val found = forbidden.firstOrNull { json.has(it) }
        require(found == null) { "Layout response must not contain final coupon field '$found'" }
    }

    private fun JSONObject?.firstString(vararg keys: String): String? {
        if (this == null) return null
        for (key in keys) {
            val value = optString(key).trim()
            if (value.isNotBlank() && !value.equals("null", ignoreCase = true)) return value
        }
        return null
    }

    private fun JSONObject.firstArray(vararg keys: String): JSONArray? {
        for (key in keys) {
            optJSONArray(key)?.let { return it }
        }
        return null
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).trim().takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
    }

    private fun JSONObject.optNullableToken(vararg keys: String): String? {
        for (key in keys) {
            val value = optNullableString(key)
            if (!value.isNullOrBlank()) return value
        }
        return null
    }

    private fun JSONObject.optNullableBoolean(vararg keys: String): Boolean? {
        for (key in keys) {
            if (!has(key) || isNull(key)) continue
            return when (val value = opt(key)) {
                is Boolean -> value
                is String -> when (value.trim().lowercase(Locale.ROOT)) {
                    "true" -> true
                    "false" -> false
                    else -> null
                }
                is Number -> when (value.toInt()) {
                    1 -> true
                    0 -> false
                    else -> null
                }
                else -> null
            }
        }
        return null
    }

    private fun String.isPlaceholderFieldLabel(vararg labels: String): Boolean {
        val normalized = trim().lowercase(Locale.ROOT)
        return labels.any { label -> normalized == label.lowercase(Locale.ROOT) }
    }

    private fun JSONObject.requiredObject(key: String): JSONObject {
        return optJSONObject(key) ?: throw IllegalArgumentException("Missing field object: $key")
    }

    private fun JSONObject.namesSet(): Set<String> = buildSet {
        val iterator = keys()
        while (iterator.hasNext()) add(iterator.next())
    }

    private fun JSONObject.requireString(key: String): String {
        require(has(key) && !isNull(key) && opt(key) is String) { "$key must be a string" }
        return getString(key)
    }

    private fun JSONObject.requireBoolean(key: String): Boolean {
        require(has(key) && !isNull(key) && opt(key) is Boolean) { "$key must be a boolean" }
        return getBoolean(key)
    }

    private fun JSONObject.requiredStringArray(key: String): List<String> {
        val array = optJSONArray(key) ?: throw IllegalArgumentException("$key must be an array")
        return buildList {
            for (index in 0 until array.length()) {
                val raw = array.opt(index)
                require(raw is String && raw.isNotBlank()) {
                    "$key contains a non-string or blank role ID at index $index"
                }
                add(raw)
            }
        }
    }

    private fun JSONObject.requireStrictState(
        key: String,
        valid: Set<String>,
        failureCode: VisionFieldLabelSchemaFailureCode
    ): String {
        val raw = opt(key)
        if (raw !is String) throw VisionFieldLabelSchemaException(failureCode)
        val normalized = raw.normalizeToken()
        if (normalized !in valid) throw VisionFieldLabelSchemaException(failureCode)
        return normalized
    }

    private fun JSONObject.requireStrictBoolean(key: String): Boolean {
        val raw = opt(key)
        if (raw !is Boolean) {
            throw VisionFieldLabelSchemaException(
                VisionFieldLabelSchemaFailureCode.VISIBILITY_TYPE_INVALID
            )
        }
        return raw
    }

    private fun JSONObject.requireStrictDiagnosticConfidence(): Float {
        val raw = opt("conf")
        if (raw !is Number) {
            throw VisionFieldLabelSchemaException(
                VisionFieldLabelSchemaFailureCode.CONFIDENCE_TYPE_INVALID
            )
        }
        val value = raw.toFloat()
        if (!value.isFinite() || value !in 0f..1f) {
            throw VisionFieldLabelSchemaException(
                VisionFieldLabelSchemaFailureCode.CONFIDENCE_RANGE_INVALID
            )
        }
        return value
    }

    private fun JSONObject.requiredStrictStringArray(key: String): List<String> {
        val rawArray = opt(key)
        val array = rawArray as? JSONArray ?: throw VisionFieldLabelSchemaException(
            failureCode = VisionFieldLabelSchemaFailureCode.ROLE_ARRAY_KIND_INVALID,
            roleKey = key,
            roleJsonKind = when (rawArray) {
                null, JSONObject.NULL -> VisionRoleArrayJsonKind.NULL
                is String -> VisionRoleArrayJsonKind.STRING
                is Number -> VisionRoleArrayJsonKind.NUMBER
                is Boolean -> VisionRoleArrayJsonKind.BOOLEAN
                is JSONObject -> VisionRoleArrayJsonKind.OBJECT
                else -> VisionRoleArrayJsonKind.OTHER
            }
        )
        return buildList {
            for (index in 0 until array.length()) {
                val raw = array.opt(index)
                if (raw !is String || raw.isBlank()) {
                    throw VisionFieldLabelSchemaException(
                        VisionFieldLabelSchemaFailureCode.ROLE_ID_INVALID
                    )
                }
                add(raw)
            }
        }
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return buildList {
            for (i in 0 until length()) {
                val value = optString(i).trim()
                require(value.isNotBlank() && !value.equals("null", ignoreCase = true)) {
                    "Malformed string array entry at index $i"
                }
                add(value)
            }
        }
    }

    private fun extractJsonObject(raw: String, responseName: String): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) return trimmed

        val start = raw.indexOf('{')
        require(start >= 0) { "No JSON object found in $responseName" }
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until raw.length) {
            val char = raw[i]
            when {
                escaped -> escaped = false
                char == '\\' && inString -> escaped = true
                char == '"' -> inString = !inString
                inString -> Unit
                char == '{' -> depth++
                char == '}' -> {
                    depth--
                    if (depth == 0) return raw.substring(start, i + 1)
                }
            }
        }
        throw IllegalArgumentException("Unterminated JSON object in $responseName")
    }

    private fun String.normalizeToken(): String {
        return trim()
            .uppercase(Locale.ROOT)
            .replace('-', '_')
            .replace(' ', '_')
    }

    companion object {
        private val NAMED_CROP_FIELD_KEYS = setOf("layout", "store", "offer", "code", "expiry")
        private val STRICT_COMPACT_FIELD_LABEL_KEYS = setOf(
            "ls", "sv", "dv", "cs", "cv", "es", "ev", "conf",
            "sr", "dr", "cr", "er"
        )
        private const val MIN_LAYOUT_CONFIDENCE = 0.35f
        private const val MIN_USABLE_CONFIDENCE = 0f
        private const val NORMALIZED_BOUNDS_DRIFT = 0.02f
        private const val THOUSAND_SCALE = 1_000f
    }
}
