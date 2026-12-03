package dev.undertone.ui

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.undertone.core.Recording
import dev.undertone.core.SourceResult
import dev.undertone.core.searchRank
import dev.undertone.core.Discovery
import dev.undertone.data.Track
import dev.undertone.network.CATALOG
import dev.undertone.network.JAMENDO
import dev.undertone.network.httpsUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

@Composable internal fun SearchScreen(
    query: String, updateQuery: (String) -> Unit, model: MusicViewModel,
    tracks: List<Track>, options: (Track) -> Unit, modifier: Modifier
) {
    val latest by model.search.collectAsStateWithLifecycle()
    val result = if (latest.query == query.trim()) latest else OnlineSearch()
    val recent by model.recent.collectAsStateWithLifecycle()
    val keyboard = LocalSoftwareKeyboardController.current
    var language by rememberSaveable { mutableStateOf("All") }
    var provider by rememberSaveable { mutableStateOf("All sources") }
    var downloadable by rememberSaveable { mutableStateOf(false) }
    var versions by remember { mutableStateOf<Recording?>(null) }
    val visible by produceState(emptyList<Track>(), tracks, query, language) {
        value = if (query.isBlank()) emptyList() else withContext(Dispatchers.Default) {
            tracks.asSequence().filter { language == "All" || it.language.equals(language, true) }
                .map {
                    coroutineContext.ensureActive()
                    it to searchRank(query, it.title, it.artist, it.album, it.movie, it.composer, it.language)
                }
                .filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }.take(25).toList()
        }
    }
    val languages = remember(tracks, result.items) {
        (tracks.map { it.language } + result.items.map { it.recording.language }).filter(String::isNotBlank).distinct().sorted()
    }
    val providers = remember(result.items) { result.items.map(SourceResult::provider).distinct().sorted() }
    fun search(value: String) {
        keyboard?.hide()
        model.search(value)
    }
    LazyColumn(modifier, contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            OutlinedTextField(query, { updateQuery(it); model.searchIfEmpty(it) }, Modifier.fillMaxWidth(),
                label = { Text("Song, artist, album or movie") }, singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { if (query.isNotBlank()) search(query) }),
                trailingIcon = { IconButton(onClick = { search(query) }, enabled = query.isNotBlank()) {
                    Icon(Icons.Default.Search, "Search online")
                } })
        }
        if (languages.isNotEmpty()) item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf("All") + languages) { value ->
                    FilterChip(language == value, { language = value }, label = { Text(value) })
                }
            }
        }
        if (query.isBlank()) {
            if (recent.isEmpty()) item { Detail("Search your library or submit a query to look up music online.") }
            else {
                item { SectionHeading("Recent searches") }
                items(recent) { value ->
                    TextButton(onClick = { updateQuery(value); search(value) }) { Text(value) }
                }
            }
        } else {
            item { SectionHeading("On this device") }
            if (visible.isEmpty()) item { Detail("No local matches.") }
            items(visible, key = { it.id }) { track -> TrackRow(track, { model.play(track, visible) }, { options(track) }) }
            item { SectionHeading("Online") }
            if (result.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (result.info.isNotBlank()) item { Detail(result.info) }
            if (providers.isNotEmpty()) item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { FilterChip(downloadable, { downloadable = !downloadable }, label = { Text("Downloadable") }) }
                    items(listOf("All sources") + providers) { value ->
                        FilterChip(provider == value, { provider = value }, label = { Text(value) })
                    }
                }
            }
            val online = result.items.filter {
                (language == "All" || it.recording.language.equals(language, true)) &&
                    (provider !in providers || it.provider == provider) && (!downloadable || it.resource.isNotBlank())
            }
            if (!result.loading && result.items.isNotEmpty() && online.isEmpty()) item { Detail("No online results match these filters.") }
            if (!result.loading && result.items.isEmpty() && result.info.isBlank()) item { Detail("Submit your query to search online.") }
            items(online, key = { "${it.provider}:${it.resource.ifBlank { it.external }}" }) { source ->
                SourceCard(source, model, versions = { versions = source.recording })
            }
        }
    }
    versions?.let { recording -> VersionsDialog(recording, model) { versions = null } }
}

private fun MusicViewModel.searchIfEmpty(query: String) {
    if (query.isBlank()) search("")
}

@Composable internal fun SourceCard(source: SourceResult, model: MusicViewModel, versions: (() -> Unit)? = null) {
    val context = LocalContext.current
    val preview by model.previewing.collectAsStateWithLifecycle()
    var quality by rememberSaveable(source.recording.title, source.resource) { mutableStateOf(false) }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Cover(source.artwork, Modifier.size(48.dp), 8)
                TrackLabel(source.recording.title, source.recording.artist, Modifier.weight(1f))
            }
            Detail(listOf(source.provider, source.recording.language, source.recording.album, when {
                source.resource.isNotBlank() -> "Download available"
                httpsUrl(source.preview) != null -> "Preview only"
                else -> "External listing"
            }).filter(String::isNotBlank).joinToString(" · "))
            val details = listOf(source.recording.year, source.recording.durationMs.takeIf { it > 0 }?.let(::timeLabel).orEmpty(),
                source.quality.takeIf { source.provider != JAMENDO }.orEmpty()).filter(String::isNotBlank)
            if (details.isNotEmpty()) Detail(details.joinToString(" · "))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (source.resource.isNotBlank()) Button(onClick = {
                    if (source.provider == JAMENDO) quality = true else model.download(source, source.recording)
                }) { Text("Download") }
                if (httpsUrl(source.preview) != null) TextButton(onClick = { model.preview(source.preview) }) {
                    Text(if (preview == source.preview) "Stop" else "Preview")
                }
                if (httpsUrl(source.external) != null) TextButton(onClick = { openExternal(context, source.external, model) }) { Text("Open") }
                if (versions != null && source.provider == CATALOG && source.recording.mbid.isNotBlank()) {
                    TextButton(onClick = versions) { Text("Versions") }
                }
            }
        }
    }
    if (quality) AlertDialog(onDismissRequest = { quality = false }, title = { Text("Download format") },
        text = {
            Column {
                Detail("Choose a format. Undertone checks that the provider returns the selected format.")
                TextButton(onClick = { model.download(source, source.recording, "flac"); quality = false }) { Text("FLAC") }
                TextButton(onClick = { model.download(source, source.recording, "mp32"); quality = false }) { Text("MP3") }
            }
        },
        confirmButton = { TextButton(onClick = { quality = false }) { Text("Cancel") } }
    )
}

@Composable private fun VersionsDialog(seed: Recording, model: MusicViewModel, close: () -> Unit) {
    var discovery by remember(seed) { mutableStateOf<Discovery?>(null) }
    var selected by remember(seed) { mutableStateOf<Recording?>(null) }
    var matches by remember(seed) { mutableStateOf<OnlineSearch?>(null) }
    var error by remember(seed) { mutableStateOf("") }
    LaunchedEffect(seed) {
        try {
            discovery = model.versions(seed)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            error = "MusicBrainz could not load recording relationships. Try again when online."
        }
    }
    LaunchedEffect(selected) {
        val value = selected ?: return@LaunchedEffect
        matches = OnlineSearch(loading = true)
        matches = model.sourcesFor(value)
    }
    AlertDialog(onDismissRequest = close, title = { Text("Recording versions") },
        text = {
            LazyColumn(Modifier.heightIn(max = 405.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val result = discovery
                if (result == null && error.isBlank()) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                if (error.isNotBlank()) item { Detail(error) }
                if (result != null) {
                    if (result.alternatives.isEmpty()) item { Detail("MusicBrainz lists no verified language versions.") }
                    items(listOf(result.original) + result.alternatives, key = { it.mbid.ifBlank { it.title } }) { recording ->
                        OutlinedCard(onClick = { selected = recording }, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp)) {
                                Text(recording.title, style = MaterialTheme.typography.titleSmall)
                                Detail(listOf(recording.artist, recording.language, recording.evidence).filter(String::isNotBlank).joinToString(" · "))
                            }
                        }
                    }
                    matches?.let { outcomes ->
                        if (outcomes.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                        if (outcomes.info.isNotBlank()) item { Detail(outcomes.info) }
                        items(outcomes.items) { SourceCard(it, model) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("Close") } })
}

private fun openExternal(context: android.content.Context, link: String, model: MusicViewModel) {
    val url = httpsUrl(link) ?: return
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toString().toUri())) }
        .onFailure { model.notify("No app can open this link.") }
}
