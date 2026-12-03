package dev.undertone.data

import android.content.ContentValues
import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.net.toUri
import dev.undertone.core.Recording
import dev.undertone.network.ServiceError
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class SavedAudio(val track: Track, val reused: Boolean)

class Library(private val context: Context, val dao: LibraryDao) {
    private val resolver = context.contentResolver
    private val writing = Mutex()

    suspend fun import(uri: Uri, progress: suspend (Int) -> Unit = {}): Track = withContext(Dispatchers.IO) {
        val (name, size) = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
                if (!it.moveToFirst()) null else {
                    val nameIndex = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIndex = it.getColumnIndex(OpenableColumns.SIZE)
                    val name = if (nameIndex >= 0) it.getString(nameIndex).orEmpty() else ""
                    val size = if (sizeIndex >= 0 && !it.isNull(sizeIndex)) it.getLong(sizeIndex) else -1L
                    name to size
                }
            }
        }.getOrNull() ?: ("" to -1L)
        val temporary = temporaryAudio()
        try {
            resolver.openInputStream(uri)?.use { input ->
                copyAudio(input, temporary) { bytes ->
                    if (size > 0) progress((bytes * 100 / size).toInt().coerceIn(0, 99))
                }
            } ?: throw ServiceError("Could not open this audio file.")
            save(temporary, Recording(""), name, shared = false, folderStyle = "").track
        } finally {
            temporary.delete()
        }
    }

    suspend fun scanDevice(): Int = withContext(Dispatchers.IO) {
        val collections = if (Build.VERSION.SDK_INT >= 29) {
            MediaStore.getExternalVolumeNames(context).map(MediaStore.Audio.Media::getContentUri)
        } else listOf(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)
        val projection = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME)
        val found = collections.flatMap { collection ->
            resolver.query(collection, projection, "is_music != 0", null, null)?.use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        add(android.content.ContentUris.withAppendedId(collection, cursor.getLong(0)) to cursor.getString(1).orEmpty())
                    }
                }
            }.orEmpty()
        }
        writing.withLock {
            var added = 0
            for ((uri, name) in found) {
                currentCoroutineContext().ensureActive()
                val id = uri.toString()
                if (dao.track(id) != null) continue
                val track = try {
                    readTrack(id, uri, name, Recording(""), null, 0, resolver.getType(uri).orEmpty())
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    continue
                }
                if (dao.insertTrack(track) != -1L) added++
            }
            added
        }
    }

    fun temporaryAudio(): File = File.createTempFile("audio-", ".part", context.cacheDir)

    suspend fun save(
        file: File, hint: Recording, filename: String, shared: Boolean, folderStyle: String,
        expectedFormat: String = ""
    ): SavedAudio = withContext(Dispatchers.IO) {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        val mime = sniffAudio(file)
        val id = UUID.randomUUID().toString()
        val recordingKey = hint.mbid.takeIf(String::isNotBlank)?.let { "mbid:$it" }
            ?: hint.isrc.takeIf(String::isNotBlank)?.let { "isrc:${it.replace("-", "").uppercase()}" }
        writing.withLock {
            val existing = dao.byHash(hash)
            if (existing != null) {
                if (canOpen(existing.uri.toUri())) {
                    checkSelection(existing.format, existing.durationMs, hint.durationMs, expectedFormat)
                    return@withLock SavedAudio(existing, reused = true)
                }
                dao.deleteTrack(existing.id)
            }
            val metadata = readTrack(id, Uri.fromFile(file), filename, hint, hash, file.length(), mime, expectedFormat)
                .copy(recordingId = recordingKey.orEmpty())
            val targetName = safeComponent(metadata.title, "Track") + "." + metadata.format
            val primary = shared && Build.VERSION.SDK_INT >= 29
            val target = if (primary) createMediaFile(metadata, targetName, folderStyle, mime) else {
                val dir = File(context.filesDir, "music").apply { mkdirs() }
                Uri.fromFile(File(dir, "$id.${metadata.format}"))
            }
            var persisted = false
            try {
                val output = if (primary) resolver.openOutputStream(target, "w") else File(requireNotNull(target.path)).outputStream()
                output?.use { out ->
                    file.inputStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            out.write(buffer, 0, count)
                        }
                    }
                } ?: throw ServiceError("Could not write to music storage.")
                currentCoroutineContext().ensureActive()
                withContext(NonCancellable) {
                    val stored = metadata.copy(uri = target.toString(), id = if (primary) target.toString() else id,
                        folder = if (primary) sharedFolder(metadata, folderStyle) else "")
                    if (primary) {
                        check(resolver.update(target, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null) == 1)
                    }
                    check(dao.insertTrack(stored) != -1L) { "Could not save the library entry." }
                    persisted = true
                    SavedAudio(stored, reused = false)
                }
            } finally {
                if (!persisted) {
                    runCatching { if (primary) resolver.delete(target, null, null) else File(requireNotNull(target.path)).delete() }
                    if (metadata.artwork.startsWith(context.filesDir.absolutePath)) File(metadata.artwork).delete()
                }
            }
        }
    }

    private fun canOpen(uri: Uri): Boolean = runCatching {
        resolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
    }.getOrDefault(false)

    @androidx.annotation.RequiresApi(29)
    private fun createMediaFile(track: Track, name: String, folderStyle: String, mime: String): Uri {
        return resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, name)
            put(MediaStore.Audio.Media.MIME_TYPE, mime)
            put(MediaStore.Audio.Media.RELATIVE_PATH, sharedFolder(track, folderStyle))
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }) ?: throw ServiceError("Android could not create a music file.")
    }

    private fun sharedFolder(track: Track, folderStyle: String): String {
        val root = "${Environment.DIRECTORY_MUSIC}/Undertone/"
        val album = safeComponent(track.movie.ifBlank { track.album }, "Unknown album")
        val language = safeComponent(track.language, "Unknown language")
        return when (folderStyle) {
            "Album" -> "$root$album/"
            "Flat" -> root
            else -> "$root$language/$album/"
        }
    }

    private fun readTrack(
        id: String, uri: Uri, filename: String, hint: Recording, hash: String?, size: Long, mimeHint: String,
        expectedFormat: String = ""
    ): Track {
        val extractor = MediaExtractor()
        val audioFormat = try {
            extractor.setDataSource(context, uri, null)
            val (index, format) = (0 until extractor.trackCount).asSequence().map { it to extractor.getTrackFormat(it) }
                .firstOrNull { (_, format) -> format.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?: throw ServiceError("This file does not contain a supported audio track.")
            if (hash != null) {
                extractor.selectTrack(index)
                if (extractor.sampleTime < 0 || extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED != 0 ||
                    extractor.readSampleData(ByteBuffer.allocate(512 * 1024), 0) <= 0) {
                    throw ServiceError("The audio stream is empty, damaged, or encrypted.")
                }
            }
            format
        } finally {
            extractor.release()
        }
        val metadata = MediaMetadataRetriever()
        try {
            metadata.setDataSource(context, uri)
            fun tag(key: Int) = metadata.extractMetadata(key)?.trim().orEmpty()
            val duration = tag(MediaMetadataRetriever.METADATA_KEY_DURATION).toLongOrNull()
                ?: if (audioFormat.containsKey(MediaFormat.KEY_DURATION)) audioFormat.getLong(MediaFormat.KEY_DURATION) / 1000 else 0
            if (duration <= 0) throw ServiceError("This audio file is empty or damaged.")
            val contentSize = size.takeIf { it > 0 } ?: resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0
            val mime = mimeHint.ifBlank { tag(MediaMetadataRetriever.METADATA_KEY_MIMETYPE) }
            val format = extensionFor(mime, filename, audioFormat.getString(MediaFormat.KEY_MIME).orEmpty())
            checkSelection(format, duration, hint.durationMs, expectedFormat)
            val artwork = runCatching {
                metadata.embeddedPicture?.takeIf { it.size <= 8 * 1024 * 1024 }?.let { data ->
                    val dir = File(context.filesDir, "artwork").apply { mkdirs() }
                    val name = hash ?: UUID.nameUUIDFromBytes(id.toByteArray()).toString()
                    File(dir, name).apply { writeBytes(data) }.absolutePath
                }
            }.getOrNull().orEmpty()
            return Track(
                id = id, uri = uri.toString(),
                title = tag(MediaMetadataRetriever.METADATA_KEY_TITLE).ifBlank { hint.title }
                    .ifBlank { filename.substringBeforeLast('.').ifBlank { "Untitled track" } },
                artist = tag(MediaMetadataRetriever.METADATA_KEY_ARTIST).ifBlank { hint.artist },
                album = tag(MediaMetadataRetriever.METADATA_KEY_ALBUM).ifBlank { hint.album },
                composer = tag(MediaMetadataRetriever.METADATA_KEY_COMPOSER), genre = tag(MediaMetadataRetriever.METADATA_KEY_GENRE),
                year = tag(MediaMetadataRetriever.METADATA_KEY_YEAR).ifBlank { hint.year },
                durationMs = duration, size = contentSize.coerceAtLeast(0),
                bitrate = tag(MediaMetadataRetriever.METADATA_KEY_BITRATE).toLongOrNull() ?: 0,
                format = format,
                artwork = artwork, sha256 = hash, language = hint.language, folder = mediaFolder(uri)
            )
        } finally {
            metadata.release()
        }
    }

    private fun checkSelection(format: String, duration: Long, expectedDuration: Long, expectedFormat: String) {
        if (expectedFormat.isNotBlank() && expectedFormat != format) {
            throw ServiceError("The provider returned a different audio format. Choose another available quality.")
        }
        if (expectedDuration > 0 && kotlin.math.abs(duration - expectedDuration) > 3_000) {
            throw ServiceError("The audio duration differs from the selected recording. Select the correct source and try again.")
        }
    }

    private fun mediaFolder(uri: Uri): String =
        if (Build.VERSION.SDK_INT >= 29 && uri.authority == "media") {
            runCatching {
                resolver.query(uri, arrayOf(MediaStore.Audio.Media.RELATIVE_PATH), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0).orEmpty() else ""
                }.orEmpty()
            }.getOrDefault("")
        } else ""

    private fun sniffAudio(file: File): String {
        val header = ByteArray(16)
        val count = file.inputStream().use { it.read(header) }
        if (count < 12) throw ServiceError("This file is empty or damaged.")
        fun has(index: Int, signature: String) = signature.toByteArray().indices.all {
            index + it < count && header[index + it] == signature[it].code.toByte()
        }
        val first = header[0].toInt() and 255
        val second = header[1].toInt() and 255
        return when {
            (has(0, "RIFF") || has(0, "RF64")) && has(8, "WAVE") -> "audio/wav"
            has(0, "fLaC") -> "audio/flac"
            has(0, "OggS") -> "audio/ogg"
            has(4, "ftyp") -> "audio/mp4"
            has(0, "ID3") || (first == 255 && second and 224 == 224 && second and 6 != 0) -> "audio/mpeg"
            first == 255 && second and 246 == 240 -> "audio/aac"
            else -> throw ServiceError("Choose a supported MP3, FLAC, M4A, AAC, WAV, Ogg or Opus file.")
        }
    }
}

internal const val MAX_AUDIO_BYTES = 512L * 1024 * 1024

internal suspend fun copyAudio(input: InputStream, output: File, progress: suspend (Long) -> Unit = {}): Long {
    var total = 0L
    var nextUpdate = 0L
    output.outputStream().buffered().use { stream ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total > MAX_AUDIO_BYTES) throw ServiceError("The file exceeds the 512 MB track limit.")
            stream.write(buffer, 0, count)
            if (total >= nextUpdate) {
                progress(total)
                nextUpdate = total + 256 * 1024
            }
        }
    }
    return total
}

internal fun safeComponent(name: String, fallback: String): String = name
    .replace(Regex("[\\p{Cntrl}/\\\\:*?\"<>|]"), "_")
    .trim(' ', '.').take(80).trimEnd(' ', '.').ifBlank { fallback }

private fun extensionFor(mime: String, filename: String, codec: String): String = when {
    mime.contains("ogg") -> if (codec == "audio/opus") "opus" else "ogg"
    mime.contains("flac") -> "flac"
    mime.contains("mpeg") -> "mp3"
    mime.contains("wav") -> "wav"
    mime.contains("mp4") -> "m4a"
    mime.contains("aac") -> "aac"
    else -> filename.substringAfterLast('.', "").lowercase().takeIf {
        it in setOf("mp3", "flac", "m4a", "aac", "wav", "ogg", "opus")
    } ?: "audio"
}
