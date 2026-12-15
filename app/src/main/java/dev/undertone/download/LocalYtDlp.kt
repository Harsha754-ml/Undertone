package dev.undertone.download

import android.content.Context
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import dev.undertone.core.Recording
import dev.undertone.network.ServiceError
import java.io.File
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class YtDlpInfo(
    val recording: Recording,
    val artwork: String,
    val formats: List<YtDlpFormat>
)

internal data class YtDlpFormat(
    val formatId: String,
    val extension: String,
    val codec: String,
    val bitrateKbps: Int,
    val sizeBytes: Long
) {
    fun displayName(): String = buildList {
        add(extension.uppercase(Locale.ROOT))
        if (codec.isNotBlank()) add(codec.uppercase(Locale.ROOT))
        if (bitrateKbps > 0) add("$bitrateKbps kb/s")
        if (sizeBytes > 0) add(String.format(Locale.ROOT, "%.1f MB", sizeBytes / 1_000_000.0))
    }.joinToString(" · ")
}

internal fun parseYtDlpFormats(values: JSONArray?): List<YtDlpFormat> {
    if (values == null) return emptyList()
    return buildList {
        for (index in 0 until minOf(values.length(), 100)) {
            val item = values.optJSONObject(index) ?: continue
            val id = item.optString("formatId")
            val extension = item.optString("ext").lowercase(Locale.ROOT)
            if (!id.matches(Regex("[A-Za-z0-9._-]{1,64}")) ||
                extension !in setOf("m4a", "mp3", "aac", "flac", "ogg", "opus", "wav", "webm")) continue
            add(YtDlpFormat(id, extension, item.optString("codec").take(24),
                item.optDouble("abr").takeIf { it.isFinite() && it > 0 }?.toInt() ?: 0,
                item.optLong("sizeBytes").coerceAtLeast(0)))
        }
    }.groupBy(YtDlpFormat::formatId)
        .values
        .map { candidates -> candidates.maxWith(compareBy<YtDlpFormat> { it.bitrateKbps }.thenBy { it.sizeBytes }) }
        .sortedWith(compareByDescending<YtDlpFormat> { it.bitrateKbps }.thenByDescending { it.sizeBytes })
}

/** Runs the pinned yt-dlp package inside Undertone's embedded Python runtime. */
internal class LocalYtDlp(context: Context) {
    private val appContext = context.applicationContext

    suspend fun inspect(url: String): YtDlpInfo = withContext(Dispatchers.IO) {
        val result = JSONObject(call("inspect", url))
        if (!result.optBoolean("ok")) throw ServiceError(result.optString("message").ifBlank { GENERIC_ERROR }, result.optBoolean("retry"))
        val title = result.optString("title").take(240).ifBlank { "Untitled video" }
        val artwork = result.optString("artwork").takeIf { it.startsWith("https://") }.orEmpty()
        YtDlpInfo(
            Recording(title = title, artist = result.optString("creator").take(200),
                album = result.optString("album").take(200), year = result.optString("year").take(4),
                durationMs = result.optLong("durationMs").coerceAtLeast(0), artwork = artwork),
            artwork,
            parseYtDlpFormats(result.optJSONArray("formats"))
        ).also { if (it.formats.isEmpty()) throw ServiceError("No supported audio-only format is available for this video.") }
    }

    suspend fun download(
        url: String,
        destination: File,
        cancelFile: File,
        formatId: String,
        report: suspend (bytes: Long, total: Long, speed: Long) -> Unit
    ) = withContext(Dispatchers.IO) {
        val progressFile = File(destination.parentFile, "${destination.name}.progress")
        val extractorCancelFile = File(destination.parentFile, "${destination.name}.extractor-cancel")
        progressFile.delete()
        extractorCancelFile.delete()
        // Keep the Python call alive long enough for its progress hook to observe cancellation.
        val extraction = CoroutineScope(SupervisorJob() + Dispatchers.IO).async {
            JSONObject(call("download", url, destination.absolutePath, progressFile.absolutePath, extractorCancelFile.absolutePath, formatId))
        }
        try {
            while (!extraction.isCompleted) {
                currentCoroutineContext().ensureActive()
                if (cancelFile.exists()) extractorCancelFile.createNewFile()
                val progress = runCatching { JSONObject(progressFile.readText()) }.getOrNull()
                if (progress != null) {
                    report(progress.optLong("bytes").coerceAtLeast(0), progress.optLong("total").coerceAtLeast(0),
                        progress.optLong("speed").coerceAtLeast(0))
                }
                delay(500)
            }
            val result = extraction.await()
            if (!result.optBoolean("ok")) throw ServiceError(result.optString("message").ifBlank { GENERIC_ERROR }, result.optBoolean("retry"))
            report(destination.length(), destination.length(), 0)
        } catch (cancelled: CancellationException) {
            runCatching { extractorCancelFile.createNewFile() }
            withContext(NonCancellable) { runCatching { extraction.await() } }
            throw cancelled
        } finally {
            if (!extraction.isCompleted) {
                runCatching { extractorCancelFile.createNewFile() }
                withContext(NonCancellable) { runCatching { extraction.await() } }
            }
            progressFile.delete()
            extractorCancelFile.delete()
        }
    }

    private fun call(method: String, vararg args: Any): String {
        try {
            synchronized(Python::class.java) {
                if (!Python.isStarted()) Python.start(AndroidPlatform(appContext))
            }
            return Python.getInstance().getModule("undertone_ytdlp").callAttr(method, *args).toString()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            throw ServiceError(GENERIC_ERROR)
        }
    }

    private companion object { const val GENERIC_ERROR = "yt-dlp could not process this link. Check your connection and try again." }
}
