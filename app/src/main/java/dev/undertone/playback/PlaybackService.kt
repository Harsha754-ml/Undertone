package dev.undertone.playback

import android.app.PendingIntent
import android.content.Intent
import androidx.core.content.edit
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import dev.undertone.MainActivity
import dev.undertone.UndertoneApplication
import dev.undertone.data.Track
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
    private var restoring = false
    private var positionSampler: Job? = null
    private var serializedQueue = "[]"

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
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                positionSampler?.cancel()
                if (isPlaying) logCurrent()
                persist()
                if (isPlaying) positionSampler = scope.launch {
                    while (isActive) {
                        delay(4_000)
                        persist()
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
            if (!(application as UndertoneApplication).settings.state.value.resume) return@launch
            val queue = runCatching { JSONArray(prefs.getString("queue", "[]")) }.getOrElse { JSONArray() }
            val ids = List(queue.length(), queue::optString)
            val byId = ids.distinct().chunked(400).flatMap { library.tracksById(it) }.associateBy(Track::id)
            val items = ids.mapNotNull { byId[it]?.toMediaItem() }
            if (items.isNotEmpty() && player.mediaItemCount == 0) {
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

    private fun logCurrent() {
        val id = player.currentMediaItem?.mediaId ?: return
        scope.launch { library.markPlayed(id, System.currentTimeMillis()) }
    }

    private fun persist() {
        if (restoring || player.currentMediaItem == null ||
            !(application as UndertoneApplication).settings.state.value.resume) return
        prefs.edit {
            putString("queue", serializedQueue)
            putString("current", player.currentMediaItem?.mediaId)
            putLong("position", player.currentPosition)
            putBoolean("shuffle", player.shuffleModeEnabled)
            putInt("repeat", player.repeatMode)
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = session

    override fun onDestroy() {
        persist()
        session.release()
        player.release()
        scope.cancel()
        super.onDestroy()
    }
}

internal fun Track.toMediaItem(): MediaItem = MediaItem.Builder().setMediaId(id).setUri(uri)
    .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(artist).setAlbumTitle(album)
        .setArtworkUri(artwork.takeIf(String::isNotBlank)?.let { android.net.Uri.fromFile(java.io.File(it)) })
        .build())
    .build()
