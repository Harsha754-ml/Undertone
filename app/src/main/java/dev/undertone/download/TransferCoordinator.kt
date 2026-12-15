package dev.undertone.download

import dev.undertone.data.MAX_AUDIO_BYTES
import dev.undertone.network.httpsUrl
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.net.ProtocolException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl
import okhttp3.Request

internal class TransferFailure(
    message: String, val retry: Boolean = false, val status: Int? = null
) : IOException(message)

internal data class TransferProgress(val bytes: Long, val total: Long, val bytesPerSecond: Long, val engine: String)

internal class DownloadStage(directory: File, name: String) {
    val file = File(directory, "$name.part")
    private val index = File(directory, "$name.resume")
    private val replacement = File(directory, "$name.resume.tmp")

    fun read(): Checkpoint? = runCatching {
        val values = index.readLines()
        Checkpoint(values[0], values[1], values[2].toLong()).takeIf { file.length() in 1 until it.size }
    }.getOrNull()

    fun checkpoint(value: Checkpoint?) {
        if (value == null) {
            index.delete()
            return
        }
        replacement.writeText("${value.urlHash}\n${value.etag}\n${value.size}\n")
        try {
            java.nio.file.Files.move(replacement.toPath(), index.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } catch (_: IOException) {
            index.delete()
            replacement.delete()
        }
    }

    fun clear() {
        file.delete()
        File(file.parentFile, "${file.name}.part").delete()
        File(file.parentFile, "${file.name}.ytdl").delete()
        File(file.parentFile, "${file.name}.progress").delete()
        File(file.parentFile, "${file.name}.progress.tmp").delete()
        File(file.parentFile, "${file.name}.extractor-cancel").delete()
        index.delete()
        replacement.delete()
    }

    data class Checkpoint(val urlHash: String, val etag: String, val size: Long)
}

internal class TransferCoordinator(
    private val primary: TransferEngine,
    private val fallback: TransferEngine,
    private val onFallback: (String, String) -> Unit = { _, _ -> },
    private val availableSpace: (File) -> Long = { it.usableSpace }
) {
    suspend fun download(
        source: Request,
        authenticated: Boolean,
        stage: DownloadStage,
        onProgress: suspend (TransferProgress) -> Unit = {},
        allowResolvedMedia: Boolean = false
    ) {
        try {
            transfer(primary, source, authenticated, stage, onProgress, allowResolvedMedia)
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            if (authenticated || !e.isTransientTransport()) throw e
            onFallback(fallback.label, e.javaClass.simpleName)
            transfer(fallback, source, authenticated = false, stage, onProgress, allowResolvedMedia)
        }
    }

    private suspend fun transfer(
        engine: TransferEngine,
        source: Request,
        authenticated: Boolean,
        stage: DownloadStage,
        onProgress: suspend (TransferProgress) -> Unit,
        allowResolvedMedia: Boolean
    ) {
        var url = source.url
        var clean = authenticated
        repeat(7) {
            currentCoroutineContext().ensureActive()
            val mediaLink = parseDownloadLink(url.toString())
            if (httpsUrl(url.toString()) == null ||
                (mediaLink !is DownloadLink.Direct && !(allowResolvedMedia && mediaLink is DownloadLink.External))) {
                throw TransferFailure("Use an HTTPS link to an authorized audio file.")
            }
            val urlHash = hashUrl(url)
            // A strong validator applies to one resource. A changed signed URL gets a clean transfer.
            val checkpoint = if (clean) null else stage.read()?.takeIf { it.urlHash == urlHash }
            val offset = if (checkpoint != null) stage.file.length() else 0
            val requestBuilder = source.newBuilder().url(url).header("Accept-Encoding", "identity")
                .header("User-Agent", "Undertone Android music player")
                .apply {
                    if (checkpoint != null) {
                        header("Range", "bytes=$offset-")
                        header("If-Range", checkpoint.etag)
                    }
                }
            if (url.host != source.url.host) requestBuilder.removeHeader("Authorization")
            val request = requestBuilder.build()
            val next = engine.receive(request) { response ->
                when {
                    response.status in redirectStatuses -> {
                        if (authenticated) throw TransferFailure("The personal server redirected the request. Check its HTTPS URL.")
                        val target = response.header("Location")?.let(url::resolve)?.takeIf { httpsUrl(it.toString()) != null }
                            ?: throw TransferFailure("The download redirected to an unsupported address.")
                        target
                    }
                    response.status == 416 && checkpoint != null -> {
                        stage.clear()
                        clean = true
                        url
                    }
                    else -> {
                        statusFailure(response.status, checkpoint != null)?.let { throw it }
                        val segment = segment(response, checkpoint, offset)
                        if (segment == null) {
                            stage.clear()
                            clean = true
                            url
                        } else {
                            save(engine.label, response, segment, urlHash, stage, onProgress)
                            null
                        }
                    }
                }
            }
            if (next == null) return
            url = next
        }
        throw TransferFailure("This source returned too many redirects or invalid byte ranges.")
    }

    private fun segment(response: TransferResponse, checkpoint: DownloadStage.Checkpoint?, offset: Long): Segment? {
        val tag = strongTag(response.header("ETag"))
        val encoding = response.header("Content-Encoding")
        if (encoding != null && !encoding.equals("identity", true)) {
            throw TransferFailure("The server returned an unsupported transfer encoding.")
        }
        val type = response.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase()
        if (type?.startsWith("text/") == true || type in rejectedMimeTypes) {
            throw TransferFailure("This link returns a web page or playlist. Use a direct link to an audio file.")
        }
        if (response.status == 200) return Segment(0, response.length, tag)
        if (checkpoint == null) throw TransferFailure("The server sent unsolicited partial audio.")
        val range = contentRange.matchEntire(response.header("Content-Range").orEmpty())?.destructured
            ?: return null
        val (startValue, endValue, totalValue) = range
        val start = startValue.toLongOrNull()
        val end = endValue.toLongOrNull()
        val total = totalValue.toLongOrNull()
        if (start != offset || total == null || total != checkpoint.size || end != total - 1 ||
            tag != checkpoint.etag || (response.length >= 0 && response.length != total - offset)) return null
        return Segment(offset, total, tag)
    }

    private suspend fun save(
        engine: String, response: TransferResponse, segment: Segment, urlHash: String, stage: DownloadStage,
        onProgress: suspend (TransferProgress) -> Unit
    ) {
        val (offset, total, tag) = segment
        if (total > MAX_AUDIO_BYTES) throw TransferFailure("This audio exceeds the 512 MB limit.")
        if (total == 0L) throw TransferFailure("The audio response is empty.")
        val progressTotal = total.takeIf { it > 0 }
            ?: response.header("Estimated-Content-Length")?.toLongOrNull()?.takeIf { it > 0 }
        val required = if (total > 0) (total - offset) + total else 0
        if (required > 0 && availableSpace(requireNotNull(stage.file.parentFile)) in 0 until required) {
            throw TransferFailure("Free up storage for the transfer and its saved audio copy.")
        }
        val input = response.body() ?: throw TransferFailure("The audio response is empty.")
        input.use {
            java.io.FileOutputStream(stage.file, offset > 0).use { output ->
                stage.checkpoint(tag?.takeIf { total > 0 }?.let { DownloadStage.Checkpoint(urlHash, it, total) })
                val buffer = ByteArray(64 * 1024)
                var bytes = offset
                var markedBytes = offset
                var markedTime = System.nanoTime()
                onProgress(TransferProgress(bytes, progressTotal ?: -1, 0, engine))
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = it.read(buffer)
                    if (count < 0) break
                    bytes += count
                    if (bytes > MAX_AUDIO_BYTES) throw TransferFailure("This audio exceeds the 512 MB limit.")
                    if (total >= 0 && bytes > total) throw TransferFailure("The server sent more data than declared.")
                    output.write(buffer, 0, count)
                    val time = System.nanoTime()
                    if (time - markedTime >= 500_000_000) {
                        val speed = (bytes - markedBytes) * 1_000_000_000L / (time - markedTime)
                        onProgress(TransferProgress(bytes, progressTotal ?: -1, speed, engine))
                        markedBytes = bytes
                        markedTime = time
                    }
                }
                if (bytes == 0L) throw TransferFailure("The audio response is empty.")
                if (total >= 0 && bytes != total) throw EOFException("The audio transfer ended early.")
                onProgress(TransferProgress(bytes, progressTotal ?: -1, 0, engine))
            }
        }
    }

    private data class Segment(val offset: Long, val total: Long, val tag: String?)
}

internal fun IOException.isTransientTransport(): Boolean =
    this is SocketException || this is SocketTimeoutException || this is EOFException ||
        this is UnknownHostException || (this is ProtocolException && message == "unexpected end of stream")

private fun statusFailure(status: Int, expectedRange: Boolean): TransferFailure? = when (status) {
    200, 206 -> null
    401, 403 -> TransferFailure("The source denied access. Check permissions or refresh the link.", status = status)
    404, 410 -> TransferFailure("This audio link expired or is unavailable.", status = status)
    408, 429 -> TransferFailure("The source is busy. Undertone will retry shortly.", true, status)
    in 500..599 -> TransferFailure("The source is temporarily unavailable.", true, status)
    416 -> TransferFailure(if (expectedRange) "The saved partial file is incompatible." else "The server rejected the full request.")
    else -> TransferFailure("The server returned HTTP $status.", status = status)
}

private fun strongTag(value: String?): String? = value?.takeIf { it.length in 2..512 && etag.matches(it) }
private val etag = Regex("\"[!#-~]*\"")
private val contentRange = Regex("bytes (\\d+)-(\\d+)/(\\d+)")
private val redirectStatuses = setOf(301, 302, 303, 307, 308)
private val rejectedMimeTypes = setOf("application/json", "application/xml", "application/vnd.apple.mpegurl", "application/x-mpegurl")
private fun hashUrl(url: HttpUrl): String = MessageDigest.getInstance("SHA-256")
    .digest(url.toString().toByteArray()).joinToString("") { "%02x".format(it) }
