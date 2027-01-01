package com.twobits.ruled.data

import java.io.File

/** Speech to text for one recorded piece: Pro, the person's OpenAI key or the speech model on the phone, through the app kit's router. */
fun interface Transcriber {
    suspend fun transcribe(
        audio: File,
        hint: String?,
    ): String
}
