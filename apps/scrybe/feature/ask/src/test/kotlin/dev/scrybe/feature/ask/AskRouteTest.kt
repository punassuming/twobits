package dev.scrybe.feature.ask

import dev.scrybe.core.ask.AskCitation
import dev.scrybe.core.localai.TranscriptPiece
import dev.scrybe.core.model.OpenAiTransformModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class AskRouteTest {
    @Test
    fun grantCarriesTokenAndRunsLeft() {
        val grant = AskRouteResolver.parseGrant(200, """{"run_token":"abc","remaining":41,"cap_usd":0.02}""")

        assertEquals("abc", grant.token)
        assertEquals(41, grant.remaining)
        assertNull(grant.refusal)
    }

    @Test
    fun refusalsAreWordedForThePerson() {
        assertTrue(AskRouteResolver.parseGrant(429, """{"error":"limit"}""").refusal!!.contains("this month"))
        assertTrue(AskRouteResolver.parseGrant(403, "").refusal!!.contains("Scrybe Pro"))
        assertTrue(AskRouteResolver.parseGrant(200, "{}").token == null)
    }

    @Test
    fun proRunSendsTheRunTokenOnTheAskOp() {
        val setup = AskRouteResolver.proSetup("user-1", "tok")

        assertEquals("Bearer user-1", setup.config.authHeader)
        assertEquals(mapOf("X-TwoBits-App" to "scrybe", "X-TwoBits-Op" to "ask-agent", "X-TwoBits-Run" to "tok"), setup.config.extraHeaders)
        assertEquals(AskRouteResolver.PRO_RUN_CAP_USD, setup.maxCostUsd, 0.0)
    }

    @Test
    fun ownKeyUsesTheChosenTransformModelAndItsPrice() {
        val setup = AskRouteResolver.ownKeySetup(AskRoute.OwnKey("sk-test", OpenAiTransformModel.GPT_6_1_TERRA))

        assertEquals("gpt-6.1-terra", setup.config.model)
        assertEquals("https://api.openai.com", setup.config.baseUrl)
        assertEquals(1.00, setup.price.inputPerMillion, 0.0)
    }

    @Test
    fun startTimeIsEstimatedFromWhereThePieceStarts() {
        assertEquals(300_000L, RoomAskLibrary.estimatedStartMs(600_000L, TranscriptPiece("x", 500, 1_000)))
        assertNull(RoomAskLibrary.estimatedStartMs(0L, TranscriptPiece("x", 500, 1_000)))
    }

    @Test
    fun citationHeadingNamesTitleDateAndMoment() {
        val at = Instant.parse("2026-12-10T09:00:00Z").toEpochMilli()
        val citation = AskCitation("r", "Venue call", at, 65_000L, "quote")

        assertEquals("Venue call \u00b7 Dec 10 \u00b7 about 1:05", citationHeading(citation, ZoneOffset.UTC))
        assertEquals("Untitled recording", citationHeading(AskCitation("r", "", 0L, null, "q"), ZoneOffset.UTC))
        assertEquals("1:01:01", clockLabel(3_661_000L))
    }
}
