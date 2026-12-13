package dev.undertone.ui

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import dev.undertone.UndertoneApplication
import dev.undertone.download.DownloadLink
import dev.undertone.download.LinkInspector
import dev.undertone.download.CobaltMedia
import dev.undertone.core.Recording
import dev.undertone.core.SourceResult
import dev.undertone.data.Playlist
import dev.undertone.data.PlaylistEntry
import dev.undertone.data.Preferences
import dev.undertone.data.Track
import dev.undertone.data.UnresolvedSong
import dev.undertone.transfer.PlaylistMatcher
import dev.undertone.transfer.PlaylistSong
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
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class OnlineSearch(
    val loading: Boolean = false, val items: List<SourceResult> = emptyList(), val info: String = "", val query: String = ""
)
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
    val unresolved = dao.unresolvedSongs().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    internal val imports = app.imports
    val settings = app.settings.state
    internal val listeningHistory get() = app.listeningHistory
    internal fun clearListeningHistory() = launchAction {
        listeningHistory.clear()
        notify("Listening history cleared")
    }
    val recent = app.settings.searches
    val downloads = app.downloads.rows.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private val mutablePlayback = MutableStateFlow(Playback())
    val playback = mutablePlayback.asStateFlow()
    private val mutableSearch = MutableStateFlow(OnlineSearch())
    val search = mutableSearch.asStateFlow()
    private val mutableNotice = MutableStateFlow<String?>(null)
    val notice = mutableNotice.asStateFlow()
    private val mutablePreviewing = MutableStateFlow("")
    val previewing = mutablePreviewing.asStateFlow()
    private var previewPlayer: ExoPlayer? = null
    private var searchJob: Job? = null

    private val future = MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java))).buildAsync()
    private var controller: MediaController? = null
    private var queueSnapshot: List<String> = emptyList()
    private val mutableShortcut = MutableStateFlow<dev.undertone.navigation.AppShortcut?>(null)
    internal val shortcut = mutableShortcut.asStateFlow()
    private val mutableSharedLink = MutableStateFlow<String?>(null)
    internal val sharedLink = mutableSharedLink.asStateFlow()
    private val linkInspector by lazy { LinkInspector(app.http, localYtDlp = app.localYtDlp) }

    init {
        future.addListener({
            runCatching { future.get() }.onSuccess { player ->
                controller = player
                player.addListener(object : Player.Listener {
                    override fun onEvents(player: Player, events: Player.Events) {
                        if (events.contains(Player.EVENT_TIMELINE_CHANGED)) refreshQueue(player)
                        refreshPlayback()
                    }
                    override fun onPlayerError(error: PlaybackException) {
                        notify("This track could not play. Check that its audio file is still on the device.")
                    }
                })
                refreshQueue(player)
                refreshPlayback()
            }.onFailure { notify("Could not connect to the audio player.") }
        }, ContextCompat.getMainExecutor(app))
    }

    private fun refreshQueue(player: Player) {
        queueSnapshot = List(player.mediaItemCount) { player.getMediaItemAt(it).mediaId }
    }

    fun refreshPlayback() {
        val p = controller ?: return
        val item = p.currentMediaItem
        mutablePlayback.value = Playback(
            trackId = item?.mediaId.orEmpty(), title = p.mediaMetadata.title?.toString().orEmpty(),
            artist = p.mediaMetadata.artist?.toString().orEmpty(), playing = p.isPlaying,
            available = true, previous = p.hasPreviousMediaItem(), next = p.hasNextMediaItem(),
            shuffle = p.shuffleModeEnabled, repeat = p.repeatMode, position = p.currentPosition.coerceAtLeast(0),
            duration = p.duration.coerceAtLeast(0), queue = queueSnapshot, queueIndex = p.currentMediaItemIndex.coerceAtLeast(0)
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

    internal fun requestShortcut(action: dev.undertone.navigation.AppShortcut) { mutableShortcut.value = action }
    internal fun consumeShortcut(action: dev.undertone.navigation.AppShortcut) {
        if (mutableShortcut.value == action) mutableShortcut.value = null
    }

    internal fun receiveSharedLink(text: String) {
        if (text.isBlank()) {
            notify("The shared message does not contain an HTTPS link.")
            return
        }
        mutableSharedLink.value = text.take(8_000)
        requestShortcut(dev.undertone.navigation.AppShortcut.Downloads)
    }

    internal fun clearSharedLink() { mutableSharedLink.value = null }

    fun shuffleAll() = launchAction {
        val local = dao.allTracks().filterNot { it.folder in settings.value.hiddenFolders }
        if (local.isEmpty()) throw ServiceError("Add audio to your library before shuffling.")
        if (!playback.value.available && withTimeoutOrNull(5_000) { playback.filter { it.available }.first() } == null) {
            throw ServiceError("The audio player is still starting. Try again.")
        }
        val shuffled = local.shuffled()
        controller?.shuffleModeEnabled = false
        play(shuffled.first(), shuffled)
    }

    fun importFiles(files: List<Uri>) {
        if (files.isEmpty()) return
        imports.enqueue(files)
    }

    fun position(): Long = controller?.currentPosition?.coerceAtLeast(0) ?: 0L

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
    fun retryPlaylistMatches(id: Long) = launchAction {
        val songs = unresolved.value.filter { it.playlistId == id }
        val local = dao.allTracks()
        val matches = withContext(Dispatchers.Default) {
            val matcher = PlaylistMatcher(local)
            songs.mapNotNull { song ->
                matcher.match(PlaylistSong(song.title, song.artist, song.album, song.isrc, song.durationMs))
                    .track?.id?.let { song to it }
            }
        }
        matches.forEach { (song, track) -> dao.resolvePlaylistSong(song, track) }
        notify(if (matches.isEmpty()) "No new exact matches in your library." else "Matched ${matches.size} playlist tracks.")
    }

    fun resolvePlaylistSong(song: UnresolvedSong, track: Track) = launchAction {
        dao.resolvePlaylistSong(song, track.id)
        notify("Playlist track linked")
    }

    fun favoriteTracks(ids: Set<String>) = launchAction {
        dao.favoriteTracks(ids.toList())
        notify("Favorites updated")
    }

    fun addTracksToPlaylist(id: Long, tracks: List<Track>) = launchAction {
        val start = System.currentTimeMillis()
        dao.addPlaylistEntries(tracks.mapIndexed { index, track -> PlaylistEntry(id, track.id, start + index) })
        notify("Playlist updated")
    }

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

    internal suspend fun versions(recording: Recording) = app.musicBrainz.discover(recording)

    internal suspend fun sourcesFor(recording: Recording): OnlineSearch {
        val results = app.search.search(recording.title, settings.value, recording)
        return OnlineSearch(items = results.items, info = results.errors.joinToString("\n").ifBlank {
            if (results.items.isEmpty()) "No configured provider returned an authorized match for this recording." else ""
        })
    }

    fun download(result: SourceResult, target: Recording, format: String = "") = launchAction {
        app.downloads.enqueue(result, target, format)
        notify("Added to Downloads")
    }

    internal suspend fun inspectLink(link: DownloadLink) = linkInspector.inspect(link)

    internal fun downloadYtDlp(link: DownloadLink.YouTube, info: dev.undertone.download.YtDlpInfo, formatId: String) = launchAction {
        app.downloads.enqueueYtDlp(link.url.toString(), info, formatId)
        notify("Added to Downloads")
    }

    internal suspend fun inspectCobalt(link: DownloadLink): dev.undertone.download.LinkReview = withContext(Dispatchers.IO) {
        val source = when (link) {
            is DownloadLink.Direct -> link.url.toString()
            is DownloadLink.External -> link.url.toString()
            is DownloadLink.YouTube -> link.video?.let { link.url.toString() }
            else -> null
        } ?: throw ServiceError("Choose one supported media link to use the configured instance.")
        dev.undertone.download.LinkReview.CobaltReady(app.downloads.cobalt.resolve(source, settings.value))
    }

    internal fun downloadCobalt(link: DownloadLink, media: CobaltMedia) = launchAction {
        val source = when (link) {
            is DownloadLink.Direct -> link.url.toString()
            is DownloadLink.External -> link.url.toString()
            is DownloadLink.YouTube -> link.url.toString()
            else -> throw ServiceError("Choose one supported media link.")
        }
        app.downloads.enqueueCobalt(source, media)
        notify("Added to downloads. The configured instance will process the link again when the transfer starts.")
    }

    fun checkCobalt() = launchAction { notify(app.downloads.checkCobalt()) }

    internal fun direct(link: DownloadLink.Direct, title: String) = launchAction {
        app.downloads.direct(link.url.toString(), title)
        notify("Added to Downloads")
    }

    fun retry(id: UUID) = launchAction { app.downloads.retry(id); notify("Download queued") }
    fun cancel(id: UUID) = launchAction { app.downloads.cancel(id) }
    fun saveSettings(value: Preferences) = launchAction {
        if (value.server.isNotBlank() && httpsUrl(value.server)?.let { it.query == null && it.fragment == null } != true) {
            throw ServiceError("Enter a valid HTTPS server base URL.")
        }
        if (value.cobaltInstance.isNotBlank() && httpsUrl(value.cobaltInstance)?.let {
                it.query == null && it.fragment == null && it.encodedPath.split('/').none { part -> part == ".." }
            } != true) {
            throw ServiceError("Enter a valid HTTPS Cobalt instance base URL without query parameters or fragments.")
        }
        if (value.cobaltApiKey.length > 1024) throw ServiceError("The Cobalt API key is too long.")
        withContext(Dispatchers.IO) {
            app.settings.save(value)
            if (!value.resume) app.getSharedPreferences("playback", Context.MODE_PRIVATE).edit { clear() }
        }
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
