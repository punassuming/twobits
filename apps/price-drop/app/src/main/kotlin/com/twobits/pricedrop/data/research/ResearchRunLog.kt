package com.twobits.pricedrop.data.research

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.twobits.agent.AgentRunResult
import com.twobits.agent.research.ServiceCount
import com.twobits.pricedrop.data.model.WatchedProduct
import com.twobits.webresearch.LoadedPage
import com.twobits.webresearch.ResearchTab

/**
 * Everything one research run did, step by step, so a run that finds nothing can be sent and read
 * (Rich, Dec 30: "We need better diagnostic monitoring"): each search with every service's answer
 * and what it kept or set aside, each page read with its timing, what the reader found or why no
 * price, what the AI decided and why, and what the run saved to the watch.
 *
 * Holds no keys or page text beyond a short look at what follows a page's title; it is written
 * as one JSON file that Debug info and the research tray share.
 */
class ResearchRunLog(
    /** "research" (the store pages) or "deep" (Deep research with AI). */
    val kind: String,
    private val product: WatchedProduct,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    val startedAt: Long = clock()
    private val lock = Any()
    private val candidates = JsonArray()
    private val searches = JsonArray()
    private val pages = JsonArray()
    private val saved = JsonArray()
    private var services: JsonArray? = null
    private var agent: JsonObject? = null
    private var result: JsonObject? = null

    /** A page the run will read, and where it came from: "current", "search" or "saved". */
    fun candidate(
        url: String,
        from: String,
        title: String,
        price: Double?,
    ) = synchronized(lock) {
        candidates.add(
            JsonObject().apply {
                addProperty("url", url)
                addProperty("from", from)
                addProperty("title", title)
                price?.let { addProperty("price", it) }
            },
        )
    }

    /** One store search: what each service answered, and each result kept or left out, with why. */
    fun search(note: ResearchSearchNote) =
        synchronized(lock) {
            searches.add(
                JsonObject().apply {
                    addProperty("atMs", clock() - startedAt)
                    addProperty("by", note.by)
                    addProperty("query", note.query)
                    note.problem?.let { addProperty("problem", it) }
                    add(
                        "services",
                        JsonArray().apply {
                            note.services.forEach { s ->
                                add(
                                    JsonObject().apply {
                                        addProperty("service", s.name)
                                        addProperty("status", s.status)
                                        addProperty("results", s.results)
                                        addProperty("ms", s.ms)
                                        s.message?.let { addProperty("message", it) }
                                    },
                                )
                            }
                        },
                    )
                    add(
                        "results",
                        JsonArray().apply {
                            note.results.forEach { r ->
                                add(
                                    JsonObject().apply {
                                        addProperty("title", r.title)
                                        r.url?.let { addProperty("url", it) }
                                        r.price?.let { addProperty("price", it) }
                                        r.match?.let { addProperty("match", it) }
                                        addProperty("kept", r.kept)
                                        r.why?.let { addProperty("why", it) }
                                    },
                                )
                            }
                        },
                    )
                },
            )
        }

    /** One page read: how long it took, what the reader saw on it, and how the tray shows it. */
    fun page(
        url: String,
        startMs: Long,
        endMs: Long,
        page: LoadedPage?,
        tab: ResearchTab,
    ) = synchronized(lock) {
        pages.add(
            JsonObject().apply {
                addProperty("url", url)
                addProperty("startMs", startMs - startedAt)
                addProperty("ms", endMs - startMs)
                addProperty("state", tab.state.name)
                tab.note?.let { addProperty("note", it) }
                tab.price?.let { addProperty("price", it) }
                if (tab.title.isNotBlank()) addProperty("title", tab.title)
                if (page == null) {
                    addProperty("reader", "the page didn't open")
                } else {
                    page.httpStatus?.let { addProperty("httpStatus", it) }
                    page.botCheck?.let { addProperty("botCheck", it) }
                    page.data?.priceFrom?.let { addProperty("priceFrom", it) }
                    page.data?.price?.let { addProperty("pagePrice", it) }
                    page.data?.currency?.let { addProperty("currency", it) }
                    addProperty("reader", page.diagnosis)
                }
            },
        )
    }

    /** What Deep research's AI did: its steps, what it judged each result and why, and its answer. */
    fun agent(
        run: AgentRunResult,
        model: String,
    ) = synchronized(lock) {
        val verdicts = run.evidence.verdicts()
        agent =
            JsonObject().apply {
                addProperty("model", model)
                addProperty("stopReason", run.stopReason.name)
                addProperty("costUsd", run.costUsd)
                addProperty("modelTurns", run.modelTurns)
                addProperty("toolCalls", run.toolCalls)
                addProperty("pageReads", run.pageReads)
                addProperty("ms", run.durationMs)
                run.error?.let { addProperty("error", it.message ?: it.javaClass.simpleName) }
                run.finish?.let { add("finish", it) }
                add(
                    "steps",
                    JsonArray().apply {
                        run.trace.forEach { step ->
                            add(
                                JsonObject().apply {
                                    addProperty("kind", step.kind.name)
                                    addProperty("label", step.label)
                                    if (step.durationMs > 0) addProperty("ms", step.durationMs)
                                    if (step.failed) addProperty("failed", true)
                                },
                            )
                        }
                    },
                )
                add(
                    "results",
                    JsonArray().apply {
                        run.evidence.all().forEach { e ->
                            add(
                                JsonObject().apply {
                                    addProperty("id", e.id)
                                    addProperty("from", e.source)
                                    addProperty("title", e.title)
                                    addProperty("url", e.url)
                                    e.price?.let { addProperty("price", it) }
                                    addProperty("pageRead", e.pageVerified)
                                    verdicts[e.id]?.let { v ->
                                        addProperty("verdict", v.verdict.key)
                                        addProperty("why", v.note)
                                    }
                                },
                            )
                        }
                    },
                )
            }
    }

    /** What each service did in the run: calls, failures and a model's tokens, for the cost tally. */
    fun services(list: List<ServiceCount>) =
        synchronized(lock) {
            services =
                JsonArray().apply {
                    list.forEach { count ->
                        add(
                            JsonObject().apply {
                                addProperty("name", count.name)
                                addProperty("calls", count.calls)
                                if (count.failedCalls > 0) addProperty("failed", count.failedCalls)
                                if (count.inputTokens > 0) addProperty("inputTokens", count.inputTokens)
                                if (count.outputTokens > 0) addProperty("outputTokens", count.outputTokens)
                            },
                        )
                    }
                }
        }

    /** A price the run saved to the watch, and where. */
    fun saved(
        url: String,
        price: Double,
        how: String,
    ) = synchronized(lock) {
        saved.add(
            JsonObject().apply {
                addProperty("url", url)
                addProperty("price", price)
                addProperty("how", how)
            },
        )
    }

    /** How the run ended: the line the tray showed and every page as the tray left it. */
    fun finish(
        message: String,
        tabs: List<ResearchTab>,
    ) = synchronized(lock) {
        result =
            JsonObject().apply {
                addProperty("ms", clock() - startedAt)
                addProperty("message", message)
                add(
                    "tray",
                    JsonArray().apply {
                        tabs.forEach { tab ->
                            add(
                                JsonObject().apply {
                                    addProperty("url", tab.url)
                                    addProperty("state", tab.state.name)
                                    if (tab.title.isNotBlank()) addProperty("title", tab.title)
                                    tab.price?.let { addProperty("price", it) }
                                    tab.note?.let { addProperty("note", it) }
                                    addProperty("canWatch", tab.canAdd)
                                },
                            )
                        }
                    },
                )
            }
    }

    /** A one-line account of the run for the debug log. */
    fun summary(): String =
        synchronized(lock) {
            val priced = (0 until pages.size()).count { pages[it].asJsonObject.has("price") }
            "$kind research: ${candidates.size()} pages to read, ${searches.size()} searches, ${pages.size()} read, $priced with a price, ${saved.size()} saved"
        }

    /** The whole run as pretty JSON. */
    fun toJson(exportedAt: Long = clock()): String =
        synchronized(lock) {
            val root =
                JsonObject().apply {
                    addProperty("app", "PriceDrop")
                    addProperty("kind", kind)
                    addProperty("startedAt", startedAt)
                    addProperty("exportedAt", exportedAt)
                    add(
                        "product",
                        JsonObject().apply {
                            addProperty("id", product.id)
                            addProperty("title", product.title)
                            addProperty("brand", product.brand)
                            addProperty("model", product.model)
                            addProperty("manufacturerPartNumber", product.manufacturerPartNumber)
                            addProperty("upc", product.upc)
                            addProperty("source", product.source)
                            addProperty("url", product.productUrl)
                            addProperty("currentPrice", product.currentPrice)
                            addProperty("equivalentPartNumbers", product.equivalentPartNumbers)
                        },
                    )
                    add("candidates", candidates.deepCopy())
                    add("searches", searches.deepCopy())
                    add("pages", pages.deepCopy())
                    agent?.let { add("agent", it.deepCopy()) }
                    services?.let { add("services", it.deepCopy()) }
                    add("saved", saved.deepCopy())
                    result?.let { add("result", it.deepCopy()) }
                }
            GsonBuilder()
                .setPrettyPrinting()
                .serializeSpecialFloatingPointValues()
                .create()
                .toJson(root)
        }
}

/** One store search as the research run saw it. */
data class ResearchSearchNote(
    /** Who searched: "research" for the run's own search, "ai" for a search Deep research asked for. */
    val by: String,
    val query: String,
    val services: List<Service> = emptyList(),
    val results: List<Result> = emptyList(),
    /** Why nothing came back, when that's the case: no service set up, every service failed. */
    val problem: String? = null,
) {
    data class Service(
        val name: String,
        val status: String,
        val results: Int,
        val ms: Long,
        val message: String?,
    )

    data class Result(
        val title: String,
        val url: String?,
        val price: Double?,
        /** How the match check classed it: EXACT, HIGH_CONFIDENCE, POSSIBLE_VARIANT or UNRELATED. */
        val match: String?,
        val kept: Boolean,
        val why: String?,
    )
}
