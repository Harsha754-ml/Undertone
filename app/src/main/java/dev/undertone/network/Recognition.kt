package dev.undertone.network

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import dev.undertone.core.Recording
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

interface RecognitionProvider {
    suspend fun recognize(sample: ByteArray): Recording?
}

class AudD(private val http: Http, private val token: String) : RecognitionProvider {
    override suspend fun recognize(sample: ByteArray): Recording? {
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("api_token", token)
            .addFormDataPart("return", "apple_music,spotify,deezer,musicbrainz")
            .addFormDataPart("market", "in")
            .addFormDataPart("file", "sample.wav", sample.toRequestBody("audio/wav".toMediaType()))
            .build()
        val response = http.json(Request.Builder().url("https://api.audd.io/").post(form).build())
        if (response.text("status") != "success") {
            val message = when (response.optJSONObject("error")?.optInt("error_code")) {
                900 -> "AudD rejected the token. Check its value in Settings."
                901 -> "AudD requires a valid API token. Check Settings and the AudD dashboard."
                else -> "AudD could not process this sample. Try again with a clearer recording."
            }
            throw ServiceError(message)
        }
        return response.optJSONObject("result")?.let(::parseAudD)
    }
}

internal fun parseAudD(result: JSONObject): Recording {
    val spotify = result.optJSONObject("spotify") ?: JSONObject()
    val apple = result.optJSONObject("apple_music") ?: JSONObject()
    val deezer = result.optJSONObject("deezer") ?: JSONObject()
    val album = spotify.optJSONObject("album") ?: JSONObject()
    val art = album.objects("images").firstOrNull()?.text("url").orEmpty()
    val deezerArt = deezer.optJSONObject("album")?.text("cover_big").orEmpty()
    val brainzId = result.objects("musicbrainz").map { it.text("id") }.distinct().singleOrNull()
        ?.takeIf { it.matches(Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")) }
        .orEmpty()
    val applePreview = apple.objects("previews").firstOrNull()?.text("url").orEmpty()
    val appleArt = apple.optJSONObject("artwork")?.text("url").orEmpty()
        .replace("{w}", "600").replace("{h}", "600").replace("{f}", "jpg")
    return Recording(
        title = result.text("title"),
        artist = result.text("artist"),
        album = result.text("album"),
        year = result.text("release_date").take(4),
        durationMs = spotify.optLong("duration_ms").takeIf { it > 0 } ?: apple.optLong("durationInMillis")
            .takeIf { it > 0 } ?: deezer.optLong("duration") * 1000,
        artwork = art.ifBlank { appleArt }.ifBlank { deezerArt },
        preview = applePreview.ifBlank { spotify.text("preview_url") }.ifBlank { deezer.text("preview") },
        external = result.text("song_link"),
        isrc = spotify.optJSONObject("external_ids")?.text("isrc").orEmpty()
            .ifBlank { apple.text("isrc") }.ifBlank { deezer.text("isrc") },
        mbid = brainzId
    )
}

class Microphone {
    @SuppressLint("MissingPermission")
    suspend fun sample(onLevel: (Float) -> Unit): ByteArray = withContext(Dispatchers.IO) {
        val rate = 16_000
        val channel = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minimum = AudioRecord.getMinBufferSize(rate, channel, encoding)
        if (minimum <= 0) throw ServiceError("The microphone does not support the required audio format.")
        val recorder = AudioRecord(MediaRecorder.AudioSource.MIC, rate, channel, encoding, maxOf(minimum, 4096))
        try {
            if (recorder.state != AudioRecord.STATE_INITIALIZED) throw ServiceError("The microphone is unavailable.")
            recorder.startRecording()
            val length = rate * 8
            val block = ShortArray(640)
            val wav = ByteBuffer.allocate(44 + length * 2).order(ByteOrder.LITTLE_ENDIAN)
            wav.put("RIFF".toByteArray()).putInt(36 + length * 2).put("WAVEfmt ".toByteArray())
                .putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2)
                .putShort(2).putShort(16).put("data".toByteArray()).putInt(length * 2)
            var position = 0
            while (position < length) {
                currentCoroutineContext().ensureActive()
                val count = recorder.read(block, 0, minOf(block.size, length - position))
                if (count <= 0) throw ServiceError("The microphone stopped responding. Try again.")
                var energy = 0.0
                repeat(count) { index ->
                    val value = block[index]
                    wav.putShort(value)
                    energy += value.toDouble() * value / (32768.0 * 32768.0)
                }
                position += count
                onLevel((sqrt(energy / count) * 5).coerceIn(0.0, 1.0).toFloat())
            }
            wav.array()
        } finally {
            try {
                if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop()
            } finally {
                recorder.release()
            }
        }
    }
}
