package dev.undertone.download

import dev.undertone.data.MAX_AUDIO_BYTES
import dev.undertone.data.audioContainer
import dev.undertone.network.Http
import dev.undertone.network.ServiceError
import dev.undertone.network.httpsUrl
import dev.undertone.network.text
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.Request

internal data class LinkMetadata(val title: String, val creator: String, val artwork: String)

internal sealed interface LinkReview {
    data object CheckingAudio : LinkReview
    data object LoadingMetadata : LinkReview
    data class Ready(val name: String, val format: String, val bytes: Long?) : LinkReview
    data class Listing(val metadata: LinkMetadata) : LinkReview
    data class CobaltReady(val media: CobaltMedia) : LinkReview
    data class Unavailable(val message: String) : LinkReview
    data class Failed(val message: String, val retry: Boolean) : LinkReview
}

internal class LinkInspector(private val http: Http, private val engine: TransferEngine = OkHttpTransfer(http.client)) {
    suspend fun inspect(link: DownloadLink): LinkReview = withContext(Dispatchers.IO) {
        try {
            when (link) {
                is DownloadLink.Direct -> probe(link.url)
                is DownloadLink.YouTube -> {
                    val video = link.video ?: return@withContext LinkReview.Unavailable(
                        "YouTube playlists open on YouTube. Import an exported playlist file to match tracks with your library."
                    )
                    val watch = HttpUrl.Builder().scheme("https").host("www.youtube.com").addPathSegment("watch")
                        .addQueryParameter("v", video).build()
                    val endpoint = HttpUrl.Builder().scheme("https").host("www.youtube.com").addPathSegment("oembed")
                        .addQueryParameter("url", watch.toString()).addQueryParameter("format", "json").build()
                    val json = http.json(Request.Builder().url(endpoint).build())
                    val title = json.text("title").take(240)
                    if (title.isBlank()) LinkReview.Failed("YouTube did not return public video details. Try again or open the link.", true)
                    else LinkReview.Listing(LinkMetadata(title, json.text("author_name").take(200),
                        json.text("thumbnail_url").takeIf { httpsUrl(it) != null }.orEmpty()))
                }
                is DownloadLink.External -> LinkReview.Unavailable(
                    "${link.platform} share links open the provider. Use an authorized audio file link or import a playlist export."
                )
                else -> LinkReview.Unavailable("Enter a valid HTTPS audio or YouTube link.")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            when (e) {
                is UnknownHostException -> LinkReview.Failed("Could not reach the source. Check your internet connection and retry.", true)
                is SocketTimeoutException -> LinkReview.Failed("The source timed out. Retry when the connection is stable.", true)
                is SSLException -> LinkReview.Failed("The source’s secure connection could not be verified.", false)
                is TransferFailure -> if (e.retry) LinkReview.Failed(e.message.orEmpty(), true) else LinkReview.Unavailable(e.message.orEmpty())
                is ServiceError -> LinkReview.Failed(
                    if (link is DownloadLink.YouTube) "YouTube did not return public video details. The video may be unavailable or embedding may be restricted." else e.message.orEmpty(),
                    true
                )
                is IOException -> LinkReview.Failed("The connection ended before the link could be checked. Retry.", true)
                else -> LinkReview.Failed("The source returned details that Undertone could not read.", true)
            }
        }
    }

    private suspend fun probe(source: HttpUrl): LinkReview {
        var url = source
        var useRange = true
        repeat(7) {
            val request = Request.Builder().url(url).header("Accept-Encoding", "identity")
                .apply { if (useRange) header("Range", "bytes=0-15") }.build()
            val response = engine.receive(request) { reply ->
                val next = if (reply.status in redirects) reply.header("Location")?.let(url::resolve) else null
                when {
                    reply.status in redirects -> {
                        if (next == null || httpsUrl(next.toString()) == null || parseDownloadLink(next.toString()) !is DownloadLink.Direct) {
                            throw TransferFailure("The link redirects to a restricted or unsupported destination.")
                        }
                        Probe.Next(next)
                    }
                    useRange && reply.status == 416 -> {
                        useRange = false
                        Probe.Next(url)
                    }
                    reply.status in setOf(401, 403) -> throw TransferFailure("The source denied access. Use an authorized audio link.")
                    reply.status in setOf(408, 429) || reply.status in 500..599 ->
                        throw TransferFailure("The source is temporarily unavailable. Try again shortly.", true)
                    reply.status !in setOf(200, 206) -> throw TransferFailure("The source returned HTTP ${reply.status}. Check the audio link.")
                    else -> {
                        val bytes = if (reply.status == 206) reply.header("Content-Range")?.let { partialRange.matchEntire(it) }
                            ?.groupValues?.getOrNull(1)?.toLongOrNull() ?: throw TransferFailure("The source did not return a valid audio preview range.")
                        else reply.length
                        if (bytes > MAX_AUDIO_BYTES) throw TransferFailure("This audio exceeds the 512 MB track limit.")
                        val header = ByteArray(16)
                        val count = reply.body()?.use { stream ->
                            var used = 0
                            while (used < header.size) {
                                val read = stream.read(header, used, header.size - used)
                                if (read <= 0) break
                                used += read
                            }
                            used
                        } ?: 0
                        val format = audioContainer(header, count)?.let(audioNames::get) ?: throw TransferFailure(
                            "This link does not return a recognized audio file. Use a direct MP3, FLAC, M4A, AAC, WAV, Ogg or Opus link."
                        )
                        val name = url.pathSegments.lastOrNull()?.substringBeforeLast('.')?.ifBlank { "Audio file" } ?: "Audio file"
                        Probe.Checked(LinkReview.Ready(name.take(160), format, bytes.takeIf { it > 0 }))
                    }
                }
            }
            when (response) {
                is Probe.Checked -> return response.result
                is Probe.Next -> url = response.url
            }
        }
        return LinkReview.Unavailable("This source redirected the audio request too many times.")
    }

    private sealed interface Probe {
        data class Next(val url: HttpUrl) : Probe
        data class Checked(val result: LinkReview.Ready) : Probe
    }

    private companion object {
        val redirects = setOf(301, 302, 303, 307, 308)
        val partialRange = Regex("bytes 0-[0-9]+/([0-9]+)")
        val audioNames = mapOf("audio/wav" to "WAV", "audio/flac" to "FLAC", "audio/ogg" to "Ogg",
            "audio/mp4" to "MP4 audio candidate", "audio/mpeg" to "MP3", "audio/aac" to "AAC")
    }
}
