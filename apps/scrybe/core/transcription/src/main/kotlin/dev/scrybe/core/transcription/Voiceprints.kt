package dev.scrybe.core.transcription

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sqrt

/**
 * Voiceprints: a short vector a voice model makes from a few seconds of someone speaking, close
 * to the vectors it makes from the same person's other recordings. Used to tell who is who in a
 * recording by voice (Rich, Dec 27). The math here is pure, so it's tested on the JVM.
 */
object Voiceprints {
    /** A voice is taken to be a known person at this similarity or above... */
    const val MATCH_PERSON = 0.45f

    /** ...and only when the next-best person scores at least this much lower. */
    const val MATCH_MARGIN = 0.08f

    /** How a voice the app matched to a person by voice is labelled, until you confirm or change it. */
    const val MATCHED_BY_VOICE_SUFFIX = " · matched by voice"

    fun normalize(v: FloatArray): FloatArray {
        val length = sqrt(v.fold(0.0) { sum, x -> sum + x * x }).toFloat()
        return if (length == 0f) v else FloatArray(v.size) { v[it] / length }
    }

    fun similarity(
        a: FloatArray,
        b: FloatArray,
    ): Float {
        if (a.size != b.size) return 0f
        var dot = 0f
        for (i in a.indices) dot += a[i] * b[i]
        return dot
    }

    /**
     * The person whose voiceprint best matches [voice], or null when none is close enough or two
     * people match about as well. [people] maps a person's id to their voiceprint.
     */
    fun matchPerson(
        voice: FloatArray,
        people: Map<String, FloatArray>,
        minSimilarity: Float = MATCH_PERSON,
        minMargin: Float = MATCH_MARGIN,
    ): String? {
        val scored = people.mapValues { (_, print) -> similarity(voice, print) }.entries.sortedByDescending { it.value }
        val best = scored.firstOrNull() ?: return null
        val second = scored.getOrNull(1)?.value ?: -1f
        return best.key.takeIf { best.value >= minSimilarity && best.value - second >= minMargin }
    }

    /** A person's voiceprint with one more of their voices added, weighted by how many came before. */
    fun addVoice(
        current: StoredVoiceprint?,
        voice: FloatArray,
    ): StoredVoiceprint {
        if (current == null || current.vector.size != voice.size || current.count <= 0) return StoredVoiceprint(normalize(voice), 1)
        val n = current.count
        val mixed = FloatArray(voice.size) { (current.vector[it] * n + voice[it]) / (n + 1) }
        return StoredVoiceprint(normalize(mixed), minOf(n + 1, MAX_COUNT))
    }

    /** After this many voices, each new one still moves a person's voiceprint a little. */
    private const val MAX_COUNT = 20

    /** "v1;count;x,y,z…", as kept in a person's row. */
    fun encode(print: StoredVoiceprint): String = "v1;${print.count};" + print.vector.joinToString(",") { String.format(Locale.US, "%.5f", it) }

    fun decode(text: String?): StoredVoiceprint? {
        val parts = text?.split(';') ?: return null
        if (parts.size != 3 || parts[0] != "v1") return null
        val count = parts[1].toIntOrNull() ?: return null
        val vector = parts[2].split(',').map { it.toFloatOrNull() ?: return null }.toFloatArray()
        return if (vector.isEmpty()) null else StoredVoiceprint(vector, count)
    }
}

/** A person's voiceprint and how many of their voices went into it. */
class StoredVoiceprint(
    val vector: FloatArray,
    val count: Int,
)

/**
 * Each recording's voiceprints, one per speaker, kept on the phone in app storage so naming a
 * speaker can teach Scrybe that person's voice. Written by on-device speaker separation; a
 * recording separated in the cloud has none.
 */
@Singleton
class SessionVoiceStore
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) {
        private val dir = File(context.filesDir, "voiceprints/sessions")

        fun save(
            sessionId: String,
            voices: Map<String, FloatArray>,
        ) {
            dir.mkdirs()
            val text = voices.entries.joinToString("\n") { (speakerId, v) -> "$speakerId\t" + v.joinToString(",") { String.format(Locale.US, "%.5f", it) } }
            val file = fileFor(sessionId)
            val temp = File(dir, "${file.name}.tmp")
            temp.writeText(text)
            if (!temp.renameTo(file)) temp.delete()
        }

        fun load(sessionId: String): Map<String, FloatArray> {
            val file = fileFor(sessionId)
            if (!file.isFile) return emptyMap()
            return file
                .readLines()
                .mapNotNull { line ->
                    val tab = line.indexOf('\t')
                    if (tab <= 0) return@mapNotNull null
                    val vector =
                        line
                            .substring(tab + 1)
                            .split(',')
                            .mapNotNull { it.toFloatOrNull() }
                            .toFloatArray()
                    if (vector.isEmpty()) null else line.substring(0, tab) to vector
                }.toMap()
        }

        fun delete(sessionId: String) {
            fileFor(sessionId).delete()
        }

        private fun fileFor(sessionId: String) = File(dir, sessionId.replace(Regex("[^A-Za-z0-9._-]"), "_"))
    }
