package dev.undertone.network

import dev.undertone.core.Recording
import org.json.JSONObject

internal fun Recording.encode(): String = JSONObject()
    .put("title", title).put("artist", artist).put("album", album).put("year", year)
    .put("language", language).put("durationMs", durationMs).put("artwork", artwork)
    .put("preview", preview).put("external", external).put("isrc", isrc).put("mbid", mbid)
    .put("evidence", evidence).toString()

internal fun decodeRecording(json: String): Recording = JSONObject(json).run {
    Recording(
        title = text("title"), artist = text("artist"), album = text("album"), year = text("year"),
        language = text("language"), durationMs = optLong("durationMs"), artwork = text("artwork"),
        preview = text("preview"), external = text("external"), isrc = text("isrc"), mbid = text("mbid"),
        evidence = text("evidence")
    )
}
