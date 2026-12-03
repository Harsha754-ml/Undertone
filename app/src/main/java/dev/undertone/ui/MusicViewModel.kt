package dev.undertone.ui

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import dev.undertone.UndertoneApplication
import dev.undertone.core.Discovery
import dev.undertone.core.Recording
import dev.undertone.core.SourceResult
import dev.undertone.data.Playlist
import dev.undertone.data.PlaylistEntry
import dev.undertone.data.Preferences
import dev.undertone.data.RecognitionEntry
import dev.undertone.data.Track
import dev.undertone.network.*
import dev.undertone.playback.PlaybackService
import dev.undertone.playback.toMediaItem
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Detection {
    data object Ready : Detection
    data object Listening : Detection
    data object Processing : Detection
    data class Found(val entry: Long, val song: Recording) : Detection
    data class Choosing(val original: Recording, val versions: List<Recording>, val loading: Boolean = false, val message: String = "") : Detection
    data object NoMatch : Detection
    data class Error(val message: String) : Detection
}

data class OnlineSearch(
    val loading: Boolean = false, val items: List<SourceResult> = emptyList(), val info: String = "", val query: String = ""
)
data class VersionSources(val matches: Map<Recording, OnlineSearch> = emptyMap())

data class Playback(
    val trackId: String = "",
    val title: String = "",
    val artist: String = "",
    val playing: Boolean = false,
    val available: Boolean = false,
    val previous: Boolean = false,
    val next: Boolean = false,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val position: Long = 0,
    val duration: Long = 0,
    val queue: List<String> = emptyList(),
    val queueIndex: Int = 0
)

class MusicViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as UndertoneApplication
    private val dao = app.library.dao
    val tracks = dao.observeTracks().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val playlists = dao.playlists().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val playlistEntries = dao.playlistEntries().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val history = dao.history().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val settings = app.settings.state
    val recent = app.settings.searches
    val downloads = app.downloads.rows.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private val mutableDetection = MutableStateFlow<Detection>(Detection.Ready)
    val detection = mutableDetection.asStateFlow()
    private val mutableLevel = MutableStateFlow(0f)
    val level = mutableLevel.asStateFlow()
    private val mutablePlayback = MutableStateFlow(Playback())
    val playback = mutablePlayback.asStateFlow()
    private val mutableSearch = MutableStateFlow(OnlineSearch())
    val search = mutableSearch.asStateFlow()
    private val mutableSources = MutableStateFlow(VersionSources())
    val sources = mutableSources.asStateFlow()
    private val mutableNotice = MutableStateFlow<String?>(null)
    val notice = mutableNotice.asStateFlow()
    private val mutableImporting = MutableStateFlow(false)
    val importing = mutableImporting.asStateFlow()
    private val mutablePreviewing = MutableStateFlow("")
    val previewing = mutablePreviewing.asStateFlow()
    private var previewPlayer: ExoPlayer? = null
    private var recognitionJob: Job? = null
    private var searchJob: Job? = null
    private var versionsJob: Job? = null

    private val future = MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java))).buildAsync()
    private var controller: MediaController? = null

    init {
        future.addListener({
            runCatching { future.get() }.onSuccess { player ->
                controller = player
                player.addListener(object : Player.Listener {
                    override fun onEvents(player: Player, events: Player.Events) = refreshPlayback()
                    override fun onPlayerError(error: PlaybackException) {
                        notify("This track could not play. Check that its audio file is still on the device.")
                    }
                })
                refreshPlayback()
            }.onFailure { notify("Could not connect to the audio player.") }
        }, ContextCompat.getMainExecutor(app))
    }

    fun refreshPlayback() {
        val p = controller ?: return
        val item = p.currentMediaItem
        val items = (0 until p.mediaItemCount).map { p.getMediaItemAt(it).mediaId }
        mutablePlayback.value = Playback(
            trackId = item?.mediaId.orEmpty(), title = p.mediaMetadata.title?.toString().orEmpty(),
            artist = p.mediaMetadata.artist?.toString().orEmpty(), playing = p.isPlaying,
            available = true, previous = p.hasPreviousMediaItem(), next = p.hasNextMediaItem(),
            shuffle = p.shuffleModeEnabled, repeat = p.repeatMode, position = p.currentPosition.coerceAtLeast(0),
            duration = p.duration.coerceAtLeast(0), queue = items, queueIndex = p.currentMediaItemIndex.coerceAtLeast(0)
        )
    }

    fun play(track: Track, queue: List<Track> = listOf(track)) {
        val player = controller ?: return notify("The player is still starting. Try again in a moment.")
        stopPreview()
        player.setMediaItems(queue.map { it.toMediaItem() }, queue.indexOfFirst { it.id == track.id }.coerceAtLeast(0), 0)
        player.prepare()
        player.play()
    }

    fun playTrack(id: String) = launchAction {
        val track = dao.track(id) ?: throw ServiceError("This track is no longer in your library.")
        play(track)
    }

    fun toggle() {
        val p = controller ?: return
        stopPreview()
        if (p.playWhenReady && p.playbackState != Player.STATE_ENDED) p.pause() else {
            if (p.playbackState == Player.STATE_ENDED) p.seekTo(0)
            if (p.playbackState == Player.STATE_IDLE) p.prepare()
            p.play()
        }
    }

    fun next() { controller?.seekToNextMediaItem() }
    fun previous() { controller?.seekToPrevious() }
    fun seek(ms: Long) { controller?.seekTo(ms) }
    fun shuffle() { controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } }
    fun repeat() { controller?.let { it.repeatMode = (it.repeatMode + 1) % 3 } }
    fun jump(index: Int) { controller?.let { it.seekToDefaultPosition(index); it.play() } }
    fun enqueue(track: Track) {
        val p = controller ?: return notify("The player is still starting.")
        if (p.mediaItemCount == 0) play(track) else {
            p.addMediaItem(track.toMediaItem())
            notify("Added to the playback queue")
        }
    }

    fun preview(raw: String) {
        if (mutablePreviewing.value == raw) {
            stopPreview()
            return
        }
        val url = httpsUrl(raw) ?: return notify("This preview is unavailable.")
        stopPreview()
        controller?.pause()
        runCatching {
            val player = ExoPlayer.Builder(app)
                .setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT, true)
                .setHandleAudioBecomingNoisy(true)
                .build()
            previewPlayer = player
            player.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_ENDED) stopPreview()
                }
                override fun onPlayerError(error: PlaybackException) {
                    stopPreview()
                    notify("The preview could not play.")
                }
            })
            mutablePreviewing.value = raw
            player.setMediaItem(MediaItem.fromUri(url.toString()))
            player.prepare()
            player.play()
        }.onFailure { stopPreview(); notify("Could not start the preview.") }
    }

    fun stopPreview() {
        previewPlayer?.release()
        previewPlayer = null
        mutablePreviewing.value = ""
    }

    fun importFiles(files: List<Uri>) {
        if (files.isEmpty() || mutableImporting.value) return
        mutableImporting.value = true
        viewModelScope.launch {
            var count = 0
            var firstError = ""
            try {
                for (uri in files) {
                    try {
                        app.library.import(uri)
                        count++
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (firstError.isBlank()) firstError = userMessage(e, "This audio file could not be imported.")
                    }
                }
                notify(if (firstError.isBlank()) "$count audio ${if (count == 1) "file" else "files"} ready in your library."
                    else "$count of ${files.size} files ready. $firstError")
            } finally {
                mutableImporting.value = false
            }
        }
    }

    fun scanDevice() = launchAction { notify("Found ${app.library.scanDevice()} new library tracks.") }
    fun favorite(id: String) = launchAction { dao.favorite(id) }
    fun edit(track: Track) = launchAction {
        dao.edit(track.id, track.title, track.artist, track.album, track.movie, track.composer, track.language, track.year, track.genre)
        notify("Metadata saved")
    }

    fun createPlaylist(name: String) = launchAction { if (name.isNotBlank()) dao.createPlaylist(Playlist(name = name.trim())) }
    fun deletePlaylist(id: Long) = launchAction { dao.deletePlaylist(id) }
    fun addToPlaylist(id: Long, track: Track) = launchAction {
        dao.addToPlaylist(PlaylistEntry(id, track.id))
        notify("Playlist updated")
    }
    fun removeFromPlaylist(playlist: Long, track: String) = launchAction { dao.removeFromPlaylist(playlist, track) }

    fun recognize() {
        if (recognitionJob?.isActive == true) return
        val token = settings.value.audd
        if (token.isBlank()) {
            mutableDetection.value = Detection.Error("Add an AudD token in Settings to identify songs.")
            return
        }
        stopPreview()
        controller?.pause()
        mutableSources.value = VersionSources()
        mutableDetection.value = Detection.Listening
        recognitionJob = viewModelScope.launch {
            try {
                val audio = Microphone().sample { mutableLevel.value = it }
                mutableLevel.value = 0f
                mutableDetection.value = Detection.Processing
                val song = AudD(app.http, token).recognize(audio)
                if (song == null || song.title.isBlank()) {
                    mutableDetection.value = Detection.NoMatch
                } else {
                    val id = dao.saveRecognition(RecognitionEntry(resultJson = song.encode()))
                    mutableDetection.value = Detection.Found(id, song)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableDetection.value = Detection.Error(userMessage(e, "Could not identify the song. Check your internet connection and try again."))
            } finally {
                mutableLevel.value = 0f
            }
        }
    }

    fun resetDetection() {
        recognitionJob?.cancel()
        versionsJob?.cancel()
        stopPreview()
        mutableSources.value = VersionSources()
        mutableDetection.value = Detection.Ready
    }

    fun stopListeningInBackground() {
        if (mutableDetection.value == Detection.Listening) resetDetection()
        stopPreview()
    }

    fun history(entry: RecognitionEntry) {
        resetDetection()
        val song = decodeRecording(entry.resultJson)
        if (entry.accepted == true) confirm(entry.id, song) else mutableDetection.value = Detection.Found(entry.id, song)
    }

    fun confirm(id: Long, song: Recording) {
        recognitionJob?.cancel()
        versionsJob?.cancel()
        stopPreview()
        mutableSources.value = VersionSources()
        mutableDetection.value = Detection.Choosing(song, emptyList(), loading = true)
        recognitionJob = viewModelScope.launch {
            dao.confirm(id, true)
            var message = ""
            val result = try {
                app.musicBrainz.discover(song)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = "Could not check language versions. You can search for the original or search manually."
                Discovery(song, emptyList())
            }
            mutableDetection.value = Detection.Choosing(result.original, result.alternatives, message = message)
        }
    }

    fun reject(id: Long) {
        launchAction { dao.confirm(id, false) }
        resetDetection()
    }

    fun clearHistory() = launchAction { dao.clearHistory() }

    fun search(query: String) {
        searchJob?.cancel()
        val value = query.trim()
        if (value.isEmpty()) {
            mutableSearch.value = OnlineSearch()
            return
        }
        app.settings.remember(value)
        mutableSearch.value = OnlineSearch(loading = true, query = value)
        searchJob = viewModelScope.launch {
            val results = app.search.search(value, settings.value)
            mutableSearch.value = OnlineSearch(items = results.items, query = value, info = results.errors.joinToString("\n").ifBlank {
                if (results.items.isEmpty()) "No online results." else ""
            })
        }
    }

    fun findSources(songs: List<Recording>) {
        versionsJob?.cancel()
        mutableSources.value = VersionSources(songs.associateWith { OnlineSearch(loading = true) })
        versionsJob = viewModelScope.launch {
            val prefs = settings.value
            for (song in songs) {
                val results = app.search.search(song.title, prefs, song)
                val info = results.errors.joinToString("\n").ifBlank {
                    if (results.items.isNotEmpty()) ""
                    else if (prefs.server.isBlank() && prefs.jamendo.isBlank()) "Configure Jamendo or a personal server in Settings."
                    else "No authorized downloadable recording matched this version."
                }
                mutableSources.value = VersionSources(mutableSources.value.matches + (song to OnlineSearch(items = results.items, info = info)))
            }
        }
    }

    fun download(result: SourceResult, target: Recording, format: String = "") = launchAction {
        app.downloads.enqueue(result, target, format)
        notify("Added to Downloads")
    }

    fun direct(url: String, recording: Recording? = null) = launchAction {
        if (recording == null) app.downloads.direct(url) else {
            val link = httpsUrl(url) ?: throw ServiceError("Enter an HTTPS audio link.")
            app.downloads.enqueue(SourceResult(recording.copy(mbid = "", isrc = ""), DIRECT, link.toString()))
        }
        notify("Added to Downloads")
    }

    fun retry(id: UUID) = launchAction { app.downloads.retry(id); notify("Download queued") }
    fun cancel(id: UUID) = launchAction { app.downloads.cancel(id) }
    fun saveSettings(value: Preferences) = launchAction {
        if (value.server.isNotBlank() && httpsUrl(value.server)?.let { it.query == null && it.fragment == null } != true) {
            throw ServiceError("Enter a valid HTTPS server base URL.")
        }
        withContext(Dispatchers.IO) { app.settings.save(value) }
        notify("Settings saved")
    }

    fun notify(message: String) { mutableNotice.value = message }
    fun clearNotice(message: String) { if (mutableNotice.value == message) mutableNotice.value = null }

    private fun launchAction(block: suspend () -> Unit) = viewModelScope.launch {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            notify(userMessage(e, "The action could not be completed. Try again."))
        }
    }

    private fun userMessage(e: Exception, fallback: String) = (e as? ServiceError)?.message ?: fallback

    override fun onCleared() {
        stopPreview()
        MediaController.releaseFuture(future)
        super.onCleared()
    }
}
