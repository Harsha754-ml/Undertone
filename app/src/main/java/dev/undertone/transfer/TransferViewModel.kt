package dev.undertone.transfer

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.undertone.UndertoneApplication
import dev.undertone.data.PlaylistEntry
import dev.undertone.data.UnresolvedSong
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface TransferState {
    data object Idle : TransferState
    data object Reading : TransferState
    data class Choose(val playlists: List<PlaylistDocument>) : TransferState
    data class Review(val name: String, val matches: List<PlaylistMatch>, val saving: Boolean = false) : TransferState
    data class Saved(val id: Long, val name: String, val matched: Int, val unresolved: Int) : TransferState
    data class Error(val message: String) : TransferState
}

internal class TransferViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as UndertoneApplication
    private val current = MutableStateFlow<TransferState>(TransferState.Idle)
    val state = current.asStateFlow()
    private var reading: Job? = null

    fun read(uri: Uri) {
        if ((current.value as? TransferState.Review)?.saving == true) return
        reading?.cancel()
        current.value = TransferState.Reading
        reading = viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val resolver = app.contentResolver
                    val filename = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0) else null
                    } ?: "Imported playlist"
                    val bytes = resolver.openInputStream(uri)?.use { stream ->
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(8_192)
                        while (true) {
                            coroutineContext.ensureActive()
                            val count = stream.read(buffer)
                            if (count < 0) break
                            require(output.size() + count <= PlaylistFiles.maxBytes) { "Choose a playlist file under 2 MB." }
                            output.write(buffer, 0, count)
                        }
                        output.toByteArray()
                    } ?: error("The selected file could not be opened.")
                    val playlists = PlaylistFiles.read(filename, bytes.decodeToString(throwOnInvalidSequence = true))
                    if (playlists.size == 1) review(playlists.single()) else TransferState.Choose(playlists)
                }
                current.value = result
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                current.value = TransferState.Error(
                    if (e is IllegalArgumentException || e is IllegalStateException) e.message.orEmpty().ifBlank { "Check the file format and try again." }
                    else "The playlist could not be read. Check the file format and try again."
                )
            }
        }
    }

    fun choose(index: Int) {
        val phase = current.value as? TransferState.Choose ?: return
        val document = phase.playlists.getOrNull(index) ?: return
        current.value = TransferState.Reading
        reading = viewModelScope.launch {
            try {
                current.value = withContext(Dispatchers.Default) { review(document) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                current.value = TransferState.Error("This playlist could not be checked against the library.")
            }
        }
    }

    private suspend fun review(document: PlaylistDocument): TransferState.Review {
        val matcher = PlaylistMatcher(app.library.dao.allTracks())
        val context = kotlinx.coroutines.currentCoroutineContext()
        return TransferState.Review(document.name, document.songs.map {
            context.ensureActive()
            matcher.match(it)
        })
    }

    fun rename(name: String) {
        val review = current.value as? TransferState.Review ?: return
        if (!review.saving) current.value = review.copy(name = name.take(120))
    }

    fun select(index: Int, trackId: String?) {
        val review = current.value as? TransferState.Review ?: return
        if (review.saving) return
        val selected = review.matches.getOrNull(index) ?: return
        val track = trackId?.let { id -> selected.candidates.firstOrNull { it.id == id } }
        val confidence = if (selected.candidates.isEmpty()) MatchConfidence.Missing else MatchConfidence.Review
        current.value = review.copy(matches = review.matches.toMutableList().apply { set(index, selected.copy(track = track, confidence = confidence)) })
    }

    fun save() {
        val review = current.value as? TransferState.Review ?: return
        if (review.saving || review.name.isBlank()) return
        current.value = review.copy(saving = true)
        viewModelScope.launch {
            try {
                val dao = app.library.dao
                val local = dao.allTracks().associateBy { it.id }
                val playable = mutableListOf<PlaylistEntry>()
                val missing = mutableListOf<UnresolvedSong>()
                review.matches.forEachIndexed { index, row ->
                    val id = row.track?.id?.takeIf(local::containsKey)
                    if (id != null) playable += PlaylistEntry(0, id, index.toLong())
                    else missing += row.song.run { UnresolvedSong(0, index.toLong(), title, artist, album, isrc, durationMs) }
                }
                val unique = playable.distinctBy(PlaylistEntry::trackId)
                val name = review.name.trim()
                val id = dao.importPlaylist(name, unique, missing)
                current.value = TransferState.Saved(id, name, unique.size, missing.size)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                current.value = review
                errorNotice.value = "The playlist could not be saved. Try again."
            }
        }
    }

    val errorNotice = MutableStateFlow<String?>(null)

    fun reset() {
        if ((current.value as? TransferState.Review)?.saving == true) return
        reading?.cancel()
        errorNotice.value = null
        current.value = TransferState.Idle
    }
}
