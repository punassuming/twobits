package com.twobits.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretRedactionTest {
    @Test
    fun `key-bearing query parameters are hidden in log lines`() {
        assertEquals(
            "--> GET https://www.searchapi.io/api/v1/search?engine=google&api_key=██&q=nuc",
            redactSecretQuery("--> GET https://www.searchapi.io/api/v1/search?engine=google&api_key=sk_live_123&q=nuc"),
        )
        assertEquals(
            "--> GET https://example.com/x?key=██",
            redactSecretQuery("--> GET https://example.com/x?key=AIzaSecret"),
        )
    }

    @Test
    fun `lines without a key are left alone`() {
        val line = "--> POST https://api.anthropic.com/v1/messages?beta=true"
        assertEquals(line, redactSecretQuery(line))
    }

    @Test
    fun `every vendor's key header is on the redaction list`() {
        val lower = SECRET_HEADERS.map { it.lowercase() }
        listOf("authorization", "x-api-key", "x-goog-api-key", "x-subscription-token").forEach {
            assertTrue("$it is redacted", it in lower)
        }
    }
}
