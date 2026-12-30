package com.twobits.agent.research

import com.twobits.agent.AgentEvent
import com.twobits.agent.AgentHarness
import com.twobits.agent.AgentRunRequest
import com.twobits.agent.AgentRunResult
import com.twobits.agent.EvidenceStore
import com.twobits.agent.ModelAdapter

/**
 * The parts of a Deep research run that differ from app to app: what is searched and read first,
 * the model's tools and prompt, the steps after it finishes, and how the answer is built. The
 * order of the steps, and what happens when one fails, is [DeepResearchEngine]'s.
 *
 * [S] is what the opening searches and reads found; [T] is the app's answer.
 */
interface DeepResearchSteps<S, T> {
    /** The opening searches, and page reads of their results, before the model starts. */
    suspend fun seed(): S

    /** Fills [evidence] with what [seed] found, marking pages already read. */
    fun startEvidence(
        seed: S,
        evidence: EvidenceStore,
    )

    /** True when every opening search failed, so the model's own searches would fail too. */
    fun searchIsDown(seed: S): Boolean

    /**
     * Reads pages before the model judges, so it sees prices and not only links. Shelf Snap's
     * seed reads its pages itself; PriceDrop reads its top results here.
     */
    suspend fun readBeforeModel(
        seed: S,
        evidence: EvidenceStore,
    ) {}

    /** Called once the model is about to start judging, e.g. to show progress. */
    fun beforeModel(seed: S) {}

    /** The model's run: its prompt, the app's tools and its caps. */
    fun modelRequest(
        seed: S,
        evidence: EvidenceStore,
    ): AgentRunRequest

    /** Progress labels from the model's run. */
    fun onProgress(
        label: String,
        seed: S,
    ) {}

    /** Each model turn and tool call as it happens, for the run's debug log and service tally. */
    fun onEvent(event: AgentEvent) {}

    /**
     * Steps after the model finished, such as opening matches that still have no price. Returns
     * the run with what they did counted in it.
     */
    suspend fun afterFinish(
        seed: S,
        run: AgentRunResult,
    ): AgentRunResult = run

    /** The answer from a run that finished. */
    fun result(
        seed: S,
        run: AgentRunResult,
    ): T

    /**
     * The answer when the model can't give one: [run] is null when search was down and the model
     * never ran, or the run that stopped before it finished. A run is never worse than the
     * app's one-step estimate.
     */
    suspend fun fallback(
        seed: S,
        run: AgentRunResult?,
    ): T

    /** Last, with the answer: the run's summary for the debug log, and its debug details. */
    fun complete(
        answer: T,
        seed: S,
        run: AgentRunResult?,
    ): T = answer
}

/**
 * One Deep research run, the same in every app: search and read first, skip the model when
 * search is down, let the model judge with the app's tools, fill in after it finishes, and fall
 * back to an estimate when it can't finish.
 */
class DeepResearchEngine(
    private val adapter: ModelAdapter,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    suspend fun <S, T> run(steps: DeepResearchSteps<S, T>): T {
        val seed = steps.seed()
        val evidence = EvidenceStore()
        steps.startEvidence(seed, evidence)
        if (steps.searchIsDown(seed)) {
            // Every search failed, even on a second try, so the model's own searches would fail
            // the same way: a Dec 28 Shelf Snap run spent 7 model turns and 54 s finding that out.
            return steps.complete(steps.fallback(seed, null), seed, null)
        }
        steps.readBeforeModel(seed, evidence)
        steps.beforeModel(seed)
        val run =
            AgentHarness(adapter, clock).run(
                request = steps.modelRequest(seed, evidence),
                onProgress = { label -> steps.onProgress(label, seed) },
                onEvent = steps::onEvent,
            )
        val finalRun = if (run.finished) steps.afterFinish(seed, run) else run
        val answer = if (finalRun.finished) steps.result(seed, finalRun) else steps.fallback(seed, finalRun)
        return steps.complete(answer, seed, finalRun)
    }
}
