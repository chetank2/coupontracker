package com.example.coupontracker.extraction

import android.content.ContentValues
import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.os.UserHandle
import android.provider.MediaStore
import com.example.coupontracker.BuildConfig
import com.example.coupontracker.data.local.CouponProcessingCandidate
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.domain.usecase.CandidateReviewCodeAbsence
import com.example.coupontracker.domain.usecase.CandidateReviewSaveCommand
import com.example.coupontracker.domain.usecase.PickedExpiryCorrection
import com.example.coupontracker.model.ModelPaths
import com.example.coupontracker.ui.intake.PersistedCandidatePresentation
import com.example.coupontracker.ui.screen.ReviewCodeDraft
import java.io.File
import java.security.MessageDigest
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** Private disposable QA only. Answers and reference geometry stay sealed until every worker has settled. */
internal class GalleryFivePhoneFixtures(private val context: Context, args: Bundle) {
    private val root: File
    private val output: File
    private val start = SystemClock.elapsedRealtime()
    private val report = JSONObject()
    val cases: List<Case>

    class Case(val image: File, val hash: String, val time: Long?, val expected: Int) {
        val row = JSONObject()
        var failure: String? = null
            private set
        fun fail(stage: String, reason: String) {
            if (failure != null) return
            failure = stage
            row.put("firstFailure", stage).put("reason", reason.takeIf { it.matches(Regex("[A-Z_]{1,80}")) } ?: "OTHER")
        }
    }

    init {
        check(BuildConfig.DEBUG && context.packageName == "com.example.coupontracker.ctauto189")
        check(context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
        check(Process.myUserHandle() == UserHandle.getUserHandleForUid(0))
        check(!BuildConfig.GALLERY_AUTO_SAVE_ENABLED && !BuildConfig.CANDIDATE_SINGLE_AUTO_SAVE_ENABLED &&
            !BuildConfig.CANDIDATE_MULTI_AUTO_SAVE_ENABLED)
        val name = requireNotNull(args.getString("runDir"))
        check(name == "vision-probe-" + UUID.fromString(name.removePrefix("vision-probe-")))
        root = File(context.filesDir.canonicalFile, name)
        check(root.canonicalFile == root && root.isDirectory)
        val inputs = listOf("manifest.json", "timestamps.json", "geometry.json", "answers.json", "remaining.json") + (1..5).map { "$it.png" }
        check(root.listFiles()?.toSet() == inputs.map(root::resolve).toSet())
        inputs.forEach { checked(it) }
        val manifest = checked("manifest.json")
        check(manifest.sha() == "f843d8dd3224f2305a65d9167a1e6149150acb3c7cd25a9dbeaa8d6ce4f695d9" &&
            manifest.sha() == args.getString("manifestSha256"))
        val hashes = JSONArray(manifest.readText())
        val times = checked("timestamps.json")
        check(times.sha() == "d8f1722f4860a69a37c9dc5276abd18b0919be343cf487afc292a51ff4afd5ba")
        val captures = JSONObject(times.readText())
        check(hashes.length() == 5 && captures.length() == 5)
        cases = listOf(1, 1, 1, 0, 4).mapIndexed { i, expected ->
            val image = checked("${i + 1}.png")
            val hash = hashes.getString(i)
            check(image.sha() == hash && captures.has(hash) && captures.isNull(hash) == (expected == 0))
            Case(image, hash, if (expected == 0) null else captures.getLong(hash), expected)
        }
        check(cases.distinctBy { it.hash }.size == 5)
        check(ModelPaths.isGemmaVisionInstalled(context))
        val model = ModelPaths.getGemmaVisionModelFile(context)
        check(model.canonicalFile == context.filesDir.canonicalFile.resolve("gemma").resolve(model.name))
        check(args.getString("couponModelSha256") == "a7f544cfee68f579fabadb22aa9284faa4020a0f5358d0e15b49fdd4cefe4200")
        check(model.sha() == args.getString("couponModelSha256"))
        output = root.resolve("report.json")
        check(output.createNewFile())
        report.put("cases", JSONArray(cases.map { it.row }))
        checkpoint("VERIFIED")
    }

    private fun checked(name: String) = root.resolve(name).also { check(it.canonicalFile == it && it.isFile) }

    private fun File.sha(): String {
        val hash = MessageDigest.getInstance("SHA-256")
        inputStream().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) hash.update(buffer, 0, input.read(buffer).takeIf { it > 0 } ?: break)
        }
        return hash.digest().joinToString("") { "%02x".format(it) }
    }

    fun checkpoint(stage: String, writes: Int = 0) {
        report.put("stage", stage).put("elapsedMs", SystemClock.elapsedRealtime() - start).put("writes", writes)
        output.writeText(report.toString())
    }

    fun health(state: String, elapsed: Long) {
        report.put("health", state).put("healthMs", elapsed)
        checkpoint("HEALTH")
    }

    suspend fun withPendingImage(case: Case, block: suspend (Uri) -> Unit) {
        val resolver = context.contentResolver
        val jpeg = case.image.inputStream().use { it.read() == 0xff && it.read() == 0xd8 }
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, UUID.randomUUID().toString() + if (jpeg) ".jpg" else ".png")
            put(MediaStore.Images.Media.MIME_TYPE, if (jpeg) "image/jpeg" else "image/png")
            case.time?.let { put(MediaStore.Images.Media.DATE_TAKEN, it) }
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
        try {
            requireNotNull(resolver.openOutputStream(uri)).use { out -> case.image.inputStream().use { it.copyTo(out) } }
            block(uri)
        } finally {
            check(resolver.delete(uri, null, null) == 1)
        }
    }

    private lateinit var remaining: JSONObject

    fun approvedRemaining(case: Case): List<Int>? =
        remaining.optJSONArray(case.hash)?.let { box -> List(4) { box.getInt(it) } }

    /** Called only after all five machine projections and zero-write checks have been recorded. */
    fun openReferences(): Map<Case, Map<List<Int>, JSONObject>> {
        val area = checked("remaining.json")
        check(area.sha() == "3ee5ace47769d9f76b9e07d55699f02f9c747db3a2f17748f8b9adbd093d789f")
        remaining = JSONObject(area.readText())
        check(remaining.length() == 1 && cases.single { remaining.has(it.hash) }.expected == 1)
        val geometry = checked("geometry.json")
        val answers = checked("answers.json")
        check(geometry.sha() == "e46cb8db65a4ec51bec017cdc5e55d03a13e503e09931482f2a4458f55d3397d")
        check(answers.sha() == "62809c585b09dd1f3d7a5e6356a3196d5d2ee2f5956139f7092c91c94e29c8b8")
        val boxes = JSONObject(geometry.readText())
        val groups = JSONArray(answers.readText())
        return cases.associateWith { case ->
            val crops = boxes.getJSONArray(case.hash)
            val group = (0 until groups.length()).map { groups.getJSONObject(it) }.single { it.getString("sha256") == case.hash }
            val values = group.getJSONArray("answers")
            check(case.time == null || group.getLong("captureMs") == case.time)
            check(crops.length() == case.expected && values.length() == case.expected)
            (0 until case.expected).associate { i ->
                List(4) { crops.getJSONArray(i).getInt(it) } to values.getJSONObject(i)
            }.also { check(it.size == case.expected) }
        }
    }
}

internal class GalleryReviewDraft(
    val candidate: CouponProcessingCandidate, presentation: PersistedCandidatePresentation
) {
    private val draft = requireNotNull(presentation.coupon)
    private val fields = requireNotNull(presentation.reviewFields)
    private val code = ReviewCodeDraft(draft.redeemCode.orEmpty(), fields)
    private val options = List(code.count) { requireNotNull(code.pending).also { code.next() } }
    val crop = listOf(candidate.cropPixelLeft, candidate.cropPixelTop, candidate.cropPixelRight,
        candidate.cropPixelBottom).map { requireNotNull(it) }
    val report = JSONObject().put("crop", JSONArray(crop)).put("pendingOptions", options.size)

    init {
        check(draft.imageUri == candidate.cropArtifactUri && !draft.imageUri.isNullOrBlank())
        check(candidate.boundaryValidated && !candidate.ownershipAmbiguous && candidate.completeness == "COMPLETE")
        listOf(fields.store, fields.offer, fields.code, fields.expiry).forEach {
            report.put(it.field.name, JSONObject().put("label", it.label.name)
                .put("hasPrefill", !it.prefill.isNullOrBlank()).put("hasSuggestion", !it.suggestion.isNullOrBlank()))
        }
    }

    fun simulate(answer: JSONObject, capture: Long): CandidateReviewSaveCommand {
        fun edit(key: String, shown: String?, expected: String?, hint: String? = null): String? {
            val row = report.getJSONObject(key)
            row.put("prefillExact", shown != null && shown == expected)
            row.put("suggestionExact", hint != null && hint == expected)
            val action = when {
                expected == null -> "CONFIRM_EMPTY"
                shown == expected -> "UNCHANGED"
                key in setOf("STORE", "OFFER") && shown.isNullOrEmpty() && hint == expected &&
                    row.getString("label") == "CHECK_THIS" -> "CONFIRM_SUGGESTION"
                key == "CODE" && expected in options -> "CONFIRM_OPTION"
                else -> "EDIT"
            }
            row.put("simulated", action)
            return when (action) {
                "UNCHANGED" -> shown
                "CONFIRM_SUGGESTION" -> hint
                else -> expected
            }
        }
        val printed = if (answer.isNull("code")) null else answer.getString("code")
        edit("CODE", draft.redeemCode, printed, fields.code.suggestion)
        report.getJSONObject("CODE").put("optionExact", printed != null && printed in options)
        val choice = options.indexOfFirst { it == printed }
        if (choice >= 0) {
            repeat(choice) { code.next() }
            code.confirm { check(it == printed) }
        } else if (code.pending != null || draft.redeemCode != printed) code.edit(printed.orEmpty())
        val absence = if (printed == null) CandidateReviewCodeAbsence.NOT_VISIBLE else null
        check(code.pending == null && !code.needsAbsenceChoice(absence) && code.accepted.ifBlank { null } == printed)
        val expiry = if (answer.isNull("expiryText")) null else referenceDate(answer.getString("expiryText"), Date(capture))
        val reviewed = draft.copy(
            storeName = requireNotNull(edit("STORE", draft.storeName.ifBlank { null }, answer.getString("store"), fields.store.suggestion)),
            description = requireNotNull(edit("OFFER", draft.description.ifBlank { null }, answer.getString("offer"), fields.offer.suggestion)),
            redeemCode = code.accepted.ifBlank { null },
            expiryDate = edit("EXPIRY", draft.expiryDate?.time?.toString(), expiry?.time?.toString(), fields.expiry.suggestion)
                ?.let { Date(it.toLong()) },
            extractionSource = Coupon.ExtractionSource.USER_EDITED
        )
        return CandidateReviewSaveCommand(reviewed, absence, expiry?.takeIf { it != draft.expiryDate }?.let {
            PickedExpiryCorrection(candidate.sessionId, candidate.candidateId, candidate.layoutRevision, it.time)
        })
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
}
