package dev.scrybe.core.model

/**
 * OpenAI file-transcription models offered in settings. OpenAI shuts down whisper-1,
 * gpt-4o-transcribe and gpt-4o-mini-transcribe on 26 Feb 2027 and names gpt-transcribe as their
 * replacement. "whisper-large-v3" was listed here before, but OpenAI's API never served it.
 */
enum class OpenAiTranscriptionModel(
    val apiName: String,
    val title: String,
    val subtitle: String,
    val costLabel: String,
) {
    GPT_TRANSCRIBE(
        apiName = "gpt-transcribe",
        title = "GPT Transcribe",
        subtitle = "Best value · recommended",
        costLabel = "$0.0045/min",
    ),
    GPT_4O_MINI_TRANSCRIBE(
        apiName = "gpt-4o-mini-transcribe",
        title = "GPT-4o mini Transcribe",
        subtitle = "Retiring 26 Feb 2027",
        costLabel = "$0.003/min",
    ),
    GPT_4O_TRANSCRIBE(
        apiName = "gpt-4o-transcribe",
        title = "GPT-4o Transcribe",
        subtitle = "Retiring 26 Feb 2027",
        costLabel = "$0.006/min",
    ),
    WHISPER_1(
        apiName = "whisper-1",
        title = "Whisper 1",
        subtitle = "Retiring 26 Feb 2027",
        costLabel = "$0.006/min",
    ),
    ;

    companion object {
        val default: OpenAiTranscriptionModel = GPT_TRANSCRIBE

        fun fromApiName(name: String): OpenAiTranscriptionModel = entries.firstOrNull { it.apiName == name } ?: default
    }
}
