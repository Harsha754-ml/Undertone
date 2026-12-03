package dev.undertone.network

import android.os.SystemClock
import dev.undertone.core.Discovery
import dev.undertone.core.Recording
import dev.undertone.core.SourceResult
import dev.undertone.core.languageName
import dev.undertone.core.sameRecording
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl
import okhttp3.Request
import org.json.JSONObject

class MusicBrainz(private val http: Http) : MusicSource {
    override val name = CATALOG
    private val requests = Mutex()
    private var previousRequest = 0L

    override suspend fun search(query: String): List<SourceResult> =
        get("recording", query = escape(query), limit = 18).objects("recordings")
            .map(::parseRecording).filter { it.title.isNotBlank() }.map {
                SourceResult(it, CATALOG, external = it.external)
            }

    suspend fun discover(seed: Recording): Discovery {
        val id = resolve(seed) ?: return Discovery(seed, emptyList())
        val lookup = get("recording/$id", include = "work-rels+artist-credits+isrcs+releases")
        val own = parseRecording(lookup)
        var original = seed.copy(mbid = id, durationMs = seed.durationMs.takeIf { it > 0 } ?: own.durationMs)
        val alternatives = mutableListOf<Recording>()
        val works = lookup.objects("relations").mapNotNull { it.optJSONObject("work") }
            .map { it.text("id") }.filter(String::isNotBlank).distinct().take(2)
        for (workId in works) {
            val work = get("work/$workId", include = "work-rels+recording-rels")
            val originalLanguage = language(work)
            if (originalLanguage.isNotBlank()) original = original.copy(language = originalLanguage)
            val linked = work.objects("relations").filter(::isTranslation)
                .mapNotNull { it.optJSONObject("work") }.map { it.text("id") }.filter(String::isNotBlank).distinct().take(6)
            for (translatedId in linked) {
                val translated = get("work/$translatedId", include = "recording-rels")
                val targetLanguage = language(translated)
                if (targetLanguage.isBlank() || targetLanguage == originalLanguage) continue
                val recordings = translated.objects("relations")
                    .filter { relation -> relation.text("type") == "performance" &&
                        relation.optJSONArray("attributes")?.toString()?.let { "instrumental" !in it && "karaoke" !in it } != false }
                    .mapNotNull { it.optJSONObject("recording") }.take(2)
                for (linkedRecording in recordings) {
                    val translatedRecordingId = linkedRecording.text("id")
                    if (translatedRecordingId.isBlank() || translatedRecordingId == id) continue
                    val match = parseRecording(get("recording/$translatedRecordingId", include = "artist-credits+isrcs+releases"))
                    if (match.title.isNotBlank()) alternatives += match.copy(
                        language = targetLanguage, evidence = "MusicBrainz translation relationship"
                    )
                }
            }
        }
        return Discovery(original, alternatives.distinctBy { it.mbid }.sortedBy {
            listOf("Telugu", "Tamil", "Kannada", "Hindi", "Malayalam", "English").indexOf(it.language).let { index -> if (index < 0) 6 else index }
        })
    }

    private suspend fun resolve(seed: Recording): String? {
        if (seed.mbid.isNotBlank()) return seed.mbid
        if (seed.isrc.isNotBlank()) {
            val isrc = seed.isrc.replace("-", "").uppercase()
            if (isrc.matches(Regex("[A-Z0-9]{12}"))) {
                val matches = get("isrc/$isrc", ignoreMissing = true).objects("recordings")
                if (matches.size == 1) return matches.single().text("id").ifBlank { null }
            }
        }
        if (seed.artist.isBlank()) return null
        val query = "recording:\"${escape(seed.title)}\" AND artist:\"${escape(seed.artist)}\""
        return get("recording", query = query, limit = 15).objects("recordings")
            .map(::parseRecording).filter { sameRecording(seed, it) }.singleOrNull()?.mbid?.ifBlank { null }
    }

    private fun parseRecording(json: JSONObject): Recording {
        val identifier = json.text("id")
        val release = json.objects("releases").firstOrNull()
        return Recording(
            title = json.text("title"),
            artist = json.objects("artist-credit").joinToString("") { it.text("name").ifBlank {
                it.optJSONObject("artist")?.text("name").orEmpty()
            } + it.optString("joinphrase") },
            album = release?.text("title").orEmpty(),
            year = json.text("first-release-date").ifBlank { release?.text("date").orEmpty() }.take(4),
            durationMs = json.optLong("length"),
            external = if (identifier.isBlank()) "" else "https://musicbrainz.org/recording/$identifier",
            isrc = json.optJSONArray("isrcs")?.optString(0).orEmpty(),
            mbid = identifier
        )
    }

    private fun language(work: JSONObject): String {
        val languages = work.optJSONArray("languages")
        if (languages != null && languages.length() == 1) return languageName(languages.optString(0))
        if (languages != null && languages.length() > 1) return ""
        return languageName(work.text("language"))
    }

    private suspend fun get(
        path: String, query: String? = null, include: String? = null, limit: Int? = null, ignoreMissing: Boolean = false
    ): JSONObject = requests.withLock {
        val remaining = 1100 - (SystemClock.elapsedRealtime() - previousRequest)
        if (remaining > 0) delay(remaining)
        previousRequest = SystemClock.elapsedRealtime()
        val builder = HttpUrl.Builder().scheme("https").host("musicbrainz.org").addPathSegment("ws").addPathSegment("2")
        path.split('/').forEach { builder.addPathSegment(it) }
        builder.addQueryParameter("fmt", "json")
        if (query != null) builder.addQueryParameter("query", query)
        if (include != null) builder.addQueryParameter("inc", include)
        if (limit != null) builder.addQueryParameter("limit", limit.toString())
        val request = Request.Builder().url(builder.build())
            .header("User-Agent", "Undertone/0.1.0 (dev.undertone; personal Android music library)").build()
        try {
            http.json(request)
        } catch (e: ServiceError) {
            if (ignoreMissing && e.message == "This resource is no longer available.") JSONObject() else throw e
        }
    }

    private fun escape(value: String): String = buildString {
        for (character in value) {
            if (character in "+-!(){}[]^\"~*?:\\/|&") append('\\')
            append(character)
        }
    }

}

internal fun isTranslation(relation: JSONObject): Boolean {
    val attributes = relation.optJSONArray("attributes") ?: return false
    val names = (0 until attributes.length()).map { attributes.optString(it) }
    return relation.text("type") == "other version" && "translated" in names && "parody" !in names
}
