package dev.undertone.ui

import android.text.format.Formatter
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import dev.undertone.data.Track
import dev.undertone.data.ImportStage
import dev.undertone.network.httpsUrl

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun TrackOptions(track: Track, model: MusicViewModel, onDismiss: () -> Unit) {
    val playlists by model.playlists.collectAsStateWithLifecycle()
    val tracks by model.tracks.collectAsStateWithLifecycle()
    val current = tracks.firstOrNull { it.id == track.id } ?: track
    val context = LocalContext.current
    var edit by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 22.dp, end = 22.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)) {
            SectionHeading(current.title, current.artist)
            Detail(listOf(current.format.uppercase(), timeLabel(current.durationMs),
                Formatter.formatShortFileSize(context, current.size),
                current.bitrate.takeIf { it > 0 }?.let { "${it / 1000} kbps" }.orEmpty()).filter(String::isNotBlank).joinToString(" · "))
            if (edit) {
                var draft by remember(current.id) { mutableStateOf(current) }
                TrackField("Title", draft.title) { draft = draft.copy(title = it) }
                TrackField("Artist", draft.artist) { draft = draft.copy(artist = it) }
                TrackField("Album", draft.album) { draft = draft.copy(album = it) }
                TrackField("Movie", draft.movie) { draft = draft.copy(movie = it) }
                TrackField("Composer", draft.composer) { draft = draft.copy(composer = it) }
                TrackField("Language", draft.language) { draft = draft.copy(language = it) }
                TrackField("Year", draft.year) { draft = draft.copy(year = it) }
                TrackField("Genre", draft.genre) { draft = draft.copy(genre = it) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { model.edit(draft); edit = false }, enabled = draft.title.isNotBlank()) { Text("Save metadata") }
                    TextButton(onClick = { edit = false }) { Text("Cancel") }
                }
            } else {
                TextButton(onClick = { model.favorite(track.id) }) { Text(if (current.favorite) "Remove from favorites" else "Add to favorites") }
                TextButton(onClick = { model.enqueue(current); onDismiss() }) { Text("Add to playback queue") }
                TextButton(onClick = { edit = true }) { Text("Edit metadata") }
                if (playlists.isNotEmpty()) {
                    HorizontalDivider()
                    Text("Add to playlist", style = MaterialTheme.typography.titleMedium)
                    playlists.forEach { item ->
                        TextButton(onClick = { model.addToPlaylist(item.id, current); onDismiss() }) { Text(item.name) }
                    }
                }
            }
        }
    }
}

@Composable private fun TrackField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value, { onChange(it.take(200)) }, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true)
}

@Composable internal fun DownloadsScreen(model: MusicViewModel, importAudio: () -> Unit, modifier: Modifier) {
    val jobs by model.downloads.collectAsStateWithLifecycle()
    val imports by model.imports.state.collectAsStateWithLifecycle()
    val sharedLink by model.sharedLink.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var direct by remember { mutableStateOf(false) }
    LazyColumn(modifier, contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = importAudio) { Text("Import audio") }
                OutlinedButton(onClick = { direct = true }) { Text("Download from link") }
            }
        }
        if (imports.isNotEmpty()) item { SectionHeading("File imports") }
        items(imports, key = { "import:${it.uri}" }) { job ->
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                TrackLabel(job.name, when (job.stage) {
                    ImportStage.Queued -> "Queued"
                    ImportStage.Importing -> if (job.progress < 0) "Importing" else "Importing · ${job.progress}%"
                    ImportStage.Saved -> "Ready in your library"
                    ImportStage.Failed -> job.message
                })
                if (job.stage == ImportStage.Importing) TransferProgress(job.progress)
                if (job.stage == ImportStage.Failed) TextButton(onClick = { model.importFiles(listOf(job.uri)) }) { Text("Retry import") }
                if (job.stage == ImportStage.Saved) TextButton(onClick = { model.playTrack(job.trackId) }) { Text("Play offline") }
                HorizontalDivider()
            }
        }
        if (jobs.isEmpty() && imports.isEmpty()) item {
            SectionHeading("Nothing in the queue", "Import audio or use a link from a source that allows downloads.")
        }
        if (jobs.isNotEmpty()) item { SectionHeading("Downloads") }
        items(jobs, key = { it.id.toString() }) { job ->
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TrackLabel(job.title, job.source)
                    val status = when (job.state) {
                        WorkInfo.State.RUNNING -> when {
                            job.validating -> "Verifying audio"
                            job.engine.isBlank() -> "Preparing download"
                            job.progress >= 0 -> "Downloading · ${job.progress}%"
                            else -> "Downloading"
                        }
                        WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> when {
                            job.attempts > 0 -> "Waiting to retry"
                            job.unmetered -> "Queued · unmetered network required"
                            else -> "Queued"
                        }
                        WorkInfo.State.SUCCEEDED -> job.message.ifBlank { "Saved to your library" }
                        WorkInfo.State.FAILED -> job.message.ifBlank { "Download failed" }
                        WorkInfo.State.CANCELLED -> "Cancelled"
                    }
                    Detail(status)
                    if (job.state == WorkInfo.State.RUNNING) {
                        TransferProgress(job.progress)
                        if (!job.validating && job.bytes > 0) {
                            val received = Formatter.formatShortFileSize(context, job.bytes)
                            val size = if (job.total > 0) "$received / ${Formatter.formatShortFileSize(context, job.total)}" else received
                            val speed = job.speed.takeIf { it > 0 }?.let { "${Formatter.formatShortFileSize(context, it)}/s" }
                            val remaining = if (job.speed > 0 && job.total > job.bytes) {
                                timeLabel((job.total - job.bytes) * 1_000L / job.speed) + " left"
                            } else null
                            Detail(listOfNotNull(size, speed, remaining).joinToString(" · "))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (job.state.isFinished && job.state != WorkInfo.State.SUCCEEDED) TextButton(onClick = { model.retry(job.id) }) { Text("Retry") }
                        if (!job.state.isFinished) TextButton(onClick = { model.cancel(job.id) }) { Text("Cancel") }
                        if (job.trackId.isNotBlank()) TextButton(onClick = { model.playTrack(job.trackId) }) { Text("Play offline") }
                    }
                }
            }
        }
    }
    if (direct || sharedLink != null) {
        val close = { direct = false; model.clearSharedLink() }
        key(sharedLink) {
            DirectLinkDialog(close, { model.direct(it); close() }, initial = sharedLink.orEmpty())
        }
    }
}

@Composable private fun TransferProgress(percent: Int) {
    if (percent >= 0) {
        val progress = androidx.compose.animation.core.animateFloatAsState(percent / 100f,
            if (LocalMotion.current) androidx.compose.animation.core.tween(180) else androidx.compose.animation.core.snap(),
            label = "Transfer progress")
        LinearProgressIndicator(progress = { progress.value }, modifier = Modifier.fillMaxWidth())
    } else if (LocalMotion.current) LinearProgressIndicator(Modifier.fillMaxWidth())
    else LinearProgressIndicator(progress = { 0f }, modifier = Modifier.fillMaxWidth())
}

@Composable internal fun DirectLinkDialog(
    onDismiss: () -> Unit, onSubmit: (String) -> Unit,
    description: String = "Use a direct HTTPS link to audio you are authorized to download.",
    initial: String = ""
) {
    var value by rememberSaveable { mutableStateOf(initial) }
    val url = httpsUrl(value)
    val serviceLink = url?.let { target ->
        val hosts = listOf("spotify.com", "youtube.com", "youtu.be", "music.apple.com", "music.amazon.com",
            "tidal.com", "deezer.com", "soundcloud.com", "tunemymusic.com")
        hosts.any { target.host == it || target.host.endsWith(".$it") }
    } == true
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Download audio") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Detail(if (serviceLink) "This service link opens a song, album, or playlist. Use a playlist export for transfer or search Undertone for an authorized audio source." else description)
                OutlinedTextField(value, { value = it.take(1800) }, label = { Text("HTTPS audio URL") }, singleLine = true)
            }
        },
        confirmButton = { Button(onClick = { onSubmit(value) }, enabled = url != null && !serviceLink) { Text("Queue download") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}
