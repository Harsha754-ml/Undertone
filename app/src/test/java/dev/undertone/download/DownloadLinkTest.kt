package dev.undertone.download

import dev.undertone.network.Http
import java.io.ByteArrayInputStream
import java.net.UnknownHostException
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Test

class DownloadLinkTest {
    @Test fun recognizesAndNormalizesYouTubeVideoForms() {
        val id = "aqz-KE-bpKQ"
        val formats = listOf("https://youtu.be/$id", "https://youtu.be/$id?si=tracking",
            "https://www.youtube.com/watch?v=$id", "https://m.youtube.com/watch?v=$id",
            "https://www.youtube.com/shorts/$id", "Check out this video (https://youtu.be/$id?si=tracking).")
        formats.forEach { raw ->
            val link = parseDownloadLink(raw) as DownloadLink.YouTube
            assertEquals(id, link.video)
            assertEquals("https://www.youtube.com/watch?v=$id", link.url.toString())
        }
        val music = parseDownloadLink("https://music.youtube.com/watch?v=$id&list=PL_123&index=5&si=secret") as DownloadLink.YouTube
        assertEquals("https://music.youtube.com/watch?v=$id&list=PL_123&index=5", music.url.toString())
    }

    @Test fun recognizesPlaylistAndRetainsItsIdentifier() {
        listOf("www.youtube.com", "music.youtube.com").forEach { host ->
            val link = parseDownloadLink("https://$host/playlist?list=PL-test_123&si=tracker") as DownloadLink.YouTube
            assertNull(link.video)
            assertEquals("PL-test_123", link.playlist)
            assertEquals("https://$host/playlist?list=PL-test_123", link.url.toString())
        }
    }

    @Test fun separatesEmptyInvalidAndDirectLinks() {
        assertEquals(DownloadLink.Empty, parseDownloadLink("  "))
        for (input in listOf("anything", "http://youtu.be/aqz-KE-bpKQ", "https://youtu.be/wrong",
            "https://www.youtube.com/watch", "https://x:pass@host.example/song.mp3")) {
            assertEquals(input, DownloadLink.Invalid, parseDownloadLink(input))
        }
        val direct = "https://audio.example/signed.ogg?token=keep%2Fme&format=ogg"
        assertEquals(direct, (parseDownloadLink(direct) as DownloadLink.Direct).url.toString())
        assertTrue(parseDownloadLink("https://rr1.googlevideo.com/videoplayback") is DownloadLink.External)
    }

    @Test fun onlyARecognizedAudioPayloadBecomesReady() = runBlocking {
        val link = parseDownloadLink("https://audio.example/recording.ogg")
        val permitted = LinkInspector(Http(), fixture { request ->
            assertEquals("bytes=0-15", request.header("Range"))
            TransferResponse(206, 16, { if (it == "Content-Range") "bytes 0-15/1234" else null }) {
                ByteArrayInputStream("OggS.data-header".toByteArray())
            }
        })
        assertEquals(LinkReview.Ready("recording", "Ogg", 1234), permitted.inspect(link))
        val html = LinkInspector(Http(), fixture {
            TransferResponse(200, 32, { null }) { ByteArrayInputStream("<html>not audio</html>".toByteArray()) }
        })
        assertTrue(html.inspect(link) is LinkReview.Unavailable)
    }

    @Test fun classifiesConnectionFailureWithoutEnablingQueue() = runBlocking {
        val inspection = LinkInspector(Http(), fixture { throw UnknownHostException("test") })
        val review = inspection.inspect(parseDownloadLink("https://audio.example/recording.ogg"))
        assertTrue((review as LinkReview.Failed).retry)
    }

    private fun fixture(reply: (Request) -> TransferResponse): TransferEngine = object : TransferEngine {
        override val label = "Test fixture"
        override suspend fun <T> receive(request: Request, read: suspend (TransferResponse) -> T): T = read(reply(request))
    }
}
