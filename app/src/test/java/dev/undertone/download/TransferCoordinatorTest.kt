package dev.undertone.download

import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.InputStream
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TransferCoordinatorTest {
    @get:Rule val files = TemporaryFolder()
    private val request = Request.Builder().url("https://media.example.test/selected.flac").build()

    @Test fun clearingStageRemovesYtDlpTemporaryFiles() {
        val stage = stage()
        val filesToRemove = listOf(stage.file) + listOf("part", "ytdl", "progress", "progress.tmp", "extractor-cancel")
            .map { suffix -> java.io.File(stage.file.parentFile, "${stage.file.name}.$suffix") }
        filesToRemove.forEach { it.writeText("partial") }
        stage.clear()
        assertTrue(filesToRemove.none(java.io.File::exists))
    }

    @Test fun resumesTheSameBytesOnTheFallbackTransport() = runBlocking {
        val stage = stage()
        val primary = Fixture("OkHttp") {
            response(200, 10, mapOf("ETag" to "\"v1\"")) {
                object : InputStream() {
                    private var delivered = false
                    override fun read(): Int = error("Use the array read.")
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        if (delivered) throw EOFException("Network disconnected")
                        delivered = true
                        "0123".encodeToByteArray().copyInto(b, off)
                        return 4
                    }
                }
            }
        }
        val fallback = Fixture("Android HTTPS") {
            assertEquals(request.url, it.url)
            assertEquals("bytes=4-", it.header("Range"))
            assertEquals("\"v1\"", it.header("If-Range"))
            response(206, 6, mapOf("ETag" to "\"v1\"", "Content-Range" to "bytes 4-9/10"), "456789")
        }
        TransferCoordinator(primary, fallback).download(request, false, stage)
        assertEquals("0123456789", stage.file.readText())
    }

    @Test fun rejectsMismatchedRangeAndRestartsWithFullRepresentation() = runBlocking {
        val stage = stage()
        val first = Fixture("First response") {
            response(200, 10, mapOf("ETag" to "\"old\""), "0123")
        }
        val fallback = Fixture("Retry") {
            if (it.header("Range") != null) {
                response(206, 6, mapOf("ETag" to "\"new\"", "Content-Range" to "bytes 4-9/10"), "wrong!")
            } else response(200, 10, mapOf("ETag" to "\"new\""), "abcdefghij")
        }
        TransferCoordinator(first, fallback).download(request, false, stage)
        assertEquals("abcdefghij", stage.file.readText())
        assertEquals(2, fallback.requests.size)
    }

    @Test fun restartsWhenTheServerIgnoresRange() = runBlocking {
        val first = Fixture("First") { response(200, 10, mapOf("ETag" to "\"old\""), "0123") }
        val second = Fixture("Second") {
            assertNotNull(it.header("Range"))
            response(200, 10, mapOf("ETag" to "\"new\""), "abcdefghij")
        }
        val stage = stage()
        TransferCoordinator(first, second).download(request, false, stage)
        assertEquals("abcdefghij", stage.file.readText())
    }

    @Test fun accessDenialNeverTriggersAnotherEngine() = runBlocking {
        val stage = stage()
        val forbidden = Fixture("Primary") { response(403, -1) { null } }
        val fallback = Fixture("Fallback") { error("Access denial must be final.") }
        assertEquals(403, failure { TransferCoordinator(forbidden, fallback).download(request, false, stage) }.status)
        assertFalse(stage.file.exists())
    }

    @Test fun authenticatedTransportNeverFallsBackOrFollowsRedirects() = runBlocking {
        val fallback = Fixture("Fallback") { error("Personal server credentials stay on the primary path.") }
        val primary = Fixture("Primary") {
            response(302, -1, mapOf("Location" to "https://another.example.test/audio")) { null }
        }
        assertTrue(failure { TransferCoordinator(primary, fallback).download(request, true, stage()) }.message!!.contains("redirected"))
        assertEquals(1, primary.requests.size)
    }

    @Test fun rejectsCleartextRedirectAndHtml() = runBlocking {
        val fallback = Fixture("Fallback") { error("A policy rejection cannot reach fallback.") }
        val redirect = Fixture("Primary") { response(302, -1, mapOf("Location" to "http://media.example.test/clear.flac")) { null } }
        val html = Fixture("Primary") { response(200, 5, mapOf("Content-Type" to "text/html"), "<htm>") }
        assertTrue(failure { TransferCoordinator(redirect, fallback).download(request, false, stage()) }.message!!.contains("unsupported address"))
        val stage = stage()
        assertTrue(failure { TransferCoordinator(html, fallback).download(request, false, stage) }.message!!.contains("web page"))
        assertFalse(stage.file.exists())
    }

    @Test fun checksSpaceBeforeOpeningTheBody() = runBlocking {
        val primary = Fixture("Primary") { response(200, 8) { error("Must check storage first.") } }
        val fallback = Fixture("Fallback") { error("Low storage cannot reach fallback.") }
        val stage = stage()
        assertTrue(failure { TransferCoordinator(primary, fallback) { 10L }.download(request, false, stage) }.message!!.contains("storage"))
        assertFalse(stage.file.exists())
    }

    @Test fun usesEstimatedLengthForProgressWithoutTreatingItAsExact() = runBlocking {
        val stage = stage()
        val primary = Fixture("Cobalt tunnel") {
            response(200, -1, mapOf("Estimated-Content-Length" to "10"), "123456789")
        }
        val progress = mutableListOf<TransferProgress>()
        TransferCoordinator(primary, Fixture("Fallback") { error("No fallback needed") })
            .download(request, false, stage, { progress += it })
        assertEquals("123456789", stage.file.readText())
        assertEquals(10L, progress.last().total)
        assertEquals(9L, progress.last().bytes)
    }

    @Test fun trustedResolvedMediaMayRedirectButCredentialsDoNotCrossHosts() = runBlocking {
        val request = request.newBuilder().header("Authorization", "Api-Key test-only").build()
        val primary = Fixture("Configured resolver") {
            if (it.url.host == request.url.host) {
                response(302, -1, mapOf("Location" to "https://rr1.googlevideo.com/audio")) { null }
            } else {
                assertNull(it.header("Authorization"))
                response(200, 4, emptyMap(), "data")
            }
        }
        val fallback = Fixture("Fallback") { error("No fallback needed") }
        val stage = stage()
        TransferCoordinator(primary, fallback).download(request, false, stage, allowResolvedMedia = true)
        assertEquals("data", stage.file.readText())
    }

    private fun stage() = DownloadStage(files.newFolder(), "local")

    private suspend fun failure(block: suspend () -> Unit): TransferFailure {
        try { block() } catch (e: TransferFailure) { return e }
        error("Expected transfer rejection")
    }

    private fun response(status: Int, length: Long, headers: Map<String, String> = emptyMap(), body: () -> InputStream?) =
        TransferResponse(status, length, headers::get, body)

    private fun response(status: Int, length: Long, headers: Map<String, String>, text: String) =
        response(status, length, headers) { ByteArrayInputStream(text.encodeToByteArray()) }

    private class Fixture(override val label: String, private val handler: (Request) -> TransferResponse) : TransferEngine {
        val requests = mutableListOf<Request>()
        override suspend fun <T> receive(request: Request, read: suspend (TransferResponse) -> T): T {
            requests += request
            return read(handler(request))
        }
    }
}
