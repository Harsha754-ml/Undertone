package dev.undertone.download

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class YtDlpFormatTest {
    @Test fun parsesOnlySupportedAudioChoicesAndSortsByAvailableQuality() {
        val formats = parseYtDlpFormats(JSONArray("""
            [
              {"formatId":"140","ext":"m4a","codec":"mp4a.40.2","abr":128.8,"sizeBytes":3000000},
              {"formatId":"251","ext":"webm","codec":"opus","abr":160,"sizeBytes":4000000},
              {"formatId":"251","ext":"webm","codec":"opus","abr":192,"sizeBytes":5000000},
              {"formatId":"video/id","ext":"m4a","codec":"aac","abr":320,"sizeBytes":6000000},
              {"formatId":"137","ext":"mp4","codec":"avc1","abr":0,"sizeBytes":8000000}
            ]
        """))

        assertEquals(listOf("251", "140"), formats.map(YtDlpFormat::formatId))
        assertEquals(192, formats.first().bitrateKbps)
        assertEquals("WEBM · OPUS · 192 kb/s · 5.0 MB", formats.first().displayName())
    }

    @Test fun emptyOrAbsentFormatListHasNoChoices() {
        assertTrue(parseYtDlpFormats(null).isEmpty())
        assertTrue(parseYtDlpFormats(JSONArray("[]")).isEmpty())
    }
}
