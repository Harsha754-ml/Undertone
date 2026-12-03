package dev.undertone.transfer

import org.json.JSONObject

/** The playlist metadata in Spotify's downloadable account data. */
internal object SpotifyExport {
    fun read(root: JSONObject): List<PlaylistDocument>? {
        val playlists = root.optJSONArray("playlists") ?: return null
        return List(playlists.length(), playlists::optJSONObject).mapNotNull { playlist ->
            val entries = playlist?.optJSONArray("items") ?: return@mapNotNull null
            require(entries.length() <= 5_000) { "Split playlists larger than 5,000 entries before importing." }
            val songs = List(entries.length(), entries::optJSONObject).mapNotNull item@{ entry ->
                val track = entry?.optJSONObject("track") ?: return@item null
                fun field(key: String) = track.optString(key, "").takeUnless { it == "null" }.orEmpty().trim().take(250)
                field("trackName").takeIf(String::isNotBlank)?.let {
                    PlaylistSong(it, field("artistName"), field("albumName"))
                }
            }
            if (songs.isEmpty()) null else PlaylistDocument(
                playlist.optString("name", "").trim().take(120).ifBlank { "Spotify playlist" }, songs
            )
        }
    }
}
