package com.example.coupontracker.llm.gemma

internal class GemmaVisionRemoteException(
    errorType: String,
    message: String
) : IllegalStateException(
    listOf(errorType, message).filter(String::isNotBlank).joinToString(": ")
)

internal class GemmaVisionServiceDiedException :
    IllegalStateException("Gemma model process disconnected")

internal fun gemmaRemoteFailure(errorType: String, message: String): Throwable {
    if (errorType == GemmaVisionGenerationException::class.java.name) {
        val values = message.split(' ').mapNotNull { part ->
            val separator = part.indexOf('=')
            if (separator <= 0) null else part.substring(0, separator) to part.substring(separator + 1)
        }.toMap()
        val code = values["code"]?.let {
            GemmaVisionGenerationFailureCode.entries.firstOrNull { code -> code.name == it }
        }
        val kind = values["requestKind"]?.let {
            GemmaVisionRequestKind.entries.firstOrNull { kind -> kind.name == it }
        }
        if (code != null && kind != null) {
            return GemmaVisionGenerationException(
                code = code,
                requestKind = kind,
                promptTokens = values["promptTokens"]?.toIntOrNull()?.takeIf { it >= 0 },
                outputTokens = values["outputTokens"]?.toIntOrNull()?.takeIf { it >= 0 },
                maxOutputTokens = values["maxOutputTokens"]?.toIntOrNull()?.takeIf { it >= 0 },
                contextCapacityTokens = values["contextCapacityTokens"]?.toIntOrNull()
                    ?: GemmaVisionContextPolicy.ENGINE_CONTEXT_CAPACITY_TOKENS
            )
        }
    }
    return GemmaVisionRemoteException(errorType, message)
}
