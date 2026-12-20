package com.shelfsnap.app.data.remote

import com.shelfsnap.app.data.model.MarketQuery
import org.junit.Assert.assertEquals
import org.junit.Test

class ResearchUsageTest {
    @Test
    fun countsSearchesReadsAndTokensPerService() {
        val evidence =
            SearchEvidence(
                queries =
                    listOf(
                        MarketQuery("Serper.dev", "a"),
                        MarketQuery("Serper.dev", "b", error = "HTTP 500"),
                        MarketQuery("SearchAPI.io", "c"),
                    ),
                readAttempts = 2,
            )
        val tally =
            UsageTally().apply {
                addEvidence(evidence, "Jina Reader")
                add("OpenAI", inputTokens = 3_210, outputTokens = 512)
            }

        val usage = tally.list()

        assertEquals(listOf("Serper.dev", "SearchAPI.io", "Jina Reader", "OpenAI"), usage.map { it.name })
        assertEquals(1, usage.first().failedCalls)
        assertEquals(
            "6 API calls: Serper.dev: 2 calls (1 failed) · SearchAPI.io: 1 call · Jina Reader: 2 calls · " +
                "OpenAI: 1 call, 3,210 tokens in, 512 out",
            usageSummary(usage),
        )
    }

    @Test
    fun readsTokenCountsFromBothOpenAiApis() {
        assertEquals(120 to 40, parseOpenAiUsage("""{"usage":{"prompt_tokens":120,"completion_tokens":40}}"""))
        assertEquals(900 to 300, parseOpenAiUsage("""{"usage":{"input_tokens":900,"output_tokens":300}}"""))
        assertEquals(0 to 0, parseOpenAiUsage("not json"))
    }
}
