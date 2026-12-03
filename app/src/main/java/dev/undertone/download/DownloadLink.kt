package dev.undertone.download

import dev.undertone.network.httpsUrl
import okhttp3.HttpUrl

internal sealed interface DownloadLink {
    data object Empty : DownloadLink
    data object Invalid : DownloadLink
    data class Direct(val url: HttpUrl) : DownloadLink
    data class YouTube(val url: HttpUrl, val video: String?, val playlist: String?, val form: String) : DownloadLink
    data class External(val url: HttpUrl, val platform: String) : DownloadLink
}

internal fun parseDownloadLink(input: String): DownloadLink {
    val text = input.trim()
    if (text.isEmpty()) return DownloadLink.Empty
    val match = webLink.find(text.take(8_000)) ?: return DownloadLink.Invalid
    val value = if (match.value == text) text else match.value.trimEnd('.', ',', ')', ']', '}', '"', '\'')
    if (value.length > 4_096) return DownloadLink.Invalid
    val url = httpsUrl(value)?.newBuilder()?.fragment(null)?.build() ?: return DownloadLink.Invalid
    if (url.host in youtubeHosts || url.host == "youtu.be") return parseYouTube(url)
    val platform = externalHosts.entries.firstOrNull { (suffix, _) -> url.host == suffix || url.host.endsWith(".$suffix") }
    return if (platform != null) DownloadLink.External(url, platform.value) else DownloadLink.Direct(url)
}

private fun parseYouTube(url: HttpUrl): DownloadLink {
    val path = url.pathSegments.dropLastWhile(String::isEmpty)
    val form = when {
        url.host == "youtu.be" && path.size == 1 -> "short-link"
        path == listOf("watch") && url.host != "youtu.be" -> "watch"
        path == listOf("playlist") && url.host != "youtu.be" -> "playlist"
        path.size == 2 && path.first() in setOf("shorts", "live") && url.host != "youtu.be" -> path.first()
        else -> return DownloadLink.Invalid
    }
    val video = when (form) {
        "short-link" -> path.single()
        "watch" -> url.queryParameter("v")
        "playlist" -> null
        else -> path[1]
    }
    val playlist = url.queryParameter("list")
    if (form == "playlist") {
        if (playlist == null || !playlistId.matches(playlist)) return DownloadLink.Invalid
    } else if (video == null || !videoId.matches(video)) return DownloadLink.Invalid
    val validPlaylist = playlist?.takeIf(playlistId::matches)
    val canonical = HttpUrl.Builder().scheme("https")
        .host(if (url.host == "music.youtube.com") "music.youtube.com" else "www.youtube.com")
        .addPathSegment(if (video == null) "playlist" else "watch").apply {
            if (video != null) addQueryParameter("v", video)
            if (validPlaylist != null) addQueryParameter("list", validPlaylist)
            url.queryParameter("index")?.toIntOrNull()?.takeIf { it > 0 && validPlaylist != null }?.let {
                addQueryParameter("index", it.toString())
            }
        }.build()
    return DownloadLink.YouTube(canonical, video, validPlaylist, form)
}

private val webLink = Regex("https?://[^\\s<>]+", RegexOption.IGNORE_CASE)
private val videoId = Regex("[A-Za-z0-9_-]{11}")
private val playlistId = Regex("[A-Za-z0-9_-]{2,100}")
private val youtubeHosts = setOf("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com")
private val externalHosts = mapOf(
    "youtube.com" to "YouTube", "spotify.com" to "Spotify", "music.apple.com" to "Apple Music",
    "googlevideo.com" to "YouTube", "youtube-nocookie.com" to "YouTube",
    "music.amazon.com" to "Amazon Music", "tidal.com" to "TIDAL", "deezer.com" to "Deezer",
    "soundcloud.com" to "SoundCloud", "tunemymusic.com" to "TuneMyMusic"
)
