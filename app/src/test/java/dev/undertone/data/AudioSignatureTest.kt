package dev.undertone.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AudioSignatureTest {
    @Test fun recognizesWebMContainerUsedByOpusAudioStreams() {
        val header = byteArrayOf(0x1a, 0x45, 0xdf.toByte(), 0xa3.toByte(), 0, 0, 0, 0, 0, 0, 0, 0)
        assertEquals("audio/webm", audioContainer(header, header.size))
    }

    @Test fun rejectsNonAudioHtmlAndTruncatedHeaders() {
        val html = "<html>not audio</html>".toByteArray()
        assertNull(audioContainer(html, html.size))
        assertNull(audioContainer(byteArrayOf(0x1a, 0x45), 2))
    }
}
