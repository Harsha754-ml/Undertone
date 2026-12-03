package dev.undertone.ui

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.undertone.core.Recording
import dev.undertone.core.SourceResult
import dev.undertone.core.searchRank
import dev.undertone.data.Track
import dev.undertone.network.JAMENDO
import dev.undertone.network.httpsUrl

@Composable internal fun SearchScreen(
    query: String, updateQuery: (String) -> Unit, model: MusicViewModel,
    tracks: List<Track>, options: (Track) -> Unit, modifier: Modifier
) {
    val latest by model.search.collectAsStateWithLifecycle()
    val result = if (latest.query == query.trim()) latest else OnlineSearch()
    val recent by model.recent.collectAsStateWithLifecycle()
    val keyboard = LocalSoftwareKeyboardController.current
    var language by rememberSaveable { mutableStateOf("All") }
    val visible = remember(tracks, query, language) {
        if (query.isBlank()) emptyList() else tracks.asSequence()
            .filter { language == "All" || it.language.equals(language, true) }
            .map { it to searchRank(query, it.title, it.artist, it.album, it.movie, it.composer, it.language) }
            .filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }.take(25).toList()
    }
    val languages = (tracks.map { it.language } + result.items.map { it.recording.language })
        .filter(String::isNotBlank).distinct().sorted()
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
            val online = result.items.filter { language == "All" || it.recording.language.equals(language, true) }
            if (!result.loading && result.items.isNotEmpty() && online.isEmpty()) item { Detail("No online matches in this language.") }
            if (!result.loading && result.items.isEmpty() && result.info.isBlank()) item { Detail("Submit your query to search online.") }
            items(online) { source -> SourceCard(source, model) }
        }
    }
}

private fun MusicViewModel.searchIfEmpty(query: String) {
    if (query.isBlank()) search("")
}

@Composable internal fun RecognitionScreen(
    model: MusicViewModel, detect: () -> Unit, settings: () -> Unit, manual: (String) -> Unit, modifier: Modifier
) {
    val state by model.detection.collectAsStateWithLifecycle()
    val level by model.level.collectAsStateWithLifecycle()
    val entries by model.history.collectAsStateWithLifecycle()
    val sources by model.sources.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current
    val waiting = state == Detection.Listening || state == Detection.Processing
    var clearDialog by remember { mutableStateOf(false) }
    LazyColumn(modifier, contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        when (val phase = state) {
            is Detection.Found -> {
                item { RecordingCard(phase.song, model) }
                item {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionHeading("Is this the song you were looking for?")
                        Button(onClick = { model.confirm(phase.entry, phase.song) }, modifier = Modifier.fillMaxWidth()) {
                            Text("Yes, this is correct")
                        }
                        OutlinedButton(onClick = { model.reject(phase.entry); detect() }, modifier = Modifier.fillMaxWidth()) {
                            Text("No, try again")
                        }
                        TextButton(onClick = { manual(phase.song.title) }, modifier = Modifier.fillMaxWidth()) { Text("Search manually") }
                    }
                }
            }
            is Detection.Choosing -> {
                item {
                    VersionPicker(phase, sources, model, manual, settings)
                }
            }
            else -> {
                item {
                    SignalOrb(state == Detection.Listening, state == Detection.Processing, level, Modifier.size(244.dp))
                }
                item {
                    val title = when (state) {
                        Detection.Listening -> "Listening…"
                        Detection.Processing -> "Checking the sample…"
                        Detection.NoMatch -> "No song matched"
                        is Detection.Error -> "Detection unavailable"
                        else -> "What’s playing?"
                    }
                    val description = when (val current = state) {
                        Detection.Listening -> "Keep your phone near the music for a few seconds."
                        Detection.Processing -> "AudD is checking the audio sample online."
                        Detection.NoMatch -> "Move closer to the music and try again."
                        is Detection.Error -> current.message
                        else -> "An 8-second microphone sample is sent to AudD when you detect a song."
                    }
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(title, style = MaterialTheme.typography.headlineMedium)
                        Text(description, style = MaterialTheme.typography.bodyMedium,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                item {
                    if (waiting) OutlinedButton(onClick = model::resetDetection) { Text("Cancel") }
                    else Button(onClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); detect() }) {
                        Text(if (state == Detection.Ready) "Detect song" else "Try again")
                    }
                }
                if (!waiting) item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { manual("") }) { Text("Search manually") }
                        if (state is Detection.Error) TextButton(onClick = settings) { Text("Settings") }
                    }
                }
            }
        }
        if (!waiting && entries.isNotEmpty() && (state == Detection.Ready || state == Detection.NoMatch || state is Detection.Error)) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    SectionHeading("Detection history")
                    TextButton(onClick = { clearDialog = true }) { Text("Clear") }
                }
            }
            items(entries, key = { it.id }) { entry ->
                val song = remember(entry.resultJson) { runCatching { dev.undertone.network.decodeRecording(entry.resultJson) }.getOrNull() }
                if (song != null) OutlinedCard(onClick = { model.history(entry) }, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Cover(song.artwork, Modifier.size(44.dp), 8)
                        TrackLabel(song.title, song.artist, Modifier.weight(1f))
                        val accepted = entry.accepted
                        if (accepted != null) Text(if (accepted) "Confirmed" else "Rejected", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
    if (clearDialog) AlertDialog(
        onDismissRequest = { clearDialog = false }, title = { Text("Clear detection history?") },
        text = { Text("All saved detections will be removed from this phone.") },
        confirmButton = { TextButton(onClick = { model.clearHistory(); clearDialog = false }) { Text("Clear history") } },
        dismissButton = { TextButton(onClick = { clearDialog = false }) { Text("Cancel") } }
    )
}

@Composable private fun RecordingCard(recording: Recording, model: MusicViewModel) {
    val playing by model.previewing.collectAsStateWithLifecycle()
    val context = LocalContext.current
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(recording.artwork, Modifier.size(82.dp))
                Column(Modifier.weight(1f)) {
                    Text(recording.title, style = MaterialTheme.typography.headlineSmall)
                    if (recording.artist.isNotBlank()) Detail(recording.artist)
                }
            }
            val details = listOf(recording.album, recording.year, recording.language,
                recording.durationMs.takeIf { it > 0 }?.let(::timeLabel).orEmpty()).filter(String::isNotBlank)
            if (details.isNotEmpty()) Detail(details.joinToString(" · "))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (httpsUrl(recording.preview) != null) OutlinedButton(onClick = { model.preview(recording.preview) }) {
                    Text(if (playing == recording.preview) "Stop preview" else "Play preview")
                }
                if (httpsUrl(recording.external) != null) TextButton(onClick = { openExternal(context, recording.external, model) }) {
                    Text("Open song link")
                }
            }
        }
    }
}

@Composable private fun VersionPicker(
    phase: Detection.Choosing, sources: VersionSources, model: MusicViewModel, manual: (String) -> Unit, settings: () -> Unit
) {
    val versions = listOf(phase.original) + phase.versions
    var selectedKeys by rememberSaveable(phase.original.title, phase.original.artist) { mutableStateOf(listOf("original")) }
    var direct by remember { mutableStateOf<Recording?>(null) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        RecordingCard(phase.original, model)
        SectionHeading("Which language version would you like to download?")
        if (phase.loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Detail("Checking MusicBrainz for related recordings…")
        } else {
            if (phase.message.isNotBlank()) Detail(phase.message)
            else if (phase.versions.isEmpty()) Detail("No alternate language versions were verified.")
        }
        versions.forEachIndexed { index, version ->
            val key = if (index == 0) "original" else version.mbid
            val selected = key in selectedKeys
            val label = if (index == 0) listOf("Original version", version.language).filter(String::isNotBlank).joinToString(" · ")
                else version.language
            Row(Modifier.fillMaxWidth().toggleable(selected, enabled = !phase.loading, role = Role.Checkbox) {
                selectedKeys = if (selected) selectedKeys - key else selectedKeys + key
            }.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Checkbox(selected, onCheckedChange = null, enabled = !phase.loading)
                Column {
                    Text(label, style = MaterialTheme.typography.titleMedium)
                    Detail(listOf(version.title, version.artist).filter(String::isNotBlank).joinToString(" · "))
                    if (version.evidence.isNotBlank()) Detail(version.evidence)
                }
            }
        }

        Button(onClick = {
            model.findSources(versions.filterIndexed { index, song -> (if (index == 0) "original" else song.mbid) in selectedKeys })
        }, enabled = selectedKeys.isNotEmpty() && !phase.loading, modifier = Modifier.fillMaxWidth()) {
            Text("Find downloadable recordings")
        }
        TextButton(onClick = { manual(phase.original.title) }) { Text("Search for another version") }
        sources.matches.forEach { (song, result) ->
            SectionHeading(song.title, song.language)
            if (result.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (result.info.isNotBlank()) Detail(result.info)
            result.items.forEach { SourceCard(it, model, song) }
            if (!result.loading && result.items.isEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { direct = song }) { Text("Use my audio link") }
                    TextButton(onClick = settings) { Text("Configure sources") }
                }
            }
        }
        TextButton(onClick = model::resetDetection) { Text("Back to detection") }
    }
    direct?.let { song ->
        DirectLinkDialog(onDismiss = { direct = null }, onSubmit = { model.direct(it, song); direct = null },
            description = "Enter an authorized HTTPS audio URL for this recording. Verify the file matches before saving.")
    }
}

@Composable internal fun SourceCard(source: SourceResult, model: MusicViewModel, target: Recording = source.recording) {
    val context = LocalContext.current
    val preview by model.previewing.collectAsStateWithLifecycle()
    var quality by rememberSaveable { mutableStateOf(false) }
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
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (source.resource.isNotBlank()) Button(onClick = {
                    if (source.provider == JAMENDO) quality = true else model.download(source, target)
                }) { Text("Download") }
                if (httpsUrl(source.preview) != null) TextButton(onClick = { model.preview(source.preview) }) {
                    Text(if (preview == source.preview) "Stop" else "Preview")
                }
                if (httpsUrl(source.external) != null) TextButton(onClick = { openExternal(context, source.external, model) }) { Text("Open") }
            }
        }
    }
    if (quality) AlertDialog(onDismissRequest = { quality = false }, title = { Text("Download format") },
        text = { Text("Jamendo provides these versions of the track.") },
        confirmButton = { TextButton(onClick = { model.download(source, target, "flac"); quality = false }) { Text("FLAC") } },
        dismissButton = { TextButton(onClick = { model.download(source, target, "mp32"); quality = false }) { Text("MP3") } }
    )
}

private fun openExternal(context: android.content.Context, link: String, model: MusicViewModel) {
    val url = httpsUrl(link) ?: return
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toString().toUri())) }
        .onFailure { model.notify("No app can open this link.") }
}
