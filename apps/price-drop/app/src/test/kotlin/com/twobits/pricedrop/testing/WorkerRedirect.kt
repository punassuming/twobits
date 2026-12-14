package com.twobits.pricedrop.testing

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient

/** Base URL of a running fake-upstream Worker (twobits-worker: `npm run dev:fake`), or null. */
val localWorkerUrl: String? = System.getProperty("twobits.workerUrl")?.takeIf { it.isNotBlank() }

/**
 * An OkHttpClient that sends every api.twobits.app request to [workerUrl] instead, leaving
 * the path, headers and body untouched. Any other host fails the call, so a test can never
 * reach a real provider by accident.
 */
fun workerRedirectClient(workerUrl: String): OkHttpClient {
    val target = workerUrl.toHttpUrl()
    return OkHttpClient
        .Builder()
        .addInterceptor(
            Interceptor { chain ->
                val original = chain.request()
                check(original.url.host == "api.twobits.app") {
                    "E2E test tried to reach ${original.url.host}; only the Worker is allowed."
                }
                val redirected =
                    original.url
                        .newBuilder()
                        .scheme(target.scheme)
                        .host(target.host)
                        .port(target.port)
                        .build()
                chain.proceed(original.newBuilder().url(redirected).build())
            },
        ).build()
}
