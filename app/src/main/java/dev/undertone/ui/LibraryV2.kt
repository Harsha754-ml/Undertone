package dev.undertone.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.undertone.core.normalized
import dev.undertone.data.Preferences
import dev.undertone.data.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private enum class Group(val label: String) {
    Songs("Songs"), Albums("Albums"), Artists("Artists"), Folders("Folders"), Favorites("Favorites"),
    Movies("Movies"), Composers("Composers"), Languages("Languages");

    fun label(track: Track) = when (this) {
        Albums -> track.album.ifBlank { "Unknown album" }
        Artists -> track.artist.ifBlank { "Unknown artist" }
        Folders -> track.folder.trimEnd('/').ifBlank { "Imported audio" }
        Movies -> track.movie.ifBlank { "Unknown movie" }
        Composers -> track.composer.ifBlank { "Unknown composer" }
        Languages -> track.language.ifBlank { "Unknown language" }
        else -> ""
    }
}

private data class LibraryList(val tracks: List<Track> = emptyList(), val groups: Map<String, List<Track>> = emptyMap())

@Composable internal fun LibraryScreen(
    tracks: List<Track>, prefs: Preferences, model: MusicViewModel, import: () -> Unit, scan: () -> Unit,
    playlists: () -> Unit, options: (Track) -> Unit, modifier: Modifier
) {
    var mode by rememberSaveable { mutableStateOf(Group.Songs) }
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var addToPlaylist by remember { mutableStateOf(false) }
    val lists by model.playlists.collectAsStateWithLifecycle()
    val result by produceState(LibraryList(), tracks, prefs.sort, mode, group, query) {
        value = withContext(Dispatchers.Default) {
            val search = normalized(query)
            val calculation = currentCoroutineContext()
            val filtered = tracks.filter { track ->
                calculation.ensureActive()
                (mode != Group.Favorites || track.favorite) &&
                    (search.isBlank() || listOf(track.title, track.artist, track.album, track.folder, track.language)
                        .any { search in normalized(it) })
            }
            val sorted = when (prefs.sort) {
                "Title" -> filtered.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, Track::title))
                "Artist" -> filtered.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, Track::artist)
                    .thenBy(String.CASE_INSENSITIVE_ORDER, Track::title))
                "Recently played" -> filtered.sortedByDescending(Track::playedAt)
                else -> filtered
            }
            if (mode == Group.Songs || mode == Group.Favorites) LibraryList(sorted)
            else {
                val byGroup = sorted.groupBy(mode::label)
                if (group == null) LibraryList(groups = byGroup) else LibraryList(byGroup[group].orEmpty())
            }
        }
    }
    val grid = group == null && mode in setOf(Group.Albums, Group.Artists, Group.Folders) && prefs.albumLayout == "Grid"
    fun switch(next: Group) { mode = next; group = null; selected = emptySet(); selectionMode = false }
    LazyVerticalGrid(
        columns = if (grid) GridCells.Adaptive(118.dp) else GridCells.Fixed(1), modifier = modifier,
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = import) { Text("Import audio") }
                OutlinedButton(onClick = scan) { Text("Scan device") }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(),
                singleLine = true, leadingIcon = { Icon(Icons.Default.Search, null) }, label = { Text("Filter library") })
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(Group.entries) { value ->
                    FilterChip(mode == value, { switch(value) }, label = { Text(value.label) })
                }
                item { AssistChip(onClick = playlists, label = { Text("Playlists") }) }
            }
        }
        if (group != null) item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                TextButton(onClick = { switch(mode) }) { Text("All ${mode.label.lowercase()}") }
                SectionHeading(group.orEmpty())
            }
        }
        if (result.tracks.isEmpty() && result.groups.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Detail(when {
                query.isNotBlank() -> "No tracks match this filter."
                mode == Group.Favorites -> "Tracks you favorite will appear here."
                else -> "Import audio or scan the device to fill your library."
            })
        }
        if (result.tracks.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Detail(if (selectionMode) "${selected.size} selected" else "${trackCount(result.tracks.size)} · ${prefs.sort}")
                TextButton(onClick = { selectionMode = !selectionMode; selected = emptySet() }) {
                    Text(if (selectionMode) "Done" else "Select")
                }
            }
        }
        if (selectionMode && selected.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { model.favoriteTracks(selected); selected = emptySet(); selectionMode = false }) { Text("Favorite") }
                OutlinedButton(onClick = { addToPlaylist = true }, enabled = lists.isNotEmpty()) { Text("Add to playlist") }
            }
        }
        items(result.groups.entries.toList(), key = { "group:${it.key}" }) { (key, value) ->
            if (grid) Surface(shape = MaterialTheme.shapes.medium, onClick = { group = key }) {
                Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Cover(value.firstOrNull { it.artwork.isNotBlank() }?.artwork.orEmpty(),
                        Modifier.fillMaxWidth().aspectRatio(1f), 12)
                    TrackLabel(key, trackCount(value.size), Modifier.padding(horizontal = 4.dp))
                }
            } else ListItem(headlineContent = { Text(key) }, supportingContent = { Text(trackCount(value.size)) },
                leadingContent = { Cover(value.firstOrNull { it.artwork.isNotBlank() }?.artwork.orEmpty(), Modifier.size(44.dp)) },
                modifier = Modifier.clickable { group = key })
        }
        items(result.tracks, key = { "track:${it.id}" }) { track ->
            if (selectionMode) {
                fun toggle() { selected = if (track.id in selected) selected - track.id else selected + track.id }
                ListItem(headlineContent = { Text(track.title) }, supportingContent = { Text(track.artist) },
                    leadingContent = { Checkbox(track.id in selected, onCheckedChange = { toggle() }) },
                    modifier = Modifier.clickable { toggle() })
            } else TrackRow(track, { model.play(track, result.tracks) }, { options(track) })
        }
    }
    if (addToPlaylist) AlertDialog(onDismissRequest = { addToPlaylist = false }, title = { Text("Add selected tracks") },
        text = {
            androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 320.dp)) {
                items(lists, key = { it.id }) { list ->
                    TextButton(onClick = {
                        model.addTracksToPlaylist(list.id, tracks.filter { it.id in selected })
                        selected = emptySet()
                        selectionMode = false
                        addToPlaylist = false
                    }) { Text(list.name) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { addToPlaylist = false }) { Text("Cancel") } })
}
