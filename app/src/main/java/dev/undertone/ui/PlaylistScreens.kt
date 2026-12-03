package dev.undertone.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.undertone.core.searchRank
import dev.undertone.data.Track
import dev.undertone.data.UnresolvedSong
import dev.undertone.transfer.TransferState
import dev.undertone.transfer.TransferViewModel

@Composable internal fun TransferScreen(model: TransferViewModel, openPlaylist: (Long) -> Unit, modifier: Modifier) {
    val state by model.state.collectAsStateWithLifecycle()
    val error by model.errorNotice.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::read) }
    var reviewing by remember { mutableStateOf<Int?>(null) }
    val choose = { picker.launch(arrayOf("*/*")) }
    val review = state as? TransferState.Review
    val summary = remember(review?.matches) {
        val rows = review?.matches.orEmpty()
        rows.mapNotNull { it.track?.id }.distinct().size to rows.count { it.track == null }
    }
    Column(modifier) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (val phase = state) {
                TransferState.Idle -> {
                    item { Text("Bring a playlist over", style = MaterialTheme.typography.displaySmall) }
                    item { Detail("Choose a Spotify data export, TuneMyMusic CSV, TXT, JSON, M3U, or PLS file. Undertone checks it against music on this device.") }
                    item { Button(onClick = choose) { Text("Choose playlist file") } }
                    item { Detail("Playlist files carry track information. Unresolved tracks are saved so you can add their audio later.") }
                }
                TransferState.Reading -> {
                    item { SectionHeading("Reading playlist") }
                    item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                }
                is TransferState.Choose -> {
                    item { SectionHeading("Choose a playlist", "This file contains ${phase.playlists.size} music playlists.") }
                    itemsIndexed(phase.playlists, key = { i, _ -> i }) { index, playlist ->
                        ListItem(headlineContent = { Text(playlist.name) },
                            supportingContent = { Text(trackCount(playlist.songs.size)) },
                            modifier = Modifier.clickable { model.choose(index) })
                        HorizontalDivider()
                    }
                }
                is TransferState.Error -> {
                    item { SectionHeading("Could not import the playlist", phase.message) }
                    item { Button(onClick = choose) { Text("Choose another file") } }
                }
                is TransferState.Review -> {
                    item {
                        OutlinedTextField(phase.name, model::rename, Modifier.fillMaxWidth(),
                            singleLine = true, enabled = !phase.saving, label = { Text("Playlist name") })
                    }
                    item { SectionHeading("Review matches", "${summary.first} ready · ${summary.second} unresolved") }
                    if (error != null) item { Detail(error.orEmpty()) }
                    itemsIndexed(phase.matches, key = { i, _ -> i }) { i, row ->
                        ListItem(
                            headlineContent = { Text(row.song.title) },
                            supportingContent = {
                                Text(listOf(row.song.artist, if (row.track == null) row.confidence.label else "Matched · ${row.confidence.label}")
                                    .filter(String::isNotBlank).joinToString(" · "))
                            },
                            trailingContent = if (row.candidates.isNotEmpty()) {
                                { TextButton(onClick = { reviewing = i }, enabled = !phase.saving) { Text("Review") } }
                            } else null
                        )
                        HorizontalDivider()
                    }
                }
                is TransferState.Saved -> {
                    item { SectionHeading("Playlist saved", "${phase.name} · ${phase.matched} ready · ${phase.unresolved} unresolved") }
                    item { Button(onClick = { openPlaylist(phase.id) }) { Text("Open playlist") } }
                    item { TextButton(onClick = model::reset) { Text("Transfer another playlist") } }
                }
            }
        }
        if (review != null) Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = choose, enabled = !review.saving) { Text("Choose another") }
                Button(onClick = model::save, enabled = review.name.isNotBlank() && !review.saving) {
                    Text(if (review.saving) "Saving…" else "Save playlist")
                }
            }
        }
    }
    val index = reviewing
    val item = index?.let { review?.matches?.getOrNull(it) }
    if (index != null && item != null) {
        AlertDialog(onDismissRequest = { reviewing = null }, title = { Text(item.song.title) },
            text = {
                LazyColumn(Modifier.heightIn(max = 340.dp)) {
                    items(item.candidates, key = Track::id) { track ->
                        ListItem(
                            headlineContent = { Text(track.title) },
                            supportingContent = { Text(listOf(track.artist, track.album).filter(String::isNotBlank).joinToString(" · ")) },
                            trailingContent = { if (item.track?.id == track.id) Text("Selected") },
                            modifier = Modifier.clickable { model.select(index, track.id); reviewing = null }
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { model.select(index, null); reviewing = null }) { Text("Leave unresolved") } },
            dismissButton = { TextButton(onClick = { reviewing = null }) { Text("Close") } })
    }
}

@Composable internal fun PlaylistsScreen(
    library: List<Track>, model: MusicViewModel, opened: Long?, open: (Long?) -> Unit,
    transfer: () -> Unit, search: (String) -> Unit, options: (Track) -> Unit, modifier: Modifier
) {
    val playlists by model.playlists.collectAsStateWithLifecycle()
    val entries by model.playlistEntries.collectAsStateWithLifecycle()
    val unresolved by model.unresolved.collectAsStateWithLifecycle()
    val byId = remember(library) { library.associateBy(Track::id) }
    val entryCounts = remember(entries) { entries.groupingBy { it.playlistId }.eachCount() }
    val missingCounts = remember(unresolved) { unresolved.groupingBy { it.playlistId }.eachCount() }
    val selection = playlists.firstOrNull { it.id == opened }
    val tracks = remember(opened, byId, entries) {
        if (opened == null) emptyList() else entries.asSequence().filter { it.playlistId == opened }
            .mapNotNull { byId[it.trackId] }.toList()
    }
    val missing = remember(opened, unresolved) { if (opened == null) emptyList() else unresolved.filter { it.playlistId == opened } }
    var create by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    var link by remember { mutableStateOf<UnresolvedSong?>(null) }
    LazyColumn(modifier, contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (opened == null || selection == null) {
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = transfer) { Text("Transfer playlist") }
                    OutlinedButton(onClick = { create = true }) { Text("New playlist") }
                }
            }
            if (playlists.isEmpty()) item { Detail("Create a playlist or bring one over from an export file.") }
            items(playlists, key = { it.id }) { playlist ->
                ListItem(headlineContent = { Text(playlist.name) },
                    supportingContent = {
                        val count = entryCounts[playlist.id] ?: 0
                        val pending = missingCounts[playlist.id] ?: 0
                        Text(trackCount(count) + if (pending > 0) " · $pending unresolved" else "")
                    },
                    leadingContent = { PlayerGlyph(Glyph.Queue) },
                    modifier = Modifier.clickable { open(playlist.id) })
                HorizontalDivider()
            }
        } else {
            item {
                TextButton(onClick = { open(null) }) { Text("All playlists") }
                Text(selection.name, style = MaterialTheme.typography.displaySmall)
                Detail(trackCount(tracks.size) + if (missing.isEmpty()) "" else " · ${missing.size} unresolved")
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { model.play(tracks.first(), tracks) }, enabled = tracks.isNotEmpty()) { Text("Play playlist") }
                    TextButton(onClick = { delete = true }) { Text("Delete playlist") }
                }
            }
            items(tracks, key = Track::id) { track ->
                TrackRow(track, { model.play(track, tracks) }, { options(track) })
                TextButton(onClick = { model.removeFromPlaylist(selection.id, track.id) }) { Text("Remove from playlist") }
            }
            if (missing.isNotEmpty()) {
                item {
                    SectionHeading("Unresolved tracks", "Link audio from your library or search for available sources.")
                    OutlinedButton(onClick = { model.retryPlaylistMatches(selection.id) }) { Text("Check library again") }
                }
                items(missing, key = { "unresolved:${it.position}" }) { song ->
                    ListItem(headlineContent = { Text(song.title) },
                        supportingContent = { Text(song.artist.ifBlank { "Unresolved" }) },
                        trailingContent = { TextButton(onClick = { link = song }) { Text("Link") } })
                    HorizontalDivider()
                }
            }
        }
    }
    if (create) {
        var name by rememberSaveable { mutableStateOf("") }
        AlertDialog(onDismissRequest = { create = false }, title = { Text("New playlist") },
            text = { OutlinedTextField(name, { name = it.take(120) }, label = { Text("Playlist name") }, singleLine = true) },
            confirmButton = { TextButton(onClick = { model.createPlaylist(name); create = false }, enabled = name.isNotBlank()) { Text("Create") } },
            dismissButton = { TextButton(onClick = { create = false }) { Text("Cancel") } })
    }
    if (delete && selection != null) AlertDialog(onDismissRequest = { delete = false }, title = { Text("Delete playlist?") },
        text = { Text("The audio files stay in your library.") },
        confirmButton = { TextButton(onClick = { model.deletePlaylist(selection.id); delete = false; open(null) }) { Text("Delete playlist") } },
        dismissButton = { TextButton(onClick = { delete = false }) { Text("Cancel") } })
    link?.let { song ->
        var query by rememberSaveable(song.position) { mutableStateOf(song.title) }
        val candidates = remember(library, query) {
            library.asSequence().map { it to searchRank(query, it.title, it.artist, it.album) }
                .filter { it.second > 0 }.sortedByDescending { it.second }.take(30).map { it.first }.toList()
        }
        AlertDialog(onDismissRequest = { link = null }, title = { Text("Link ${song.title}") },
            text = {
                Column {
                    OutlinedTextField(query, { query = it }, label = { Text("Find local audio") }, singleLine = true)
                    LazyColumn(Modifier.heightIn(max = 280.dp)) {
                        if (candidates.isEmpty()) item { Detail("No local results.") }
                        items(candidates, key = Track::id) { track ->
                            ListItem(headlineContent = { Text(track.title) }, supportingContent = { Text(track.artist) },
                                modifier = Modifier.clickable { model.resolvePlaylistSong(song, track); link = null })
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { link = null; search(listOf(song.title, song.artist).filter(String::isNotBlank).joinToString(" ")) }) {
                Text("Go to search")
            } },
            dismissButton = { TextButton(onClick = { link = null }) { Text("Close") } })
    }
}
