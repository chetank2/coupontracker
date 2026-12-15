package com.example.coupontracker.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SecureModelDownloaderTest {
    @Test fun onlyPublicHttpsSourceOrSignedModelCdnRedirect() {
        assertEquals("demo.task", couponModelUrl("https://huggingface.co/org/demo.task?download=true").pathSegments.last())
        val signed = "https://cas-bridge.xethub.hf.co/x?signature=abc"
        assertEquals("cas-bridge.xethub.hf.co", couponModelUrl(signed, true).host)
        assertThrows(IllegalArgumentException::class.java) { couponModelUrl(signed) }
        assertThrows(IllegalArgumentException::class.java) { couponModelUrl("https://github.com/x?token=abc") }
        for (address in listOf("http://github.com/model", "https://localhost/model",
            "https://huggingface.co.example.org/a", "https://user@huggingface.co/x",
            "https://huggingface.co:9090/path", "https://127.0.0.1/x", "file:///data/data/private")) {
            for (redirect in listOf(true, false)) {
                assertThrows(IllegalArgumentException::class.java) { couponModelUrl(address, redirect) }
            }
        }
    }
}
