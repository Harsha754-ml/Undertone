package dev.undertone.download

import android.content.Context
import android.util.Log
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
import dev.undertone.network.*
import java.io.IOException
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

data class DownloadRow(
    val id: UUID,
    val title: String,
    val source: String,
    val state: WorkInfo.State,
    val progress: Int,
    val message: String,
    val trackId: String,
    val bytes: Long, val total: Long, val speed: Long, val engine: String, val attempts: Int,
    val unmetered: Boolean, val validating: Boolean
)

class Downloads(private val app: UndertoneApplication) {
    private val manager by lazy { WorkManager.getInstance(app) }
    internal val providers by lazy { DownloadProviders(app.http) }
    internal val cobalt by lazy { CobaltEngine(app.http) }
    internal val transfer by lazy {
        TransferCoordinator(OkHttpTransfer(app.http.client), PlatformHttpsTransfer(), onFallback = { engine, reason ->
            Log.d("UndertoneDownload", "fallback=$engine category=$reason")
        })
    }
    private val slots = Semaphore(2)
    internal suspend fun <T> runSlot(block: suspend () -> T): T = slots.withPermit { block() }

    val rows by lazy {
        manager.getWorkInfosFlow(WorkQuery.Builder.fromTags(listOf(TAG)).build()).map { jobs ->
            jobs.sortedByDescending { job -> job.tags.firstOrNull { it.startsWith("time:") }.orEmpty() }
                .map { job ->
                    DownloadRow(
                        job.id, job.tags.firstOrNull { it.startsWith("title:") }?.removePrefix("title:").orEmpty(),
                        job.tags.firstOrNull { it.startsWith("source:") }?.removePrefix("source:").orEmpty(), job.state,
                        job.progress.getInt("percentage", -1), job.outputData.getString("message").orEmpty(),
                        job.outputData.getString("trackId").orEmpty(),
                        job.progress.getLong("bytes", 0), job.progress.getLong("total", -1),
                        job.progress.getLong("speed", 0), job.progress.getString("engine").orEmpty(),
                        job.runAttemptCount, job.constraints.requiredNetworkType == NetworkType.UNMETERED,
                        job.progress.getBoolean("validating", false)
                    )
                }
        }
    }

    fun enqueue(result: SourceResult, recording: Recording = result.recording, format: String = ""): UUID {
        require(result.resource.isNotBlank())
        val prefs = app.settings.state.value
        val origin = if (result.provider == SERVER) serverIdentity(prefs.server, prefs.serverUser) else result.provider
        val unique = digest("$origin\n${result.resource}\n$format")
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

    internal fun enqueueCobalt(source: String, media: CobaltMedia): UUID {
        val title = media.filename.substringBeforeLast('.', media.filename).ifBlank { "Imported audio" }
        return enqueue(SourceResult(Recording(title), COBALT, source), Recording(title))
    }

    internal fun enqueueYtDlp(source: String, info: YtDlpInfo, formatId: String): UUID {
        require(formatId == "best" || formatId in info.formats.map(YtDlpFormat::formatId))
        return enqueue(SourceResult(info.recording, YTDLP, source), info.recording, formatId)
    }

    suspend fun checkCobalt(): String = cobalt.check(app.settings.state.value)

    suspend fun cancel(id: UUID) = withContext(Dispatchers.IO) {
        val directory = stagingDirectory(app)
        if (directory.isDirectory || directory.mkdirs() || directory.isDirectory) {
            runCatching { cancellationMarker(app, id).createNewFile() }
        }
        manager.cancelWorkById(id)
    }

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
        app.downloads.runSlot {
            val directory = stagingDirectory(app)
            val stage = DownloadStage(directory, id.toString())
            val cancelled = cancellationMarker(app, id)
            var retainPartial = false
            try {
                if (cancelled.exists()) return@runSlot failure("Cancelled")
                check(directory.isDirectory || directory.mkdirs() || directory.isDirectory)
                val prefs = app.settings.state.value
                val selection = DownloadSelection(
                    inputData.getString("source").orEmpty(),
                    inputData.getString("resource").orEmpty(),
                    inputData.getString("origin").orEmpty(),
                    inputData.getString("format").orEmpty()
                )
                val recording = inputData.getString("recording")?.let(::decodeRecording) ?: Recording("")
                if (selection.source == YTDLP) {
                    Log.d("UndertoneDownload", "provider=yt-dlp attempt=${runAttemptCount + 1} runtime=local-python")
                    app.localYtDlp.download(selection.resource, stage.file, cancelled, selection.format.ifBlank { "best" }) { bytes, total, speed ->
                        setProgress(workDataOf("percentage" to if (total > 0) (bytes * 100 / total).toInt().coerceIn(0, 99) else -1,
                            "bytes" to bytes, "total" to total, "speed" to speed, "engine" to "yt-dlp"))
                    }
                } else {
                    val provider = app.downloads.providers.resolve(selection.source)
                    Log.d("UndertoneDownload", "provider=${provider.name} attempt=${runAttemptCount + 1} transport=OkHttp")
                    val request = provider.request(selection, prefs)
                    try {
                        app.downloads.transfer.download(request, provider.authenticated, stage, ::report,
                            allowResolvedMedia = provider.trustedResolution)
                    } catch (e: TransferFailure) {
                        if (!provider.refreshesLinks || e.status !in setOf(403, 404, 410)) throw e
                        val refreshed = provider.request(selection, prefs)
                        if (refreshed.url == request.url) throw e
                        app.downloads.transfer.download(refreshed, provider.authenticated, stage, ::report,
                            allowResolvedMedia = provider.trustedResolution)
                    }
                }
                if (cancelled.exists()) return@runSlot failure("Cancelled")
                setProgress(workDataOf("percentage" to 99, "validating" to true))
                val expected = when {
                    selection.source != JAMENDO -> ""
                    selection.format == "flac" -> "flac"
                    else -> "mp3"
                }
                val saved = app.library.save(stage.file, recording, recording.title, shared = true,
                    folderStyle = prefs.folderStyle, expectedFormat = expected)
                Log.d("UndertoneDownload", "result=verified reused=${saved.reused}")
                Result.success(workDataOf("trackId" to saved.track.id, "message" to
                    if (saved.reused) "Identical audio is already in your library" else "Saved to your library"))
            } catch (e: CancellationException) {
                retainPartial = !cancelled.exists()
                throw e
            } catch (e: Exception) {
                if (!currentCoroutineContext().isActive) {
                    retainPartial = !cancelled.exists()
                    currentCoroutineContext().ensureActive()
                }
                val lowStorage = generateSequence<Throwable>(e) { it.cause }.any {
                    (it as? android.system.ErrnoException)?.errno == android.system.OsConstants.ENOSPC ||
                        it.message?.contains("No space left", ignoreCase = true) == true
                }
                val retry = !lowStorage && when (e) {
                    is TransferFailure -> e.retry
                    is ServiceError -> e.retry
                    is IOException -> e.isTransientTransport()
                    else -> false
                }
                Log.d("UndertoneDownload", "result=failed category=${e.javaClass.simpleName} retry=$retry storageLow=$lowStorage")
                if (retry && runAttemptCount < 3 && !cancelled.exists()) {
                    retainPartial = true
                    Result.retry()
                } else failure(when {
                    lowStorage -> "Free up storage and retry the download."
                    e is ServiceError || e is TransferFailure -> e.message.orEmpty()
                    retry -> "The transfer could not finish. Check the connection and retry."
                    else -> "The audio failed verification or could not be saved. Check the source file and storage."
                })
            } finally {
                if (!retainPartial || cancelled.exists()) stage.clear()
                cancelled.delete()
            }
        }
    }

    private suspend fun report(value: TransferProgress) {
        val percent = if (value.total > 0) (value.bytes * 100 / value.total).toInt().coerceIn(0, 99) else -1
        setProgress(workDataOf(
            "percentage" to percent, "bytes" to value.bytes, "total" to value.total,
            "speed" to value.bytesPerSecond, "engine" to value.engine
        ))
    }

    private fun failure(message: String) = Result.failure(workDataOf("message" to message))
}

private fun stagingDirectory(context: Context) = File(context.cacheDir, "download-transfers")
private fun cancellationMarker(context: Context, id: UUID) = File(stagingDirectory(context), "$id.cancel")
internal fun serverIdentity(url: String, username: String) = digest("$url\n$username")
private fun digest(value: String) = MessageDigest.getInstance("SHA-256")
    .digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
