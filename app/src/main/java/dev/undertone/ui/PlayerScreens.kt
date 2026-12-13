package dev.undertone.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.undertone.data.Track
import kotlinx.coroutines.delay

internal enum class Glyph { Shuffle, Repeat, Queue, Download, Library, Pause }

internal fun Modifier.semanticsLabel(label: String): Modifier = semantics { contentDescription = label }

@Composable internal fun PlayerGlyph(
    glyph: Glyph, modifier: Modifier = Modifier, emphasized: Boolean = false
) {
    val tint = if (emphasized) MaterialTheme.colorScheme.primary else LocalContentColor.current
    val focus = animateFloatAsState(if (emphasized) 1.08f else 1f,
        if (LocalMotion.current) tween(150) else snap(), label = "Control emphasis")
    Canvas(modifier.size(24.dp)) {
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(
            tint, Offset(x1 * size.width / 24f, y1 * size.height / 24f),
            Offset(x2 * size.width / 24f, y2 * size.height / 24f), 1.9.dp.toPx(), StrokeCap.Round
        )
        scale(focus.value, focus.value) {
            when (glyph) {
                Glyph.Shuffle -> {
                    line(3f, 6f, 7f, 6f); line(7f, 6f, 16f, 18f); line(16f, 18f, 21f, 18f)
                    line(18f, 15f, 21f, 18f); line(21f, 18f, 18f, 21f)
                    line(3f, 18f, 7f, 18f); line(7f, 18f, 10f, 14f); line(14f, 10f, 17f, 6f)
                    line(17f, 6f, 21f, 6f); line(18f, 3f, 21f, 6f); line(21f, 6f, 18f, 9f)
                }
                Glyph.Repeat -> {
                    line(4f, 11f, 4f, 7f); line(4f, 7f, 20f, 7f); line(17f, 4f, 20f, 7f); line(20f, 7f, 17f, 10f)
                    line(20f, 13f, 20f, 17f); line(20f, 17f, 4f, 17f); line(7f, 14f, 4f, 17f); line(4f, 17f, 7f, 20f)
                }
                Glyph.Queue -> {
                    line(4f, 6f, 20f, 6f); line(4f, 11f, 19f, 11f); line(4f, 16f, 12f, 16f)
                    line(16f, 14f, 20f, 17f); line(20f, 17f, 16f, 20f); line(16f, 20f, 16f, 14f)
                }
                Glyph.Download -> {
                    line(12f, 3f, 12f, 15f); line(7f, 10f, 12f, 15f); line(12f, 15f, 17f, 10f); line(5f, 20f, 19f, 20f)
                }
                Glyph.Library -> {
                    line(5f, 4f, 5f, 20f); line(10f, 4f, 10f, 20f); line(15f, 4f, 19f, 19f)
                }
                Glyph.Pause -> {
                    line(8f, 5f, 8f, 19f); line(16f, 5f, 16f, 19f)
                }
            }
        }
    }
}

@Composable internal fun MiniPlayer(playback: Playback, track: Track?, expand: () -> Unit, toggle: () -> Unit) {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).undertoneGlass(22)) {
        GlassArtwork(track?.artwork.orEmpty(), Modifier.matchParentSize())
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).heightIn(min = 54.dp).clickable(onClickLabel = "Open now playing", onClick = expand).padding(horizontal = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(track?.artwork.orEmpty(), Modifier.size(42.dp), 8)
                TrackLabel(track?.title ?: playback.title, track?.artist ?: playback.artist, Modifier.weight(1f))
            }
            PlayButton(playback.playing, toggle)
        }
    }
}

@Composable internal fun NowPlaying(
    state: Playback, tracks: List<Track>, model: MusicViewModel, onClose: () -> Unit, onOptions: (Track) -> Unit
) {
    val byId = remember(tracks) { tracks.associateBy(Track::id) }
    val track = byId[state.trackId]
    var queueOpen by remember { mutableStateOf(false) }
    LazyColumn(
        Modifier.fillMaxWidth(), contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(if (queueOpen) "Playback queue" else "Now playing", style = MaterialTheme.typography.titleMedium)
                Row {
                    IconButton(onClick = { queueOpen = !queueOpen }, modifier = Modifier.semanticsLabel(if (queueOpen) "Hide queue" else "Open queue")) {
                        PlayerGlyph(Glyph.Queue, emphasized = queueOpen)
                    }
                    IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Close now playing") }
                }
            }
        }
        if (queueOpen) {
            itemsIndexed(state.queue, key = { index, id -> "$index:$id" }) { index, id ->
                byId[id]?.let { queued ->
                    ListItem(headlineContent = { Text(queued.title) }, supportingContent = { Text(queued.artist.ifBlank { "Unknown artist" }) },
                        leadingContent = { Cover(queued.artwork, Modifier.size(38.dp), 7) },
                        trailingContent = { if (index == state.queueIndex) Text("Current", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.clickable { model.jump(index) })
                }
            }
        } else {
            item {
                Cover(track?.artwork.orEmpty(), Modifier.widthIn(max = 380.dp).fillMaxWidth(0.85f).aspectRatio(1f), 22)
            }
            item {
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(track?.title ?: state.title, style = MaterialTheme.typography.headlineMedium)
                        Detail(listOf(track?.artist ?: state.artist, track?.album.orEmpty()).filter(String::isNotBlank).joinToString(" · "))
                    }
                    if (track != null) {
                        val label = if (track.favorite) "Remove from favorites" else "Add to favorites"
                        IconButton(onClick = { model.favorite(track.id) }, modifier = Modifier.semanticsLabel(label)) {
                            if (LocalMotion.current) Crossfade(track.favorite, animationSpec = tween(130), label = "Favorite") { favorite ->
                                Icon(if (favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null)
                            } else Icon(if (track.favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null)
                        }
                    }
                }
            }
            item { PositionControl(state, track?.durationMs ?: 0L, model) }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = model::shuffle, modifier = Modifier.semantics {
                        contentDescription = "Shuffle"; stateDescription = if (state.shuffle) "On" else "Off"
                    }) { PlayerGlyph(Glyph.Shuffle, emphasized = state.shuffle) }
                    SkipButton(false, model::previous)
                    PlayButton(state.playing, model::toggle, primary = true)
                    SkipButton(true, model::next, enabled = state.next)
                    IconButton(onClick = model::repeat, modifier = Modifier.semantics {
                        contentDescription = "Repeat"; stateDescription = when (state.repeat) {
                            Player.REPEAT_MODE_ONE -> "One track"
                            Player.REPEAT_MODE_ALL -> "All tracks"
                            else -> "Off"
                        }
                    }) {
                        Box(contentAlignment = Alignment.Center) {
                            PlayerGlyph(Glyph.Repeat, emphasized = state.repeat != Player.REPEAT_MODE_OFF)
                            if (state.repeat == Player.REPEAT_MODE_ONE) Text("1", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            if (track != null) item { TextButton(onClick = { onOptions(track) }) { Text("Track details") } }
        }
    }
}

@Composable private fun PositionControl(state: Playback, fallback: Long, model: MusicViewModel) {
    var scrub by remember(state.trackId) { mutableStateOf<Float?>(null) }
    var progress by remember(state.trackId, state.position) { mutableLongStateOf(state.position) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, state.trackId, state.playing, state.position) {
        if (state.playing) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                progress = model.position()
                delay(400)
            }
        }
    }
    val duration = state.duration.takeIf { it > 0 } ?: fallback
    val fraction = if (duration > 0) (progress.toFloat() / duration).coerceIn(0f, 1f) else 0f
    Column {
        Slider(value = scrub ?: fraction, onValueChange = { scrub = it },
            onValueChangeFinished = { scrub?.let { model.seek((it * duration).toLong()) }; scrub = null },
            enabled = duration > 0, modifier = Modifier.semanticsLabel("Playback position"))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Detail(timeLabel(scrub?.let { (it * duration).toLong() } ?: progress))
            Detail(timeLabel(duration))
        }
    }
}

@Composable private fun PlayButton(playing: Boolean, toggle: () -> Unit, primary: Boolean = false) {
    val glyph: @Composable (Boolean) -> Unit = { paused ->
        if (paused) PlayerGlyph(Glyph.Pause) else Icon(Icons.Default.PlayArrow, null)
    }
    val icon: @Composable () -> Unit = {
        if (LocalMotion.current) Crossfade(playing, animationSpec = tween(135), label = "Play pause", content = glyph) else glyph(playing)
    }
    val semantics = Modifier.semanticsLabel(if (playing) "Pause" else "Play")
    if (primary) FilledIconButton(onClick = toggle, modifier = semantics.size(60.dp), shape = CircleShape, content = icon)
    else IconButton(onClick = toggle, modifier = semantics, content = icon)
}

@Composable private fun SkipButton(forward: Boolean, click: () -> Unit, enabled: Boolean = true) {
    IconButton(onClick = click, enabled = enabled, modifier = Modifier.semanticsLabel(if (forward) "Next track" else "Previous track")) {
        val color = LocalContentColor.current
        Canvas(Modifier.size(22.dp)) {
            val sign = if (forward) 1 else -1
            val x = center.x
            val y = center.y
            val stroke = 2.dp.toPx()
            drawLine(color, Offset(x - sign * x * 0.55f, y * 0.45f), Offset(x + sign * x * 0.28f, y), stroke, StrokeCap.Round)
            drawLine(color, Offset(x + sign * x * 0.28f, y), Offset(x - sign * x * 0.55f, y * 1.55f), stroke, StrokeCap.Round)
            drawLine(color, Offset(x + sign * x * 0.54f, y * 0.45f), Offset(x + sign * x * 0.54f, y * 1.55f), stroke, StrokeCap.Round)
        }
    }
}
