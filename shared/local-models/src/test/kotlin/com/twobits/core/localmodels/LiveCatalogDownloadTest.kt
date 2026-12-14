package com.twobits.core.localmodels

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL

/**
 * Opt-in network check that every catalog download is still reachable the way the apps fetch it:
 * a plain unauthenticated GET, which Hugging Face answers with 401 for licence-gated repos. Off
 * by default so CI never depends on Hugging Face; run with TWOBITS_LIVE_CATALOG=1 before a
 * release, or after editing the catalog.
 */
class LiveCatalogDownloadTest {
    @Test
    fun `every catalog URL serves bytes without a login`() {
        assumeTrue("set TWOBITS_LIVE_CATALOG=1 to run", System.getenv("TWOBITS_LIVE_CATALOG") == "1")
        val failures =
            LocalLlmModel.entries.mapNotNull { model ->
                val code = firstByteStatus(model.downloadUrl)
                if (code == HTTP_PARTIAL || code == HttpURLConnection.HTTP_OK) null else "${model.name}: HTTP $code"
            }
        assertTrue("unreachable downloads: $failures", failures.isEmpty())
    }

    private fun firstByteStatus(url: String): Int {
        val connection = URL(url).openConnection() as HttpURLConnection
        return try {
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("Range", "bytes=0-0")
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.responseCode
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val HTTP_PARTIAL = 206
        const val TIMEOUT_MS = 30_000
    }
}
