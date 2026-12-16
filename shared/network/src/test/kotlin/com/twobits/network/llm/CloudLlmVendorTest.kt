package com.twobits.network.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudLlmVendorTest {
    private val padding = "x".repeat(30)

    @Test
    fun `each vendor's key shape is recognised`() {
        assertTrue(CloudKeyFormat.looksValid(CloudLlmVendor.OPENAI, "sk-proj-$padding"))
        assertTrue(CloudKeyFormat.looksValid(CloudLlmVendor.ANTHROPIC, "sk-ant-api03-$padding"))
        assertTrue(CloudKeyFormat.looksValid(CloudLlmVendor.GEMINI, "AIza$padding"))
    }

    @Test
    fun `an Anthropic key is not taken for an OpenAI key`() {
        assertFalse(CloudKeyFormat.looksValid(CloudLlmVendor.OPENAI, "sk-ant-api03-$padding"))
        assertEquals(CloudLlmVendor.ANTHROPIC, CloudKeyFormat.guessVendor("sk-ant-api03-$padding"))
        assertEquals(CloudLlmVendor.OPENAI, CloudKeyFormat.guessVendor("sk-proj-$padding"))
        assertNull(CloudKeyFormat.guessVendor("not-a-key-$padding"))
    }

    @Test
    fun `short or spaced keys are rejected`() {
        assertFalse(CloudKeyFormat.looksValid(CloudLlmVendor.GEMINI, "AIza123"))
        assertFalse(CloudKeyFormat.looksValid(CloudLlmVendor.OPENAI, "sk-proj $padding"))
    }

    @Test
    fun `a model a vendor no longer offers falls back to its default`() {
        assertEquals("claude-haiku-5-5", CloudLlmVendor.ANTHROPIC.modelOrDefault("claude-3-haiku").apiName)
        assertEquals("gemini-3.5-flash", CloudLlmVendor.GEMINI.modelOrDefault("gemini-3.5-flash").apiName)
        assertEquals(CloudLlmVendor.OPENAI, CloudLlmVendor.fromWireId("something-else"))
        assertEquals(CloudLlmVendor.GEMINI, CloudLlmVendor.fromWireId("gemini"))
    }
}
