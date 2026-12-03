package dev.undertone.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import dev.undertone.data.Track

@Composable internal fun MiniPlayer(playback: Playback, track: Track?, expand: () -> Unit, toggle: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, tonalElevation = 3.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).heightIn(min = 54.dp).clickable(onClickLabel = "Open now playing", onClick = expand).padding(horizontal = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(track?.artwork.orEmpty(), Modifier.size(42.dp), 7)
                TrackLabel(track?.title ?: playback.title, track?.artist ?: playback.artist, Modifier.weight(1f))
            }
            PlayButton(playback.playing, toggle)
        }
    }
}

@Composable internal fun NowPlaying(
    state: Playback, tracks: List<Track>, model: MusicViewModel, onClose: () -> Unit, onOptions: (Track) -> Unit
) {
    val track = tracks.firstOrNull { it.id == state.trackId }
    var scrub by remember(state.trackId) { mutableStateOf<Float?>(null) }
    val duration = state.duration.takeIf { it > 0 } ?: track?.durationMs ?: 0L
    val fraction = if (duration > 0) (state.position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Now playing", style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Close now playing") }
        }
        Cover(track?.artwork.orEmpty(), Modifier.widthIn(max = 380.dp).fillMaxWidth(0.83f).aspectRatio(1f), 18)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(track?.title ?: state.title, style = MaterialTheme.typography.headlineSmall)
                Detail(listOf(track?.artist ?: state.artist, track?.album.orEmpty()).filter(String::isNotBlank).joinToString(" · "))
            }
            track?.let {
                IconButton(onClick = { model.favorite(it.id) }) {
                    Icon(if (it.favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        if (it.favorite) "Remove from favorites" else "Add to favorites")
                }
            }
        }
        Slider(value = scrub ?: fraction, onValueChange = { scrub = it },
            onValueChangeFinished = { scrub?.let { model.seek((it * duration).toLong()) }; scrub = null },
            enabled = duration > 0, modifier = Modifier.semantics { contentDescription = "Playback position" })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Detail(timeLabel(scrub?.let { (it * duration).toLong() } ?: state.position))
            Detail(timeLabel(duration))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = model::shuffle, colors = ButtonDefaults.textButtonColors(
                contentColor = if (state.shuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)) {
                Text(if (state.shuffle) "Shuffle on" else "Shuffle")
            }
            SkipButton(false, model::previous)
            PlayButton(state.playing, model::toggle, primary = true)
            SkipButton(true, model::next, enabled = state.next)
            TextButton(onClick = model::repeat) {
                Text(when (state.repeat) {
                    Player.REPEAT_MODE_ONE -> "Repeat 1"
                    Player.REPEAT_MODE_ALL -> "Repeat all"
                    else -> "Repeat"
                })
            }
        }
        if (track != null) TextButton(onClick = { onOptions(track) }) { Text("Track details") }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth()) { SectionHeading("Playback queue") }
        val byId = remember(tracks) { tracks.associateBy(Track::id) }
        state.queue.forEachIndexed { index, id ->
            val item = byId[id] ?: return@forEachIndexed
            ListItem(
                headlineContent = { Text(item.title) },
                supportingContent = { Text(item.artist.ifBlank { "Unknown artist" }) },
                leadingContent = { Cover(item.artwork, Modifier.size(38.dp), 7) },
                trailingContent = { if (index == state.queueIndex) Text("Current", style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.clickable { model.jump(index) }
            )
        }
    }
}

@Composable private fun PlayButton(playing: Boolean, toggle: () -> Unit, primary: Boolean = false) {
    val icon: @Composable () -> Unit = {
        if (playing) {
            val color = LocalContentColor.current
            Canvas(Modifier.size(22.dp).semantics { contentDescription = "Pause" }) {
                listOf(0.35f, 0.65f).forEach {
                    drawLine(color, Offset(size.width * it, size.height * 0.2f),
                        Offset(size.width * it, size.height * 0.8f), 3.dp.toPx(), StrokeCap.Round)
                }
            }
        } else Icon(Icons.Default.PlayArrow, "Play")
    }
    if (primary) FilledIconButton(onClick = toggle, modifier = Modifier.size(56.dp), shape = CircleShape, content = icon)
    else IconButton(onClick = toggle, content = icon)
}

@Composable private fun SkipButton(forward: Boolean, click: () -> Unit, enabled: Boolean = true) {
    IconButton(onClick = click, enabled = enabled) {
        val color = LocalContentColor.current
        Canvas(Modifier.size(22.dp).semantics { contentDescription = if (forward) "Next track" else "Previous track" }) {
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
