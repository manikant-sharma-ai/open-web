package com.manikantlab.openweb.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Pure JVM tests for Ask AI endpoint normalization and SSRF/cleartext rejection. */
class AiEndpointTest {

    @Test
    fun normalizesValidPublicHttpsEndpoints() {
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            AiEndpoint.chatCompletionsUrl("https://api.openai.com")
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            AiEndpoint.chatCompletionsUrl("https://api.openai.com/")
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            AiEndpoint.chatCompletionsUrl("  https://api.openai.com/v1/  ")
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            AiEndpoint.chatCompletionsUrl("https://api.openai.com/v1/chat/completions")
        )
        assertEquals(
            "https://gateway.example.com/openai/v1/chat/completions",
            AiEndpoint.chatCompletionsUrl("https://gateway.example.com/openai")
        )
        assertEquals(
            "https://api.openai.com:8443/v1/chat/completions",
            AiEndpoint.chatCompletionsUrl("https://api.openai.com:8443/v1")
        )
    }

    @Test
    fun rejectsCleartextPrivateLocalAndMalformedEndpoints() {
        listOf(
            "",
            "   ",
            "api.openai.com",
            "http://api.openai.com/v1",
            "ftp://api.openai.com/v1",
            "https://localhost/v1",
            "https://localhost:11434/v1",
            "https://127.0.0.1:11434/v1",
            "https://192.168.1.20/v1",
            "https://10.0.0.5/v1",
            "https://169.254.169.254/latest",
            "https://[::1]:11434/v1",
            "https://openweb.local/p/abc",
            "https://user:pass@api.openai.com/v1",
            "https://user@api.openai.com/v1",
            "https://api.openai.com/v1?key=abc",
            "https://api.openai.com/v1#frag",
            "https://api openai.com/v1",
            "https://api.openai.com\u0000/v1",
            "not a url"
        ).forEach { raw ->
            assertNull("Expected rejected AI endpoint: $raw", AiEndpoint.chatCompletionsUrl(raw))
        }
    }
}
