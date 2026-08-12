package com.example.coupontracker.llm.gemma

import org.junit.Assert.assertEquals
import org.junit.Test

class GemmaVisionRuntimeTest {
    @Test
    fun `OpenCL loader failure is classified as incompatible runtime`() {
        assertEquals(
            GemmaVisionRuntimeState.INCOMPATIBLE_RUNTIME,
            GemmaVisionRuntime.classifyFailure(
                "Can not open OpenCL library: libvndksupport.so not found"
            )
        )
        assertEquals(
            GemmaVisionRuntimeState.INCOMPATIBLE_RUNTIME,
            GemmaVisionRuntime.classifyFailure(
                "llm_vision_inference_runner_cl.cc ModifyGraphWithDelegate returned kTfLiteError"
            )
        )
    }

    @Test
    fun `ordinary inference failure remains retryable failure state`() {
        assertEquals(
            GemmaVisionRuntimeState.FAILED,
            GemmaVisionRuntime.classifyFailure("Malformed model metadata")
        )
    }
}
