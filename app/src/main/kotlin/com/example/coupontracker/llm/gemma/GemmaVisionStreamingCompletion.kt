package com.example.coupontracker.llm.gemma

import com.example.couponprototype.CouponFieldHarness
import com.example.couponprototype.FieldReply
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

enum class GemmaVisionGenerationFailureCode {
    CONTEXT_OVERFLOW,
    OUTPUT_LIMIT,
    TRUNCATED,
    FRAMING_INVALID,
    JSON_SYNTAX_INVALID,
    STREAMING_UNAVAILABLE
}

enum class GemmaVisionGenerationFailureOutcome {
    MALFORMED,
    UNAVAILABLE
}

internal class GemmaVisionGenerationException(
    val code: GemmaVisionGenerationFailureCode,
    val requestKind: GemmaVisionRequestKind,
    val promptTokens: Int? = null,
    val outputTokens: Int? = null,
    val maxOutputTokens: Int? = null,
    val contextCapacityTokens: Int = GemmaVisionContextPolicy.ENGINE_CONTEXT_CAPACITY_TOKENS
) : IllegalStateException(
    "code=${code.name} outcome=${code.outcome().name} requestKind=${requestKind.name} " +
        "promptTokens=${promptTokens ?: -1} outputTokens=${outputTokens ?: -1} " +
        "maxOutputTokens=${maxOutputTokens ?: -1} " +
        "contextCapacityTokens=$contextCapacityTokens"
) {
    val outcome: GemmaVisionGenerationFailureOutcome = code.outcome()
}

private fun GemmaVisionGenerationFailureCode.outcome(): GemmaVisionGenerationFailureOutcome =
    when (this) {
        GemmaVisionGenerationFailureCode.OUTPUT_LIMIT,
        GemmaVisionGenerationFailureCode.TRUNCATED,
        GemmaVisionGenerationFailureCode.FRAMING_INVALID,
        GemmaVisionGenerationFailureCode.JSON_SYNTAX_INVALID ->
            GemmaVisionGenerationFailureOutcome.MALFORMED
        GemmaVisionGenerationFailureCode.CONTEXT_OVERFLOW,
        GemmaVisionGenerationFailureCode.STREAMING_UNAVAILABLE ->
            GemmaVisionGenerationFailureOutcome.UNAVAILABLE
    }

internal class GemmaVisionStreamingCompletion(
    private val requestKind: GemmaVisionRequestKind,
    private val textReply: FieldReply? = null
) {
    private val response = StringBuilder()

    fun snapshot() = response.toString()

    fun accept(chunk: String, done: Boolean): Decision {
        if (textReply != null && chunk.length > textReply.maxChars - response.length) {
            return Decision.Fail(GemmaVisionGenerationFailureCode.OUTPUT_LIMIT)
        }
        response.append(chunk)
        if (textReply == FieldReply.NUMBER) {
            val raw = response.toString()
            if (!done && raw.all { it == ' ' || it == '\t' }) return Decision.Continue
            // A CR can be the first half of a split CRLF.
            val partial = if (done) raw else raw.removeSuffix("\r")
            val number = CouponFieldHarness.choiceNumber(partial)
                ?: return Decision.Fail(GemmaVisionGenerationFailureCode.FRAMING_INVALID)
            if (!done && !raw.endsWith('\n')) return Decision.Continue
            return Decision.Complete(number.toString(), framing = null, early = !done)
        }
        if (requestKind != GemmaVisionRequestKind.HEALTH) {
            val accumulated = response.toString()
            val trimmed = accumulated.trim()
            if (!done && (trimmed == "`" || trimmed == "``")) return Decision.Continue
            when (val envelope = StrictJsonEnvelopeNormalizer.inspect(accumulated)) {
                is StrictJsonEnvelopeResult.Complete -> if (done) {
                    return Decision.Complete(
                        response = envelope.canonicalJson,
                        framing = envelope.framing,
                        early = false
                    )
                }
                StrictJsonEnvelopeResult.Incomplete -> Unit
                is StrictJsonEnvelopeResult.Rejected -> return Decision.Fail(
                    when (envelope.failure) {
                        StrictJsonEnvelopeFailure.FRAMING_INVALID ->
                            GemmaVisionGenerationFailureCode.FRAMING_INVALID
                        StrictJsonEnvelopeFailure.SYNTAX_INVALID ->
                            GemmaVisionGenerationFailureCode.JSON_SYNTAX_INVALID
                    }
                )
            }
        } else if (done) {
            return Decision.Complete(
                response = response.toString(),
                framing = null,
                early = false
            )
        }
        return if (done) {
            Decision.Fail(GemmaVisionGenerationFailureCode.TRUNCATED)
        } else {
            Decision.Continue
        }
    }

    sealed interface Decision {
        data object Continue : Decision
        data class Complete(
            val response: String,
            val framing: StrictJsonEnvelopeFraming?,
            val early: Boolean
        ) : Decision
        data class Fail(val code: GemmaVisionGenerationFailureCode) : Decision
    }

}

/** JNI callback boundary: structural accumulation and signalling only; never calls native APIs. */
internal class GemmaVisionProgressState(requestKind: GemmaVisionRequestKind, textReply: FieldReply? = null) {
    private val completion = GemmaVisionStreamingCompletion(requestKind, textReply)
    private val signal = CountDownLatch(1)
    private val lock = Any()
    private var terminal: GemmaVisionStreamingCompletion.Decision? = null

    fun onProgress(chunk: Any?, done: Any?) {
        try {
            synchronized(lock) {
                if (terminal != null) return
                val safeChunk = chunk as? String ?: ""
                val decision = completion.accept(safeChunk, done as? Boolean ?: false)
                if (decision != GemmaVisionStreamingCompletion.Decision.Continue) {
                    terminal = decision
                    signal.countDown()
                }
            }
        } catch (_: Throwable) {
            synchronized(lock) {
                if (terminal == null) {
                    terminal = GemmaVisionStreamingCompletion.Decision.Fail(
                        GemmaVisionGenerationFailureCode.STREAMING_UNAVAILABLE
                    )
                    signal.countDown()
                }
            }
        }
    }

    fun awaitSignal(timeoutMs: Long): Boolean = signal.await(timeoutMs, TimeUnit.MILLISECONDS)

    fun snapshot(): Snapshot = synchronized(lock) {
        Snapshot(completion.snapshot(), terminal)
    }

    data class Snapshot(
        val response: String,
        val decision: GemmaVisionStreamingCompletion.Decision?
    )
}

internal object GemmaVisionPostSettlementOutputPolicy {
    fun enforce(
        requestKind: GemmaVisionRequestKind,
        promptTokens: Int,
        outputTokens: Int,
        maxOutputTokens: Int,
        contextCapacityTokens: Int
    ) {
        if (outputTokens > maxOutputTokens) {
            throw GemmaVisionGenerationException(
                code = GemmaVisionGenerationFailureCode.OUTPUT_LIMIT,
                requestKind = requestKind,
                promptTokens = promptTokens,
                outputTokens = outputTokens,
                maxOutputTokens = maxOutputTokens,
                contextCapacityTokens = contextCapacityTokens
            )
        }
    }
}
