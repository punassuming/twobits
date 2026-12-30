package com.twobits.pricedrop.data.remote

import com.google.gson.JsonArray
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rich, Dec 30: Ask answered "hello" with "Request failed (400)". */
class ResponsesApiTest {
    @Test
    fun gpt5AndGpt6ModelsGoToTheResponsesApi() {
        assertTrue(usesResponsesApi("gpt-6-luna"))
        assertTrue(usesResponsesApi("gpt-5.4-mini"))
        assertFalse(usesResponsesApi("gpt-4.1-mini"))
    }

    @Test
    fun aResponsesRequestCarriesTheConversationAndTheTool() {
        val input = JsonArray().apply { add(JsonParser.parseString("""{"role":"user","content":"hello"}""")) }
        val tools = JsonArray().apply { add(JsonParser.parseString("""{"type":"function","name":"search_stores"}""")) }
        val body = responsesBody("gpt-6-luna", "You help shoppers.", input, tools)
        assertEquals("gpt-6-luna", body.get("model").asString)
        assertEquals("You help shoppers.", body.get("instructions").asString)
        assertEquals(
            "hello",
            body
                .getAsJsonArray("input")[0]
                .asJsonObject
                .get("content")
                .asString,
        )
        assertEquals(
            "search_stores",
            body
                .getAsJsonArray("tools")[0]
                .asJsonObject
                .get("name")
                .asString,
        )
        assertFalse(body.get("store").asBoolean)
        assertFalse(responsesBody("gpt-6-luna", "x", input, null).has("tools"))
    }

    @Test
    fun textAndFunctionCallsAreReadFromTheOutput() {
        val reply =
            JsonParser
                .parseString(
                    """{"output":[{"type":"reasoning","id":"r1"},""" +
                        """{"type":"function_call","call_id":"c1","name":"search_stores","arguments":"{\"query\":\"AirPods Pro 3\"}"},""" +
                        """{"type":"message","content":[{"type":"output_text","text":"Hi! "},{"type":"output_text","text":"How can I help?"}]}]}""",
                ).asJsonObject
        assertEquals("Hi! How can I help?", responsesText(reply))
        assertEquals(listOf("c1" to """{"query":"AirPods Pro 3"}"""), responsesCalls(reply))
    }

    @Test
    fun theServicesOwnErrorIsShown() {
        assertEquals(
            "The model gpt-6-luna is not supported on this endpoint.",
            errorMessage("""{"error":{"message":"The model gpt-6-luna is not supported on this endpoint.","type":"invalid_request_error"}}"""),
        )
        assertEquals("quota", errorMessage("""{"error":"quota"}"""))
        assertNull(errorMessage("not json"))
    }
}
