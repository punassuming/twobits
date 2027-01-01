package com.shelfsnap.app.data.remote.agent

import androidx.test.core.app.ApplicationProvider
import com.google.gson.JsonParser
import com.shelfsnap.app.data.model.Condition
import com.shelfsnap.app.data.model.Item
import com.shelfsnap.app.data.remote.PriceResearchResult
import com.shelfsnap.app.data.remote.PriceResearchService
import com.shelfsnap.app.data.remote.search.BraveSearchService
import com.shelfsnap.app.data.remote.search.FirecrawlReaderService
import com.shelfsnap.app.data.remote.search.JinaAiSearchService
import com.shelfsnap.app.data.remote.search.JinaReaderService
import com.shelfsnap.app.data.remote.search.PageReaderResolver
import com.shelfsnap.app.data.remote.search.ReaderProvider
import com.shelfsnap.app.data.remote.search.SearchApiService
import com.shelfsnap.app.data.remote.search.SearchProvider
import com.shelfsnap.app.data.remote.search.SerperSearchService
import com.shelfsnap.app.data.remote.search.WebSearchResolver
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.abs

/**
 * Scores Deep research against the standard pipeline on the evaluation set in
 * `src/test/resources/deep-research-eval/items.json`.
 *
 * Calls real services with real keys, so it is skipped unless the keys are set:
 *
 * ```
 * SHELFSNAP_EVAL_OPENAI_KEY=sk-...  SHELFSNAP_EVAL_SEARCHAPI_KEY=...   # or SHELFSNAP_EVAL_SERPER_KEY
 * SHELFSNAP_EVAL_JINA_KEY=...       # optional, enables page reads
 * ./gradlew :app:testDebugUnitTest --tests '*DeepResearchEvalTest*'
 * ```
 *
 * Results go to `app/build/outputs/deep-research-eval/results.csv`, one row per item, with each
 * pipeline's price, comp count, time and the error against `reference_price` where one is set.
 * The design's gate: Deep research wins on median error at no more than 1.5 times the cost.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class DeepResearchEvalTest {
    @Test
    fun itemSetIsWellFormed() {
        val items = loadItems()
        assertEquals(30, items.size)
        assertEquals(items.size, items.map { it.id }.distinct().size)
    }

    @Test
    fun compareWithStandardPipeline() {
        val openAiKey = System.getenv("SHELFSNAP_EVAL_OPENAI_KEY").orEmpty()
        val providers =
            listOfNotNull(
                System.getenv("SHELFSNAP_EVAL_SEARCHAPI_KEY")?.takeIf { it.isNotBlank() }?.let { SearchProvider.SEARCHAPI to it },
                System.getenv("SHELFSNAP_EVAL_SERPER_KEY")?.takeIf { it.isNotBlank() }?.let { SearchProvider.SERPER to it },
            )
        assumeTrue("Set SHELFSNAP_EVAL_OPENAI_KEY and a search key to run the evaluation", openAiKey.isNotBlank() && providers.isNotEmpty())
        val readerKey = System.getenv("SHELFSNAP_EVAL_JINA_KEY")?.takeIf { it.isNotBlank() }
        val searchResolver = WebSearchResolver(BraveSearchService(), JinaAiSearchService(), SearchApiService(), SerperSearchService())
        val readerResolver = PageReaderResolver(JinaReaderService(), FirecrawlReaderService(), mockk(relaxed = true))
        val standard = PriceResearchService(ApplicationProvider.getApplicationContext(), searchResolver, readerResolver, mockk(relaxed = true))
        val agent = ShelfSnapPriceAgent(mockk(relaxed = true), standard, searchResolver, readerResolver, mockk(relaxed = true))
        val rows = mutableListOf(CSV_HEADER)
        loadItems().forEach { evalItem ->
            runBlocking {
                val item = evalItem.toItem()
                val (std, stdMs) =
                    timed {
                        standard.research(item, openAiKey, providers, ReaderProvider.JINA, readerKey)
                    }
                val (deep, deepMs) =
                    timed {
                        val request =
                            DeepResearchRequest(
                                item = item,
                                model = "gpt-6-luna",
                                openAiAuthHeader = "Bearer $openAiKey",
                                searchProviders = providers,
                                readerProvider = ReaderProvider.JINA,
                                readerKey = readerKey,
                            )
                        agent.research(request)
                    }
                rows.add(row(evalItem, std, stdMs, deep, deepMs))
            }
        }
        val out = File("build/outputs/deep-research-eval/results.csv")
        out.parentFile?.mkdirs()
        out.writeText(rows.joinToString("\n") + "\n")
    }

    private suspend fun timed(block: suspend () -> PriceResearchResult): Pair<PriceResearchResult, Long> {
        val start = System.currentTimeMillis()
        val result = block()
        return result to System.currentTimeMillis() - start
    }

    private fun row(
        item: EvalItem,
        std: PriceResearchResult,
        stdMs: Long,
        deep: PriceResearchResult,
        deepMs: Long,
    ): String {
        val stdPrice = std.research.averageSoldPrice.takeIf { std.error == null }
        val deepPrice = deep.research.averageSoldPrice.takeIf { deep.error == null }
        return listOf(
            item.id,
            item.referencePrice?.toString().orEmpty(),
            stdPrice?.let { "%.2f".format(it) }.orEmpty(),
            std.research.comps.size
                .toString(),
            stdMs.toString(),
            errorPct(stdPrice, item.referencePrice),
            deepPrice?.let { "%.2f".format(it) }.orEmpty(),
            deep.research.comps.size
                .toString(),
            deepMs.toString(),
            errorPct(deepPrice, item.referencePrice),
            "%.4f".format(deep.research.deepResearch?.costUsd ?: 0.0),
            (deep.research.deepResearch?.fallbackReason != null).toString(),
            (std.error ?: deep.error ?: "").replace(",", ";"),
        ).joinToString(",")
    }

    private fun errorPct(
        price: Double?,
        reference: Double?,
    ): String {
        if (price == null || reference == null || reference <= 0.0 || price <= 0.0) return ""
        return "%.1f".format(abs(price - reference) / reference * PERCENT)
    }

    private data class EvalItem(
        val id: String,
        val title: String,
        val brand: String,
        val model: String,
        val category: String,
        val condition: String,
        val referencePrice: Double?,
    ) {
        fun toItem() =
            Item(
                title = title,
                brand = brand,
                model = model,
                category = category,
                condition = Condition.entries.firstOrNull { it.name == condition } ?: Condition.GOOD,
            )
    }

    private fun loadItems(): List<EvalItem> {
        val text =
            requireNotNull(javaClass.classLoader?.getResource("deep-research-eval/items.json")) { "items.json missing" }
                .readText()
        return JsonParser.parseString(text).asJsonObject.getAsJsonArray("items").map { element ->
            val o = element.asJsonObject
            EvalItem(
                id = o.get("id").asString,
                title = o.get("title").asString,
                brand = o.get("brand").asString,
                model = o.get("model").asString,
                category = o.get("category").asString,
                condition = o.get("condition").asString,
                referencePrice = o.get("reference_price")?.takeIf { !it.isJsonNull }?.asDouble,
            )
        }
    }

    private companion object {
        const val PERCENT = 100.0
        const val CSV_HEADER =
            "id,reference_price,standard_price,standard_comps,standard_ms,standard_error_pct," +
                "deep_price,deep_comps,deep_ms,deep_error_pct,deep_cost_usd,deep_fell_back,error"
    }
}
