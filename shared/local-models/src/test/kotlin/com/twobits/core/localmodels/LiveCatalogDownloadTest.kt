package com.twobits.core.localmodels

import org.junit.Assert.assertEquals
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

    @Test
    fun `catalog checksums match what Hugging Face publishes`() {
        assumeTrue("set TWOBITS_LIVE_CATALOG=1 to run", System.getenv("TWOBITS_LIVE_CATALOG") == "1")
        val mismatches =
            LocalLlmModel.entries.mapNotNull { model ->
                val published = publishedSha256(model.downloadUrl)
                when {
                    published == null -> "${model.name}: no checksum published"
                    model.sha256 != null && model.sha256 != published -> "${model.name}: catalog ${model.sha256}, published $published"
                    else -> null
                }
            }
        assertEquals("checksum problems", emptyList<String>(), mismatches)
    }

    /**
     * Hugging Face answers a `resolve` URL with a redirect that carries the file's sha256 in
     * `X-Linked-ETag`, so the checksum can be read without downloading the file.
     */
    private fun publishedSha256(url: String): String? {
        val connection = URL(url).openConnection() as HttpURLConnection
        return try {
            connection.instanceFollowRedirects = false
            connection.requestMethod = "HEAD"
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.responseCode
            connection.getHeaderField("X-Linked-ETag")?.trim('"', ' ')
        } finally {
            connection.disconnect()
        }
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
