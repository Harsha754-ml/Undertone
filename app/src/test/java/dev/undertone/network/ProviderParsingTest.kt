package dev.undertone.network

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ProviderParsingTest {
    @Test fun auddReadsIdentifiersAndAvailablePreview() {
        val recording = parseAudD(JSONObject("""
            {"title":"Detected title","artist":"Singer","album":null,"release_date":"2021-05-10",
             "spotify":{"duration_ms":217000,"external_ids":{"isrc":"INABC1234567"},"preview_url":null},
             "musicbrainz":[{"id":"c1dca2cd-194c-36dd-93f8-6a359167e992"}],
             "apple_music":{"previews":[{"url":"https://example.com/preview.m4a"}],
                            "artwork":{"url":"https://example.com/{w}x{h}.{f}"}}}
        """.trimIndent()))
        assertEquals("Detected title", recording.title)
        assertEquals("", recording.album)
        assertEquals("2021", recording.year)
        assertEquals(217000L, recording.durationMs)
        assertEquals("INABC1234567", recording.isrc)
        assertEquals("c1dca2cd-194c-36dd-93f8-6a359167e992", recording.mbid)
        assertEquals("https://example.com/preview.m4a", recording.preview)
        assertEquals("https://example.com/600x600.jpg", recording.artwork)
        assertEquals(recording, decodeRecording(recording.encode()))
    }

    @Test fun musicBrainzRequiresTranslatedVersionAttribute() {
        assertTrue(isTranslation(JSONObject("""{"type":"other version","attributes":["translated"]}""")))
        assertFalse(isTranslation(JSONObject("""{"type":"other version","attributes":["translated","parody"]}""")))
        assertFalse(isTranslation(JSONObject("""{"type":"other version","attributes":[]}""")))
        assertFalse(isTranslation(JSONObject("""{"type":"arrangement","attributes":["translated"]}""")))
    }

    @Test fun audioRequestsRequireHttpsAndRejectUrlUserInfo() {
        assertNotNull(httpsUrl("https://example.com/song.flac"))
        assertNull(httpsUrl("http://example.com/song.flac"))
        assertNull(httpsUrl("https://user:password@example.com/song.flac"))
        assertNull(httpsUrl("file:///storage/song.mp3"))
    }
}
