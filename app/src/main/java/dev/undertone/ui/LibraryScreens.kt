package dev.undertone.ui

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import dev.undertone.data.Track
import dev.undertone.network.httpsUrl

private enum class ViewBy(val display: String) {
    Songs("Songs"), Albums("Albums"), Artists("Artists"), Movies("Movies"), Composers("Composers"),
    Languages("Languages"), Folders("Folders"), Favorites("Favorites"), Playlists("Playlists");

    fun key(track: Track) = when (this) {
        Albums -> track.album
        Artists -> track.artist
        Movies -> track.movie
        Composers -> track.composer
        Languages -> track.language
        Folders -> if (track.uri.startsWith("file:")) "Imported audio" else track.folder.ifBlank { "Device music" }
        else -> ""
    }
}

@Composable internal fun LibraryScreen(
    tracks: List<Track>, model: MusicViewModel, importing: Boolean, import: () -> Unit, scan: () -> Unit,
    options: (Track) -> Unit, modifier: Modifier
) {
    val playlists by model.playlists.collectAsStateWithLifecycle()
    val entries by model.playlistEntries.collectAsStateWithLifecycle()
    var view by rememberSaveable { mutableStateOf(ViewBy.Songs) }
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    var playlist by rememberSaveable { mutableStateOf<Long?>(null) }
    var create by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf<Long?>(null) }
    val grouped = remember(view, tracks) {
        tracks.groupBy { view.key(it).ifBlank { "Unknown ${view.display.lowercase().removeSuffix("s")}" } }.toSortedMap(String.CASE_INSENSITIVE_ORDER)
    }
    val visible = when (view) {
        ViewBy.Songs -> tracks
        ViewBy.Favorites -> tracks.filter(Track::favorite)
        ViewBy.Playlists -> playlist?.let { id ->
            val byId = tracks.associateBy(Track::id)
            entries.filter { it.playlistId == id }.mapNotNull { byId[it.trackId] }
        }.orEmpty()
        else -> grouped[group].orEmpty()
    }
    LazyColumn(modifier, contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = import, enabled = !importing) {
                    Icon(Icons.Default.Add, null); Spacer(Modifier.width(7.dp)); Text(if (importing) "Importing…" else "Import audio")
                }
                TextButton(onClick = scan) { Text("Scan device") }
            }
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ViewBy.entries) { value ->
                    FilterChip(view == value, { view = value; group = null; playlist = null }, label = { Text(value.display) })
                }
            }
        }
        if (view == ViewBy.Playlists) {
            if (playlist == null) {
                item { OutlinedButton(onClick = { create = true }) { Text("New playlist") } }
                items(playlists, key = { it.id }) { list ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        ListItem(headlineContent = { Text(list.name) },
                            supportingContent = { Text("${entries.count { it.playlistId == list.id }} tracks") },
                            modifier = Modifier.weight(1f).clickable { playlist = list.id })
                        TextButton(onClick = { remove = list.id }) { Text("Delete") }
                    }
                    HorizontalDivider()
                }
                if (playlists.isEmpty()) item { Detail("Create a playlist, then add songs from their track options.") }
            } else {
                item { TextButton(onClick = { playlist = null }) { Text("All playlists") } }
                item { SectionHeading(playlists.firstOrNull { it.id == playlist }?.name.orEmpty()) }
                if (visible.isEmpty()) item { Detail("This playlist is empty.") }
            }
        } else if (view != ViewBy.Songs && view != ViewBy.Favorites && group == null) {
            items(grouped.keys.toList()) { name ->
                ListItem(headlineContent = { Text(name) }, supportingContent = { Text("${grouped.getValue(name).size} tracks") },
                    modifier = Modifier.clickable { group = name })
                HorizontalDivider()
            }
        } else {
            if (group != null) {
                item { TextButton(onClick = { group = null }) { Text("All ${view.display.lowercase()}") } }
                item { SectionHeading(group.orEmpty()) }
            }
            if (visible.isEmpty()) item {
                if (view == ViewBy.Favorites) Detail("Tracks you favorite will appear here.")
                else Detail("Import audio or scan for music already on your phone.")
            }
        }
        if (view == ViewBy.Playlists && playlist != null && visible.isNotEmpty()) item {
            Button(onClick = { model.play(visible.first(), visible) }) { Text("Play playlist") }
        }
        items(visible, key = { it.id }) { track ->
            TrackRow(track, { model.play(track, visible) }, { options(track) })
            playlist?.let { id ->
                TextButton(onClick = { model.removeFromPlaylist(id, track.id) }) { Text("Remove from playlist") }
            }
        }
    }
    if (create) {
        var name by rememberSaveable { mutableStateOf("") }
        AlertDialog(onDismissRequest = { create = false }, title = { Text("New playlist") },
            text = { OutlinedTextField(name, { name = it.take(100) }, label = { Text("Playlist name") }, singleLine = true) },
            confirmButton = { TextButton(onClick = { model.createPlaylist(name); create = false }, enabled = name.isNotBlank()) { Text("Create") } },
            dismissButton = { TextButton(onClick = { create = false }) { Text("Cancel") } })
    }
    remove?.let { id ->
        AlertDialog(onDismissRequest = { remove = null }, title = { Text("Delete playlist?") },
            text = { Text("The audio files stay in your library.") },
            confirmButton = { TextButton(onClick = { model.deletePlaylist(id); remove = null }) { Text("Delete playlist") } },
            dismissButton = { TextButton(onClick = { remove = null }) { Text("Cancel") } })
    }
}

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

@Composable internal fun DownloadsScreen(model: MusicViewModel, modifier: Modifier) {
    val jobs by model.downloads.collectAsStateWithLifecycle()
    val prefs by model.settings.collectAsStateWithLifecycle()
    var direct by remember { mutableStateOf(false) }
    LazyColumn(modifier, contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Button(onClick = { direct = true }) { Text("Download from link") }
        }
        if (jobs.isEmpty()) item { SectionHeading("No downloads", "Music you save from an authorized source appears here.") }
        items(jobs, key = { it.id.toString() }) { job ->
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TrackLabel(job.title, job.source)
                    val status = when (job.state) {
                        WorkInfo.State.RUNNING -> if (job.progress >= 0) "Downloading · ${job.progress}%" else "Downloading"
                        WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> if (prefs.wifiOnly) "Queued · unmetered network required" else "Queued"
                        WorkInfo.State.SUCCEEDED -> job.message.ifBlank { "Saved to your library" }
                        WorkInfo.State.FAILED -> job.message.ifBlank { "Download failed" }
                        WorkInfo.State.CANCELLED -> "Cancelled"
                    }
                    Detail(status)
                    if (job.state == WorkInfo.State.RUNNING) {
                        if (job.progress >= 0) LinearProgressIndicator(progress = { job.progress / 100f }, modifier = Modifier.fillMaxWidth())
                        else LinearProgressIndicator(Modifier.fillMaxWidth())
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
    if (direct) DirectLinkDialog({ direct = false }, { model.direct(it); direct = false })
}

@Composable internal fun DirectLinkDialog(
    onDismiss: () -> Unit, onSubmit: (String) -> Unit,
    description: String = "Download an audio file from an HTTPS link you are authorized to use."
) {
    var value by rememberSaveable { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Download audio") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Detail(description)
                OutlinedTextField(value, { value = it.take(1800) }, label = { Text("HTTPS audio URL") }, singleLine = true)
            }
        },
        confirmButton = { Button(onClick = { onSubmit(value) }, enabled = httpsUrl(value) != null) { Text("Queue download") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}
