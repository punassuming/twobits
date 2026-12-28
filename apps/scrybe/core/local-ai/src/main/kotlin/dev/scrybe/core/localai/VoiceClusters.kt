package dev.scrybe.core.localai

import dev.scrybe.core.transcription.Voiceprints

/** One stretch of one voice: [speaker] is the voice's number in its recording, from 0. */
data class VoiceTurn(
    val startMs: Long,
    val endMs: Long,
    val speaker: Int,
)

/**
 * Pure helpers behind on-device speaker separation, kept apart from the native models so they can
 * be tested on the JVM. The voice model's own clustering splits a far-off or noisy speaker into
 * many small voices (Rich's Dec 15 recording came back as 17 to 43), so its result is tidied:
 * voices whose voiceprints sound alike are merged, and voices with only a few seconds of speech
 * are folded into the closest one. On that recording this gives two main voices plus two brief
 * ones, with either voice model.
 */
object VoiceClusters {
    /** Two voices whose voiceprints are at least this alike are taken as one person. */
    const val SAME_VOICE = 0.5f

    /** A voice with less speech than this is folded into the closest other voice. */
    const val MIN_VOICE_MS = 6_000L

    /** Turns of one voice closer than this are joined into one. */
    const val JOIN_GAP_MS = 1_000L

    fun normalize(v: FloatArray): FloatArray = Voiceprints.normalize(v)

    fun similarity(
        a: FloatArray,
        b: FloatArray,
    ): Float = Voiceprints.similarity(a, b)

    /** Speech per voice, in milliseconds. */
    fun speechMs(turns: List<VoiceTurn>): Map<Int, Long> = turns.groupBy { it.speaker }.mapValues { (_, list) -> list.sumOf { it.endMs - it.startMs } }

    /**
     * Merges alike voices, then folds in voices with little speech. [prints] holds each voice's
     * voiceprint; a merged voice's print is its members' prints weighted by how long each spoke.
     * Returns the turns with the surviving voices renumbered 0, 1, 2… by how much they spoke, and
     * each surviving voice's print. Checked on Rich's Dec 15 recording: two-minute or ten-minute
     * stretches both end at the same three voices.
     */
    fun tidy(
        turns: List<VoiceTurn>,
        prints: Map<Int, FloatArray>,
        sameVoice: Float = SAME_VOICE,
        minVoiceMs: Long = MIN_VOICE_MS,
    ): Pair<List<VoiceTurn>, Map<Int, FloatArray>> {
        val ownSpeech = speechMs(turns)
        val members = prints.keys.associateWith { mutableSetOf(it) }.toMutableMap()

        fun printOf(voice: Int): FloatArray? {
            val group = members[voice] ?: return prints[voice]
            val size = group.firstNotNullOfOrNull { prints[it]?.size } ?: return null
            val sum = FloatArray(size)
            for (m in group) {
                val p = prints[m] ?: continue
                val w = (ownSpeech[m] ?: 0L).toFloat().coerceAtLeast(1f)
                for (k in sum.indices) sum[k] += p[k] * w
            }
            return normalize(sum)
        }
        var current = turns
        while (true) {
            val speech = speechMs(current)
            if (speech.size <= 1) break
            val voices = speech.keys.sortedByDescending { speech[it] }
            val voicePrints = voices.associateWith { printOf(it) }
            var best: Triple<Float, Int, Int>? = null
            for ((i, a) in voices.withIndex()) {
                val pa = voicePrints[a] ?: continue
                for (b in voices.drop(i + 1)) {
                    val pb = voicePrints[b] ?: continue
                    val sim = similarity(pa, pb)
                    if (best == null || sim > best.first) best = Triple(sim, a, b)
                }
            }
            val (keep, drop) =
                if (best != null && best.first >= sameVoice) {
                    best.second to best.third
                } else {
                    val small = voices.lastOrNull { (speech[it] ?: 0L) < minVoiceMs } ?: break
                    val pSmall = voicePrints[small]
                    val target =
                        voices
                            .filter { it != small }
                            .maxByOrNull { other -> pSmall?.let { p -> voicePrints[other]?.let { similarity(p, it) } } ?: -1f }
                            ?: break
                    target to small
                }
            members.getOrPut(keep) { mutableSetOf(keep) } += members.remove(drop) ?: mutableSetOf(drop)
            current = current.map { if (it.speaker == drop) it.copy(speaker = keep) else it }
        }
        val speech = speechMs(current)
        val order =
            speech.keys
                .sortedByDescending { speech[it] }
                .withIndex()
                .associate { (index, old) -> old to index }
        val renumbered = join(current.map { it.copy(speaker = order.getValue(it.speaker)) })
        val outPrints = order.entries.mapNotNull { (old, new) -> printOf(old)?.let { new to it } }.toMap()
        return renumbered to outPrints
    }

    /** Joins a voice's turns that follow each other within [JOIN_GAP_MS], in time order. */
    fun join(turns: List<VoiceTurn>): List<VoiceTurn> {
        val out = ArrayList<VoiceTurn>()
        for (turn in turns.sortedBy { it.startMs }) {
            val last = out.lastOrNull()
            if (last != null && last.speaker == turn.speaker && turn.startMs - last.endMs <= JOIN_GAP_MS) {
                out[out.lastIndex] = last.copy(endMs = maxOf(last.endMs, turn.endMs))
            } else {
                out += turn
            }
        }
        return out
    }
}
