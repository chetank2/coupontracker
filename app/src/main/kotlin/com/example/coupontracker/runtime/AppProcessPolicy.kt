package com.example.coupontracker.runtime

internal object AppProcessPolicy {
    private const val GEMMA_SUFFIX = ":gemma"

    fun isGemmaProcess(processName: String?): Boolean = processName?.endsWith(GEMMA_SUFFIX) == true
}
