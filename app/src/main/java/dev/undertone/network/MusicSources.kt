package dev.undertone.network

import android.icu.text.Transliterator
import dev.undertone.core.Recording
import dev.undertone.core.SourceResult
import dev.undertone.core.languageName
import dev.undertone.core.sameRecording
import dev.undertone.core.searchRank
import dev.undertone.data.Preferences
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope
import okhttp3.HttpUrl
import okhttp3.Request

const val JAMENDO = "Jamendo"
const val SERVER = "Personal server"
const val DIRECT = "Direct link"
const val CATALOG = "MusicBrainz"

interface MusicSource {
    val name: String
    suspend fun search(query: String): List<SourceResult>
}

class CatalogSearch(private val http: Http, private val brainz: MusicBrainz) {
    data class Results(val items: List<SourceResult>, val errors: List<String>)

    suspend fun search(query: String, prefs: Preferences, recording: Recording? = null): Results = supervisorScope {
        val sources = buildList {
            if (recording == null) add(brainz)
            if (prefs.jamendo.isNotBlank()) add(JamendoSource(http, prefs.jamendo))
            if (prefs.server.isNotBlank()) add(SubsonicSource(http, prefs))
        }
        val latin = transliterate(query)
        val lists = sources.map { provider ->
            async {
                try {
                    val first = provider.search(query)
                    val items = if (first.isEmpty() && latin.isNotBlank() && !latin.equals(query, true)) provider.search(latin) else first
                    items to null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emptyList<SourceResult>() to ("${provider.name} · " + (e as? ServiceError)?.message.orEmpty()
                        .ifBlank { "Connection failed. Check internet access or try again." })
                }
            }
        }.map { it.await() }
        val results = lists.flatMap { it.first }
            .filter { recording == null || (it.resource.isNotBlank() && sameRecording(recording, it.recording)) }
            .distinctBy { if (it.resource.isNotBlank()) it.provider to it.resource else it.provider to it.external }
            .sortedByDescending {
                maxOf(searchRank(query, it.recording.title, it.recording.artist, it.recording.album, it.recording.language),
                    searchRank(latin.ifBlank { query }, it.recording.title, it.recording.artist, it.recording.album, it.recording.language))
            }
        Results(results, lists.mapNotNull { it.second })
    }

    private fun transliterate(value: String): String = if (android.os.Build.VERSION.SDK_INT >= 29) {
        runCatching { Transliterator.getInstance("Any-Latin; Latin-ASCII").transliterate(value) }.getOrDefault(value)
    } else value
}

class JamendoSource(private val http: Http, private val clientId: String) : MusicSource {
    override val name = JAMENDO

    override suspend fun search(query: String): List<SourceResult> {
        val url = base("tracks")
            .addQueryParameter("search", query)
            .addQueryParameter("include", "musicinfo")
            .addQueryParameter("audioformat", "mp32")
            .addQueryParameter("audiodlformat", "mp32")
            .addQueryParameter("limit", "20").build()
        return tracks(url).map { track ->
            SourceResult(
                recording = Recording(
                    title = track.text("name"), artist = track.text("artist_name"), album = track.text("album_name"),
                    year = track.text("releasedate").take(4), language = languageName(track.optJSONObject("musicinfo")?.text("lang").orEmpty()),
                    durationMs = track.optLong("duration") * 1000
                ),
                provider = JAMENDO,
                resource = track.text("id").takeIf { track.optBoolean("audiodownload_allowed") && httpsUrl(track.text("audiodownload")) != null }.orEmpty(),
                preview = track.text("audio"),
                external = track.text("shareurl"),
                quality = "MP3",
                artwork = track.text("image")
            )
        }.filter { it.recording.title.isNotBlank() }
    }

    suspend fun download(id: String, format: String = "mp32"): Request {
        val url = base("tracks").addQueryParameter("id", id).addQueryParameter("audiodlformat", format).build()
        val track = tracks(url).singleOrNull()
        val audio = track?.takeIf { it.optBoolean("audiodownload_allowed") }?.text("audiodownload")?.let(::httpsUrl)
            ?: throw ServiceError("The artist has not made this track downloadable.")
        return Request.Builder().url(audio).build()
    }

    private suspend fun tracks(url: HttpUrl): List<org.json.JSONObject> {
        val json = http.json(Request.Builder().url(url).build())
        if (json.optJSONObject("headers")?.text("status") != "success") throw ServiceError("Jamendo rejected the request. Check the client ID.")
        return json.objects("results")
    }

    private fun base(method: String) = HttpUrl.Builder().scheme("https").host("api.jamendo.com")
        .addPathSegment("v3.0").addPathSegment(method).addQueryParameter("client_id", clientId)
        .addQueryParameter("format", "json")
}

class SubsonicSource(private val http: Http, private val prefs: Preferences) : MusicSource {
    override val name = SERVER

    override suspend fun search(query: String): List<SourceResult> {
        val url = base("search3")
            .addQueryParameter("query", query)
            .addQueryParameter("artistCount", "0")
            .addQueryParameter("albumCount", "0")
            .addQueryParameter("songCount", "25")
            .build()
        val root = http.json(Request.Builder().url(url).build()).optJSONObject("subsonic-response")
        if (root?.text("status") != "ok") throw ServiceError("The server rejected the request. Check the URL and credentials.")
        return root.optJSONObject("searchResult3")?.objects("song").orEmpty().map { song ->
            SourceResult(
                recording = Recording(
                    title = song.text("title"), artist = song.text("artist"), album = song.text("album"),
                    year = song.text("year"), durationMs = song.optLong("duration") * 1000,
                    mbid = song.text("musicBrainzId"), isrc = song.optJSONArray("isrc")?.optString(0).orEmpty()
                ),
                provider = SERVER,
                resource = song.text("id"),
                quality = song.text("suffix").uppercase().ifBlank { "Original file" }
            )
        }.filter { it.recording.title.isNotBlank() }
    }

    fun download(id: String): Request = Request.Builder()
        .url(base("download").addQueryParameter("id", id).build()).build()

    private fun base(endpoint: String): HttpUrl.Builder {
        val url = httpsUrl(prefs.server)?.takeIf { it.query == null && it.fragment == null }
            ?: throw ServiceError("Enter the HTTPS base URL of your personal server.")
        if (prefs.serverUser.isBlank() || prefs.serverPassword.isBlank()) throw ServiceError("Set a server username and password.")
        val salt = UUID.randomUUID().toString().replace("-", "").take(16)
        val token = MessageDigest.getInstance("MD5").digest((prefs.serverPassword + salt).toByteArray())
            .joinToString("") { "%02x".format(it) }
        val builder = url.newBuilder()
        if (url.pathSegments.last().isEmpty()) builder.removePathSegment(url.pathSegments.lastIndex)
        return builder.addPathSegment("rest").addPathSegment("$endpoint.view")
            .addQueryParameter("u", prefs.serverUser).addQueryParameter("t", token)
            .addQueryParameter("s", salt).addQueryParameter("v", "1.16.1")
            .addQueryParameter("c", "Undertone").addQueryParameter("f", "json")
    }
}
