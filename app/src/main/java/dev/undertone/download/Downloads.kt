package dev.undertone.download

import android.content.Context
import androidx.core.content.edit
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkQuery
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dev.undertone.UndertoneApplication
import dev.undertone.core.Recording
import dev.undertone.core.SourceResult
import dev.undertone.data.MAX_AUDIO_BYTES
import dev.undertone.data.copyAudio
import dev.undertone.network.*
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.Request

data class DownloadRow(
    val id: UUID,
    val title: String,
    val source: String,
    val state: WorkInfo.State,
    val progress: Int,
    val message: String,
    val trackId: String
)

class Downloads(private val app: UndertoneApplication) {
    private val manager by lazy { WorkManager.getInstance(app) }
    val rows by lazy {
        manager.getWorkInfosFlow(WorkQuery.Builder.fromTags(listOf(TAG)).build()).map { jobs ->
            jobs.sortedByDescending { job -> job.tags.firstOrNull { it.startsWith("time:") }.orEmpty() }
                .map { job ->
                    DownloadRow(
                        job.id, job.tags.firstOrNull { it.startsWith("title:") }?.removePrefix("title:").orEmpty(),
                        job.tags.firstOrNull { it.startsWith("source:") }?.removePrefix("source:").orEmpty(), job.state,
                        job.progress.getInt("percentage", -1), job.outputData.getString("message").orEmpty(),
                        job.outputData.getString("trackId").orEmpty()
                    )
                }
        }
    }

    fun enqueue(result: SourceResult, recording: Recording = result.recording, format: String = ""): UUID {
        require(result.resource.isNotBlank())
        val prefs = app.settings.state.value
        val origin = if (result.provider == SERVER) serverIdentity(prefs.server, prefs.serverUser) else result.provider
        val unique = digest("$origin\n${result.resource}")
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(
                "source" to result.provider, "resource" to result.resource, "recording" to recording.encode(),
                "origin" to origin, "format" to format
            ))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(if (prefs.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .setRequiresStorageNotLow(true).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .addTag(TAG)
            .addTag("time:${System.currentTimeMillis()}")
            .addTag("title:${recording.title.ifBlank { "Audio file" }.take(140)}")
            .addTag("source:${result.provider}")
            .build()
        manager.enqueueUniqueWork(unique, androidx.work.ExistingWorkPolicy.KEEP, request)
        val retry = app.getSharedPreferences("downloads", Context.MODE_PRIVATE)
        // Download data contains resource references, never provider passwords or tokens.
        retry.edit {
            putString(request.id.toString(), org.json.JSONObject()
                .put("source", result.provider).put("resource", result.resource)
                .put("recording", recording.encode()).put("origin", origin).put("format", format).toString())
        }
        return request.id
    }

    fun direct(link: String, title: String = "") {
        val url = httpsUrl(link) ?: throw ServiceError("Use an HTTPS URL to an audio file you are allowed to download.")
        val name = title.ifBlank { url.pathSegments.lastOrNull()?.substringBeforeLast('.').orEmpty() }.ifBlank { "Audio file" }
        enqueue(SourceResult(Recording(name), DIRECT, url.toString()))
    }

    fun cancel(id: UUID) { manager.cancelWorkById(id) }

    fun retry(id: UUID) {
        val raw = app.getSharedPreferences("downloads", Context.MODE_PRIVATE).getString(id.toString(), null)
            ?: throw ServiceError("The original download is no longer available.")
        val value = org.json.JSONObject(raw)
        val source = value.text("source")
        val prefs = app.settings.state.value
        if (source == SERVER && value.text("origin") != serverIdentity(prefs.server, prefs.serverUser)) {
            throw ServiceError("Restore the original server settings before retrying.")
        }
        val recording = decodeRecording(value.getString("recording"))
        enqueue(SourceResult(recording, source, value.text("resource")), recording, value.text("format"))
    }

    private companion object { const val TAG = "audio-download" }
}

class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext as UndertoneApplication
        val prefs = app.settings.state.value
        val source = inputData.getString("source").orEmpty()
        val resource = inputData.getString("resource").orEmpty()
        val recording = inputData.getString("recording")?.let(::decodeRecording) ?: Recording("")
        try {
            val request = when (source) {
                DIRECT -> Request.Builder().url(httpsUrl(resource) ?: throw ServiceError("The download link is invalid.")).build()
                JAMENDO -> {
                    if (prefs.jamendo.isBlank()) throw ServiceError("Set the Jamendo client ID before downloading.")
                    JamendoSource(app.http, prefs.jamendo).download(resource, inputData.getString("format").orEmpty().ifBlank { "mp32" })
                }
                SERVER -> {
                    if (inputData.getString("origin") != serverIdentity(prefs.server, prefs.serverUser)) {
                        throw ServiceError("The original server settings have changed. Restore them or search again.")
                    }
                    SubsonicSource(app.http, prefs).download(resource)
                }
                else -> throw ServiceError("This source does not offer downloads.")
            }
            val file = app.library.temporaryAudio()
            try {
                val response = app.http.open(request, source == SERVER)
                response.use {
                    it.requireSuccess()
                    if (it.code == 206) throw ServiceError("The server sent an incomplete audio response.")
                    val body = it.body ?: throw ServiceError("The server sent an empty file.")
                    val expected = body.contentLength()
                    if (expected > MAX_AUDIO_BYTES) throw ServiceError("The file exceeds the 512 MB track limit.")
                    val received = body.byteStream().use { input ->
                        copyAudio(input, file) { bytes ->
                            val percentage = if (expected > 0) (bytes * 100 / expected).toInt().coerceIn(0, 99) else -1
                            setProgress(workDataOf("percentage" to percentage))
                        }
                    }
                    if (expected >= 0 && received != expected) throw ServiceError("The download ended early.", true)
                }
                val track = app.library.save(file, recording, recording.title, shared = true, folderStyle = prefs.folderStyle)
                Result.success(workDataOf("trackId" to track.id, "message" to "Saved to your library"))
            } finally {
                file.delete()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ServiceError) {
            if (e.retry && runAttemptCount < 3) Result.retry() else failure(e.message.orEmpty())
        } catch (e: Exception) {
            val storageFull = generateSequence<Throwable>(e) { it.cause }.any {
                (it as? android.system.ErrnoException)?.errno == android.system.OsConstants.ENOSPC ||
                    it.message?.contains("No space left", ignoreCase = true) == true
            }
            when {
                storageFull -> failure("Free up storage and retry the download.")
                e is UnknownHostException || e is SocketTimeoutException || e is IOException ->
                    if (runAttemptCount < 3) Result.retry() else failure("The transfer could not finish. Check the connection and retry.")
                else -> failure("This audio could not be saved. Check the file and available storage.")
            }
        }
    }

    private fun failure(message: String) = Result.failure(workDataOf("message" to message))
}

private fun serverIdentity(url: String, username: String) = digest("$url\n$username")
private fun digest(value: String) = MessageDigest.getInstance("SHA-256")
    .digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
