package com.twobits.ruled.data

import java.io.File

/** Speech to text for one recorded piece: Pro or the person's OpenAI key, through the app kit's router. */
fun interface Transcriber {
    suspend fun transcribe(
        audio: File,
        hint: String?,
    ): String
}
