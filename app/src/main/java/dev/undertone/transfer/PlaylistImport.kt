package dev.undertone.transfer

import dev.undertone.core.normalized
import dev.undertone.data.Track
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

internal data class PlaylistSong(
    val title: String,
    val artist: String = "",
    val album: String = "",
    val isrc: String = "",
    val durationMs: Long = 0
)

internal data class PlaylistDocument(val name: String, val songs: List<PlaylistSong>)

internal enum class MatchConfidence(val label: String) {
    Identifier("Recording ID"), Metadata("Title and artist"), Review("Check this match"), Missing("Unresolved")
}

internal data class PlaylistMatch(
    val song: PlaylistSong,
    val track: Track?,
    val confidence: MatchConfidence,
    val candidates: List<Track> = emptyList()
)

internal object PlaylistFiles {
    const val maxBytes = 2_000_000
    private const val maxSongs = 5_000

    fun parse(filename: String, text: String): PlaylistDocument = read(filename, text).singleOrNull()
        ?: error("Choose a playlist from this export.")

    fun read(filename: String, text: String): List<PlaylistDocument> {
        require(text.length <= maxBytes) { "Choose a playlist file under 2 MB." }
        val name = filename.substringBeforeLast('.').trim().take(120).ifBlank { "Imported playlist" }
        val contents = text.removePrefix("\uFEFF").trimStart()
        if (contents.startsWith("{")) {
            val root = JSONObject(contents)
            SpotifyExport.read(root)?.let { playlists ->
                require(playlists.isNotEmpty()) { "This Spotify export contains no music playlists." }
                return playlists
            }
        }
        val parsed = when (filename.substringAfterLast('.', "").lowercase()) {
            "json" -> json(name, contents)
            "m3u", "m3u8" -> m3u(name, contents)
            "csv" -> csv(name, contents)
            else -> when {
                contents.startsWith("#EXTM3U") -> m3u(name, contents)
                contents.startsWith("{") || contents.startsWith("[") -> json(name, contents)
                else -> error("Choose a CSV, JSON, M3U or M3U8 playlist.")
            }
        }
        require(parsed.songs.isNotEmpty()) { "This file contains no tracks." }
        require(parsed.songs.size <= maxSongs) { "Split this playlist into files of 5,000 tracks or fewer." }
        return listOf(parsed.copy(name = parsed.name.take(120)))
    }

    private fun csv(name: String, text: String): PlaylistDocument {
        val rows = csvRows(text)
        val header = rows.firstOrNull()?.map(::normalized).orEmpty()
        fun index(vararg names: String) = header.indexOfFirst { it in names }
        val title = index("title", "track", "track name", "song", "song name", "name")
        val artist = index("artist", "artists", "artist name", "artist name s", "artist names", "track artists")
        val album = index("album", "album name")
        val playlist = index("playlist", "playlist name")
        val isrc = index("isrc")
        val duration = index("duration ms", "duration milliseconds", "durationms")
        require(title >= 0) { "Add a title column to the CSV header. Artist, album and ISRC are optional." }
        val data = rows.drop(1)
        val names = data.mapNotNull { it.getOrNull(playlist)?.trim()?.takeIf(String::isNotBlank) }.distinct()
        require(names.size <= 1) { "Export one playlist per file, then import each file separately." }
        return PlaylistDocument(names.singleOrNull() ?: name, data.mapNotNull { row ->
            fun cell(column: Int) = row.getOrNull(column).orEmpty().trim().take(250)
            cell(title).takeIf(String::isNotBlank)?.let {
                PlaylistSong(it, cell(artist), cell(album), cell(isrc), cell(duration).toLongOrNull()?.coerceAtLeast(0) ?: 0)
            }
        })
    }

    private fun json(name: String, text: String): PlaylistDocument {
        val root = if (text.startsWith("[")) null else JSONObject(text)
        val entries = if (root == null) JSONArray(text) else root.optJSONArray("tracks")
            ?: throw IllegalArgumentException("JSON needs a tracks array.")
        require(entries.length() <= maxSongs) { "Split this playlist into files of 5,000 tracks or fewer." }
        val songs = List(entries.length(), entries::optJSONObject).mapNotNull { row ->
            row ?: return@mapNotNull null
            fun field(key: String) = if (row.isNull(key)) "" else row.optString(key).trim().take(250)
            val title = field("title").ifBlank { field("name") }
            if (title.isBlank()) null else PlaylistSong(
                title, field("artist"), field("album"), field("isrc"), row.optLong("durationMs").coerceAtLeast(0)
            )
        }
        return PlaylistDocument(root?.optString("name").orEmpty().trim().ifBlank { name }, songs)
    }

    private fun m3u(name: String, text: String): PlaylistDocument {
        var playlist = name
        var previous: PlaylistSong? = null
        val songs = mutableListOf<PlaylistSong>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line.startsWith("#PLAYLIST:", true) -> playlist = line.substringAfter(':').trim().ifBlank { name }
                line.startsWith("#EXTINF:", true) -> {
                    val label = line.substringAfter(',', "").trim()
                    val separator = label.indexOf(" - ")
                    val duration = line.substringAfter(':').substringBefore(',').toLongOrNull()
                        ?.takeIf { it in 1..86_400 }?.times(1_000) ?: 0L
                    previous = if (separator > 0) PlaylistSong(label.substring(separator + 3).take(250),
                        label.substring(0, separator).take(250), durationMs = duration)
                        else label.takeIf(String::isNotBlank)?.let { PlaylistSong(it.take(250)) }
                }
                line.isNotBlank() && !line.startsWith("#") -> {
                    val basename = line.substringBefore('?').substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.')
                    (previous ?: basename.takeIf(String::isNotBlank)?.let { PlaylistSong(it.take(250)) })?.let(songs::add)
                    previous = null
                    require(songs.size <= maxSongs) { "Split this playlist into files of 5,000 tracks or fewer." }
                }
            }
        }
        return PlaylistDocument(playlist, songs)
    }

    // A record can span lines inside a quoted cell. The final record may omit its newline.
    private fun csvRows(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var afterQuote = false
        var index = 0
        fun finishRow() {
            row.add(cell.toString())
            if (row.any(String::isNotBlank)) rows.add(row.toList())
            require(rows.size <= maxSongs + 1) { "Split this playlist into files of 5,000 tracks or fewer." }
            row.clear()
            cell.clear()
            afterQuote = false
        }
        while (index < text.length) {
            val ch = text[index++]
            if (quoted) {
                if (ch != '"') cell.append(ch)
                else if (text.getOrNull(index) == '"') {
                    cell.append('"')
                    index++
                } else {
                    quoted = false
                    afterQuote = true
                }
                continue
            }
            when (ch) {
                ',' -> { row.add(cell.toString()); cell.clear(); afterQuote = false }
                '\r', '\n' -> {
                    if (ch == '\r' && text.getOrNull(index) == '\n') index++
                    finishRow()
                }
                '"' -> {
                    require(cell.isEmpty() && !afterQuote) { "The CSV contains a misplaced quote." }
                    quoted = true
                }
                else -> {
                    require(!afterQuote || ch.isWhitespace()) { "The CSV contains text after a closing quote." }
                    if (!afterQuote) cell.append(ch)
                }
            }
        }
        require(!quoted) { "The CSV has an unterminated quoted field." }
        if (row.isNotEmpty() || cell.isNotEmpty()) finishRow()
        return rows
    }
}

internal class PlaylistMatcher(library: List<Track>) {
    private val titleIndex = library.groupBy { normalized(it.title) }
    private val isrcIndex = library.filter { it.recordingId.startsWith("isrc:") }
        .groupBy { isrc(it.recordingId.substringAfter(':')) }

    fun match(song: PlaylistSong): PlaylistMatch {
        val identifier = isrc(song.isrc)
        val identified = if (identifier.isEmpty()) emptyList() else isrcIndex[identifier].orEmpty()
        identified.firstOrNull()?.let { return PlaylistMatch(song, it, MatchConfidence.Identifier) }
        val title = normalized(song.title)
        val artist = normalized(song.artist)
        val album = normalized(song.album)
        val candidates = titleIndex[title].orEmpty().filter { track ->
            (identifier.isBlank() || !track.recordingId.startsWith("isrc:") || isrc(track.recordingId.substringAfter(':')) == identifier) &&
            (song.durationMs == 0L || track.durationMs == 0L || abs(song.durationMs - track.durationMs) <= 3_000L)
        }
        val sameArtist = candidates.filter { artist.isNotBlank() && normalized(it.artist) == artist }
        val exact = if (album.isBlank()) sameArtist else sameArtist.filter { normalized(it.album) == album }
        exact.singleOrNull()?.let { return PlaylistMatch(song, it, MatchConfidence.Metadata, candidates.take(8)) }
        val review = (sameArtist + candidates).distinctBy(Track::id).take(8)
        return PlaylistMatch(song, null, if (review.isEmpty()) MatchConfidence.Missing else MatchConfidence.Review, review)
    }

    private fun isrc(value: String) = value.replace("-", "").trim().uppercase()
        .takeIf { it.matches(Regex("[A-Z]{2}[A-Z0-9]{3}[0-9]{7}")) }.orEmpty()
}
