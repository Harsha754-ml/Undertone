package dev.undertone.transfer

import dev.undertone.data.Track
import org.junit.Assert.*
import org.junit.Test

class PlaylistImportTest {
    @Test fun parsesCsvQuotingAndKeepsOrder() {
        val text = "Playlist Name,Track Name,Artist Name(s),Album Name,Duration (ms)\r\n" +
            "\"Evening, Mix\",\"Song \"\"One\"\"\",Singer,Album,120000\r\n" +
            "\"Evening, Mix\",\"Second\nLine\",Other,,90000"
        val document = PlaylistFiles.parse("songs.csv", text)
        assertEquals("Evening, Mix", document.name)
        assertEquals(listOf("Song \"One\"", "Second\nLine"), document.songs.map { it.title })
        assertEquals("Singer", document.songs.first().artist)
        assertEquals(120000L, document.songs.first().durationMs)
    }

    @Test fun supportsJsonAndExtendedM3u() {
        val json = PlaylistFiles.parse("tracks.json", """{"name":"Night","tracks":[{"title":"One","artist":"Band"}]}""")
        assertEquals("Night", json.name)
        assertEquals(PlaylistSong("One", "Band"), json.songs.single())
        val m3u = PlaylistFiles.parse("mix.m3u8", "#EXTM3U\n#PLAYLIST:Evening\n#EXTINF:150,Artist - Title\n/Audio/demo.mp3\nfolder/Unlabeled.flac")
        assertEquals("Evening", m3u.name)
        assertEquals(listOf(PlaylistSong("Title", "Artist", durationMs = 150_000), PlaylistSong("Unlabeled")), m3u.songs)
    }

    @Test fun readsMusicPlaylistsFromSpotifyExport() {
        val data = """
            {"playlists":[
              {"name":"First","items":[{"track":{"trackName":"One","artistName":"Band","albumName":"Album"}},{"track":null}]},
              {"name":"Second","items":[{"track":{"trackName":"Two","artistName":"Band"}}]}
            ]}
        """.trimIndent()
        val playlists = PlaylistFiles.read("Playlist1.json", data)
        assertEquals(listOf("First", "Second"), playlists.map { it.name })
        assertEquals(PlaylistSong("One", "Band", "Album"), playlists.first().songs.single())
    }

    @Test fun rejectsMalformedCsvAndGroupsAnExportByPlaylist() {
        assertThrows(IllegalArgumentException::class.java) { PlaylistFiles.parse("bad.csv", "title,artist\n\"unfinished") }
        val playlists = PlaylistFiles.read("export.csv", "Playlist name,Track name,Artist name\nOne,A,Artist\nTwo,B,Band\nOne,C,Band")
        assertEquals(listOf("One", "Two"), playlists.map { it.name })
        assertEquals(listOf("A", "C"), playlists.first().songs.map { it.title })
    }

    @Test fun readsLikedTracksAndTextExports() {
        val liked = PlaylistFiles.parse("YourLibrary.json", """{"tracks":[{"track":"One","artist":"Band","album":"Live"}]}""")
        assertEquals(PlaylistSong("One", "Band", "Live"), liked.songs.single())
        val text = PlaylistFiles.parse("Favorites.txt", "Band - One\nOnly title")
        assertEquals(listOf(PlaylistSong("One", "Band"), PlaylistSong("Only title")), text.songs)
        val pls = PlaylistFiles.parse("Favorites.pls", "[playlist]\nFile2=b.mp3\nFile1=a.mp3\nTitle1=Band - One\nLength1=120")
        assertEquals(listOf(PlaylistSong("One", "Band", durationMs = 120_000), PlaylistSong("b")), pls.songs)
    }

    @Test fun requiresReviewForTitleOnlyAndSharedTitles() {
        val matcher = PlaylistMatcher(listOf(track("one", "Artist"), track("two", "Cover artist")))
        assertEquals(MatchConfidence.Review, matcher.match(PlaylistSong("Title")).confidence)
        assertEquals("one", matcher.match(PlaylistSong("title", "artist")).track?.id)
        assertNull(matcher.match(PlaylistSong("Title", "Artist", durationMs = 170_000)).track)
        assertNull(matcher.match(PlaylistSong("Missing")).track)
    }

    @Test fun usesIsrcAndRejectsConflictingKnownIds() {
        val matcher = PlaylistMatcher(listOf(track("one", "Artist", "isrc:INABC1234567")))
        assertEquals(MatchConfidence.Identifier, matcher.match(PlaylistSong("Translated title", isrc = "IN-ABC-12-34567")).confidence)
        assertEquals(MatchConfidence.Missing, matcher.match(PlaylistSong("Title", "Artist", isrc = "INABC1234568")).confidence)
    }

    private fun track(id: String, artist: String, recordingId: String = "") = Track(
        id = id, uri = "content://audio/$id", title = "Title", artist = artist, album = "Album",
        composer = "", genre = "", year = "", durationMs = 120_000, size = 0, bitrate = 0,
        format = "wav", artwork = "", sha256 = null, recordingId = recordingId
    )
}
