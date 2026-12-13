package dev.undertone.playback

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.core.content.edit
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import dev.undertone.MainActivity
import dev.undertone.UndertoneApplication
import dev.undertone.data.Track
import dev.undertone.data.ListeningTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray

class PlaybackService : MediaSessionService() {
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private lateinit var player: ExoPlayer
    private lateinit var session: MediaSession
    private val prefs by lazy { getSharedPreferences("playback", MODE_PRIVATE) }
    private val library get() = (application as UndertoneApplication).library.dao
    private val settings get() = (application as UndertoneApplication).settings.state.value
    private var restoring = false
    private var positionSampler: Job? = null
    private var serializedQueue = "[]"
    private var stoppingForTaskRemoval = false
    private var released = false
    private val history get() = (application as UndertoneApplication).listeningHistory
    private var historyEnabled = false
    private var listeningTrack: ListeningTrack? = null
    private var listeningSince = 0L
    private var countedPlay = false

    override fun onCreate() {
        super.onCreate()
        player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true
            ).setHandleAudioBecomingNoisy(true).build()
        val intent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        session = MediaSession.Builder(this, player).setSessionActivity(intent).build()
        historyEnabled = settings.listeningHistory
        scope.launch {
            (application as UndertoneApplication).settings.state.collect { value ->
                if (historyEnabled == value.listeningHistory) return@collect
                flushListening()
                historyEnabled = value.listeningHistory
                countedPlay = false
                updateListening()
            }
        }
        player.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                val changedTrack = events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)
                if (changedTrack || events.contains(Player.EVENT_IS_PLAYING_CHANGED)) {
                    flushListening()
                    if (changedTrack) countedPlay = false
                    updateListening()
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                positionSampler?.cancel()
                if (isPlaying) logCurrent()
                persist()
                if (isPlaying) positionSampler = scope.launch {
                    var ticks = 0
                    while (isActive) {
                        delay(4_000)
                        persist()
                        if (++ticks % 4 == 0) {
                            flushListening()
                            updateListening()
                        }
                    }
                }
            }

            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                val items = JSONArray()
                repeat(player.mediaItemCount) { items.put(player.getMediaItemAt(it).mediaId) }
                serializedQueue = items.toString()
                persist()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (player.isPlaying) logCurrent()
                persist()
            }

            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                persist()
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = persist()
            override fun onRepeatModeChanged(repeatMode: Int) = persist()
        })
        scope.launch {
            if (!settings.resume) return@launch
            val queue = runCatching { JSONArray(prefs.getString("queue", "[]")) }.getOrElse { JSONArray() }
            val ids = List(queue.length(), queue::optString)
            val byId = ids.distinct().chunked(400).flatMap { library.tracksById(it) }.associateBy(Track::id)
            val items = ids.mapNotNull { byId[it]?.toMediaItem() }
            if (items.isNotEmpty() && player.mediaItemCount == 0 && !stoppingForTaskRemoval) {
                restoring = true
                try {
                    val current = prefs.getString("current", "")
                    val index = items.indexOfFirst { it.mediaId == current }
                    player.setMediaItems(items, index.coerceAtLeast(0), if (index >= 0) prefs.getLong("position", 0) else 0)
                    player.shuffleModeEnabled = prefs.getBoolean("shuffle", false)
                    player.repeatMode = prefs.getInt("repeat", Player.REPEAT_MODE_OFF)
                    player.prepare()
                } finally {
                    restoring = false
                }
            }
        }
    }

    private fun updateListening() {
        if (!historyEnabled || stoppingForTaskRemoval || released || !player.isPlaying) return
        listeningTrack = player.currentMediaItem?.let(::ListeningTrack)
        listeningSince = SystemClock.elapsedRealtime()
    }

    private fun flushListening() {
        val track = listeningTrack ?: return
        listeningTrack = null
        val end = SystemClock.elapsedRealtime()
        if (end <= listeningSince) return
        history.record(track, System.currentTimeMillis(), listeningSince, end, newPlay = !countedPlay)
        countedPlay = true
    }

    private fun logCurrent() {
        val id = player.currentMediaItem?.mediaId ?: return
        scope.launch { library.markPlayed(id, System.currentTimeMillis()) }
    }

    private fun persist(flush: Boolean = false) {
        if (restoring || stoppingForTaskRemoval || player.currentMediaItem == null || !settings.resume) return
        prefs.edit(commit = flush) {
            putString("queue", serializedQueue)
            putString("current", player.currentMediaItem?.mediaId)
            putLong("position", player.currentPosition)
            putBoolean("shuffle", player.shuffleModeEnabled)
            putInt("repeat", player.repeatMode)
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        session.takeUnless { stoppingForTaskRemoval }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        return START_NOT_STICKY
    }

    @OptIn(UnstableApi::class)
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!settings.stopPlaybackOnTaskRemoval) {
            super.onTaskRemoved(rootIntent)
            return
        }
        if (stoppingForTaskRemoval) return
        flushListening()
        persist(flush = true)
        stoppingForTaskRemoval = true
        scope.cancel()
        player.pause()
        player.stop()
        pauseAllPlayersAndStopSelf()
        releasePlayback()
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onDestroy() {
        flushListening()
        persist()
        releasePlayback()
        scope.cancel()
        super.onDestroy()
    }

    private fun releasePlayback() {
        if (released) return
        released = true
        session.release()
        player.release()
    }
}

internal fun Track.toMediaItem(): MediaItem = MediaItem.Builder().setMediaId(id).setUri(uri)
    .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(artist).setAlbumTitle(album)
        .setArtworkUri(artwork.takeIf(String::isNotBlank)?.let {
            if (it.startsWith("https://")) Uri.parse(it) else Uri.fromFile(java.io.File(it))
        })
        .build())
    .build()
