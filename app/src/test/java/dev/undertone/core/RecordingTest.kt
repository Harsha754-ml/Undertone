package dev.undertone.core

import org.junit.Assert.*
import org.junit.Test

class RecordingTest {
    private val original = Recording("Song", "Performer", "Soundtrack", durationMs = 240_000)

    @Test fun differentRecordingsCannotMatchByTitleAlone() {
        assertFalse(sameRecording(original, original.copy(artist = "Cover artist")))
        assertFalse(sameRecording(original, original.copy(album = "Live album")))
        assertFalse(sameRecording(original, original.copy(durationMs = 300_000)))
        assertFalse(sameRecording(original, Recording("Song")))
    }

    @Test fun exactIdentifiersAndCorroboratedMetadataMatch() {
        assertTrue(sameRecording(original, original.copy(title = "Song!", durationMs = 241_000)))
        assertTrue(sameRecording(original.copy(isrc = "US-ABC-12-12345"),
            original.copy(isrc = "usabc1212345", album = "Another release")))
        assertFalse(sameRecording(original.copy(mbid = "one"), original.copy(mbid = "two")))
    }

    @Test fun regionalSearchPreservesVowelSigns() {
        assertNotEquals(normalized("కల"), normalized("కాల"))
        assertNotEquals(normalized("கல்"), normalized("கால்"))
        assertEquals(100, searchRank("తెలుగు", "తెలుగు"))
        assertEquals("Telugu", languageName("tel"))
        assertEquals("Kannada", languageName("kn"))
        assertEquals("", languageName("und"))
    }

    @Test fun exactAndPrefixMatchesRankAboveTypos() {
        assertTrue(searchRank("singer", "Singer") > searchRank("sing", "Singer"))
        assertTrue(searchRank("sing", "Singer") > searchRank("simer", "Singer"))
        assertTrue(searchRank("siner", "Singer") > 0)
        assertEquals(0, searchRank("harp", "Singer"))
    }
}
