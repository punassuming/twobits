package com.twobits.network

import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import java.util.concurrent.TimeUnit

/** Headers that carry an API key for one of the services the apps call. */
internal val SECRET_HEADERS =
    listOf(
        "Authorization",
        // Anthropic
        "x-api-key",
        // Gemini
        "x-goog-api-key",
        // Serper (header names are matched without regard to case)
        "X-API-KEY",
        // Brave Search
        "X-Subscription-Token",
    )

private val SECRET_QUERY = Regex("""([?&](?:api_key|apikey|key|access_token|token)=)[^&\s#]+""", RegexOption.IGNORE_CASE)

/** [line] with the value of any key-bearing query parameter replaced, e.g. SearchAPI's `api_key`. */
internal fun redactSecretQuery(line: String): String = SECRET_QUERY.replace(line) { "${it.groupValues[1]}██" }

object OkHttpClientFactory {
    fun create(debug: Boolean): OkHttpClient {
        val loggingInterceptor =
            HttpLoggingInterceptor { message ->
                HttpLoggingInterceptor.Logger.DEFAULT.log(redactSecretQuery(message))
            }.apply {
                level = if (debug) HttpLoggingInterceptor.Level.BODY else HttpLoggingInterceptor.Level.NONE
                SECRET_HEADERS.forEach { redactHeader(it) }
            }
        return OkHttpClient
            .Builder()
            .addInterceptor(loggingInterceptor)
            .connectTimeout(30L, TimeUnit.SECONDS)
            .writeTimeout(15L, TimeUnit.MINUTES)
            .readTimeout(20L, TimeUnit.MINUTES)
            .callTimeout(35L, TimeUnit.MINUTES)
            .build()
    }
}
