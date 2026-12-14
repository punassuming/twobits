package com.twobits.localai

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * The download path every on-device model goes through (LiteRT-LM bundles and Scrybe's Whisper
 * archives alike). These files run to several gigabytes on phones with flaky connections, so the
 * cases covered here are the ones that cost a user a whole re-download or a corrupt model:
 * resume, a server that ignores Range, checksum mismatch, permanent errors and the
 * already-complete-but-not-yet-verified case.
 */
class ModelDownloaderTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private val client = OkHttpClient()
    private val payload = ByteArray(PAYLOAD_SIZE) { (it % 251).toByte() }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun dest() = File(tmp.root, "model.litertlm")

    private fun part() = File(tmp.root, "model.litertlm.part")

    private fun url() = server.url("/model.litertlm").toString()

    @Test
    fun `a full download installs the file, leaves no part file and reports 100 percent`() {
        server.enqueue(MockResponse().setBody(Buffer().write(payload)))
        val progress = mutableListOf<Int>()

        ModelDownloader.downloadFile(client, url(), dest(), expectedSha256 = sha256(payload)) { progress += it }

        assertArrayEquals(payload, dest().readBytes())
        assertFalse("part file must be renamed away", part().exists())
        assertEquals(100, progress.last())
        assertTrue("progress never goes backwards", progress.zipWithNext().all { (a, b) -> b >= a })
    }

    @Test
    fun `a leftover part file is resumed with a Range request instead of starting over`() {
        val already = PAYLOAD_SIZE / 3
        part().writeBytes(payload.copyOfRange(0, already))
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes $already-${PAYLOAD_SIZE - 1}/$PAYLOAD_SIZE")
                .setBody(Buffer().write(payload.copyOfRange(already, PAYLOAD_SIZE))),
        )

        ModelDownloader.downloadFile(client, url(), dest(), expectedSha256 = sha256(payload)) {}

        assertEquals("bytes=$already-", server.takeRequest().getHeader("Range"))
        assertArrayEquals(payload, dest().readBytes())
    }

    @Test
    fun `a server that ignores Range and sends the whole file does not get appended to the part file`() {
        part().writeBytes(payload.copyOfRange(0, PAYLOAD_SIZE / 2))
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(payload)))

        ModelDownloader.downloadFile(client, url(), dest(), expectedSha256 = null) {}

        assertEquals(PAYLOAD_SIZE.toLong(), dest().length())
        assertArrayEquals(payload, dest().readBytes())
    }

    @Test
    fun `a checksum mismatch fails at once, discards the bytes and installs nothing`() {
        server.enqueue(MockResponse().setBody(Buffer().write(payload)))

        assertFailsWithIOException {
            ModelDownloader.downloadFile(client, url(), dest(), expectedSha256 = "0".repeat(64)) {}
        }

        assertFalse(dest().exists())
        assertFalse("bad bytes must not be kept for a resume", part().exists())
        assertEquals("a bad checksum is not retried", 1, server.requestCount)
    }

    @Test
    fun `a 404 is permanent and is not retried`() {
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(MockResponse().setBody(Buffer().write(payload)))

        assertFailsWithIOException { ModelDownloader.downloadFile(client, url(), dest()) {} }

        assertEquals(1, server.requestCount)
        assertFalse(dest().exists())
    }

    @Test
    fun `a 401 from a licence-gated repo is permanent too`() {
        // This is what Hugging Face answers for gated repos such as google/gemma-3n-*: the
        // catalog's comments record two reverted attempts that hit exactly this.
        server.enqueue(MockResponse().setResponseCode(401))

        assertFailsWithIOException { ModelDownloader.downloadFile(client, url(), dest()) {} }

        assertEquals(1, server.requestCount)
    }

    @Test
    fun `a transient 503 is retried and the download then completes`() {
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(MockResponse().setBody(Buffer().write(payload)))

        ModelDownloader.downloadFile(client, url(), dest(), expectedSha256 = sha256(payload)) {}

        assertEquals(2, server.requestCount)
        assertArrayEquals(payload, dest().readBytes())
    }

    @Test
    fun `a 416 for a part file that is already complete installs it instead of discarding it`() {
        // The app died after the last byte arrived but before the checksum ran.
        part().writeBytes(payload)
        server.enqueue(MockResponse().setResponseCode(416).setHeader("Content-Range", "bytes */$PAYLOAD_SIZE"))

        ModelDownloader.downloadFile(client, url(), dest(), expectedSha256 = sha256(payload)) {}

        assertArrayEquals(payload, dest().readBytes())
    }

    @Test
    fun `application interceptors on the shared client are not used for model downloads`() {
        // Debug builds hand this the app's client with a BODY logging interceptor, which buffers a
        // whole multi-gigabyte response in memory. The downloader must strip it.
        val poisoned =
            client
                .newBuilder()
                .addInterceptor(Interceptor { error("application interceptor must not run for model downloads") })
                .build()
        server.enqueue(MockResponse().setBody(Buffer().write(payload)))

        ModelDownloader.downloadFile(poisoned, url(), dest()) {}

        assertArrayEquals(payload, dest().readBytes())
    }

    @Test
    fun `matchesSha256 ignores case`() {
        val file = tmp.newFile("x.bin").apply { writeBytes(payload) }
        assertTrue(ModelDownloader.matchesSha256(file, sha256(payload).uppercase()))
        assertFalse(ModelDownloader.matchesSha256(file, "f".repeat(64)))
    }

    @Test
    fun `stale part files are cleaned up and fresh ones are kept`() {
        val stale = tmp.newFile("old.litertlm.part").apply { setLastModified(System.currentTimeMillis() - FOUR_DAYS_MS) }
        val fresh = tmp.newFile("new.litertlm.part")
        val installed = tmp.newFile("done.litertlm").apply { setLastModified(System.currentTimeMillis() - FOUR_DAYS_MS) }

        ModelDownloader.cleanupStalePartialFiles(tmp.root)

        assertFalse(stale.exists())
        assertTrue(fresh.exists())
        assertTrue("an installed model is never treated as a stale partial", installed.exists())
    }

    @Test
    fun `orphaned entries are everything not in the known set, and deleting them reports the bytes freed`() {
        tmp.newFile("keep.litertlm").writeBytes(ByteArray(10))
        tmp.newFile("retired-model.litertlm").writeBytes(ByteArray(7))
        tmp.newFolder("old-whisper").also { File(it, "a.onnx").writeBytes(ByteArray(5)) }

        val orphans = ModelDownloader.orphanedEntries(tmp.root, setOf("keep.litertlm")).map { it.name }.toSet()
        assertEquals(setOf("retired-model.litertlm", "old-whisper"), orphans)

        assertEquals(12L, ModelDownloader.deleteOrphanedEntries(tmp.root, setOf("keep.litertlm")))
        assertTrue(File(tmp.root, "keep.litertlm").exists())
        assertNull(ModelDownloader.orphanedEntries(tmp.root, setOf("keep.litertlm")).firstOrNull())
    }

    private fun assertFailsWithIOException(block: () -> Unit) {
        try {
            block()
            fail("expected an IOException")
        } catch (expected: IOException) {
            // expected
        }
    }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private companion object {
        const val PAYLOAD_SIZE = 64 * 1024 + 17
        const val FOUR_DAYS_MS = 4L * 24 * 60 * 60 * 1000
    }
}
