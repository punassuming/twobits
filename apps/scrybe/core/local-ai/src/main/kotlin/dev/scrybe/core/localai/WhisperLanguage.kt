package dev.scrybe.core.localai

import java.util.Locale

/**
 * Picks the language code handed to an on-device Whisper model. English-only models (".en") only
 * know English. A multilingual model gets the one language in the "Spoken languages" setting, or
 * an empty code (Whisper detects it per window) when the setting names more than one. A blank
 * setting keeps English, which is what every model was given before this setting reached Whisper.
 */
internal object WhisperLanguage {
    private const val ENGLISH = "en"
    private const val AUTO_DETECT = ""

    fun forModel(
        filePrefix: String,
        spokenLanguages: String,
    ): String {
        if (filePrefix.endsWith(".en")) return ENGLISH
        val names =
            spokenLanguages
                .split(',', ';', '/')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        if (names.isEmpty()) return ENGLISH
        val codes = names.map { codeFor(it) }
        return when {
            codes.any { it == null } -> AUTO_DETECT
            codes.distinct().size == 1 -> codes.first()!!
            else -> AUTO_DETECT
        }
    }

    /** "Korean", "korean" or "ko" give "ko"; a name Java doesn't know gives null. */
    fun codeFor(name: String): String? {
        val lower = name.lowercase(Locale.ROOT)
        val isoCodes = Locale.getISOLanguages()
        if (lower.length == 2 && lower in isoCodes) return lower
        return isoCodes.firstOrNull { code ->
            Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH).equals(name, ignoreCase = true)
        }
    }
}
