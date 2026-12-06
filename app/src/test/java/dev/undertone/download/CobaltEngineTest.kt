package dev.undertone.download

import dev.undertone.network.ServiceError
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CobaltEngineTest {
    private val base = "https://media.example/".toHttpUrl()

    @Test fun resolvesTunnelAndRedirectWithSafeFilename() {
        val tunnel = parseCobaltMedia(JSONObject("""{"status":"tunnel","url":"/tunnel?id=abc","filename":"Artist/song.mp3"}"""), base)
        assertEquals("https://media.example/tunnel?id=abc", tunnel.url.toString())
        assertEquals("song.mp3", tunnel.filename)

        val redirect = parseCobaltMedia(JSONObject("""{"status":"redirect","url":"https://cdn.example/audio.m4a","filename":"song.m4a"}"""), base)
        assertEquals("cdn.example", redirect.url.host)
        assertEquals("song.m4a", redirect.filename)
    }

    @Test fun rejectsInsecureUrlsAndUnsupportedProcessingModes() {
        val insecure = runCatching {
            parseCobaltMedia(JSONObject("""{"status":"tunnel","url":"http://cdn.example/song.mp3","filename":"song.mp3"}"""), base)
        }.exceptionOrNull()
        assertTrue(insecure is ServiceError)

        val picker = runCatching { parseCobaltMedia(JSONObject("""{"status":"picker"}"""), base) }.exceptionOrNull()
        assertTrue(picker is ServiceError)
        assertTrue(picker?.message.orEmpty().contains("multiple media"))

        val localProcessing = runCatching { parseCobaltMedia(JSONObject("""{"status":"local-processing"}"""), base) }.exceptionOrNull()
        assertTrue(localProcessing is ServiceError)
        assertTrue(localProcessing?.message.orEmpty().contains("local media processing"))
    }

    @Test fun classifiesStructuredApiErrors() {
        val error = runCatching {
            parseCobaltMedia(JSONObject("""{"status":"error","error":{"code":"api.rate_limited"}}"""), base)
        }.exceptionOrNull()
        assertEquals("The configured media instance is rate-limiting requests. Try again later.", error?.message)
    }
}
