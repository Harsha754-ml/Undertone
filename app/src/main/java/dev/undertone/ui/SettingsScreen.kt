package dev.undertone.ui

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import dev.undertone.data.Preferences
import dev.undertone.data.Track

private const val PROJECT_URL = "https://github.com/Harsha754-ml/Undertone"
private const val AUTHOR_URL = "https://github.com/Harsha754-ml"
private const val SPONSORSHIP_URL = "https://github.com/sponsors/harsha754-ml"

@Composable internal fun SettingsScreen(prefs: Preferences, tracks: List<Track>, model: MusicViewModel, modifier: Modifier) {
    var draft by remember(prefs) { mutableStateOf(prefs) }
    val folders = remember(tracks, prefs.hiddenFolders) {
        (tracks.asSequence().map(Track::folder).toSet() + prefs.hiddenFolders).sorted()
    }
    val context = LocalContext.current
    fun link(url: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
            .onFailure { model.notify("No app can open this link.") }
    }
    Column(modifier) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp)) {
            item { SectionHeading("Appearance") }
            item { PreferenceChips("Theme", draft.appearance, listOf("System", "Light", "Dark", "AMOLED")) { draft = draft.copy(appearance = it) } }
            item { PreferenceChips("Accent", draft.accent, listOf("Stone", "Copper", "Slate", "Wallpaper")) { draft = draft.copy(accent = it) } }
            item { SettingSwitch("Show album artwork", draft.artwork) { draft = draft.copy(artwork = it) } }
            item { SettingSwitch("Control animations", draft.motion) { draft = draft.copy(motion = it) } }
            item { HorizontalDivider(); Spacer(Modifier.height(9.dp)); SectionHeading("Library") }
            item { PreferenceChips("Collection layout", draft.albumLayout, listOf("Grid", "List")) { draft = draft.copy(albumLayout = it) } }
            item { PreferenceChips("Start screen", draft.start, Destination.entries.map(Destination::label)) { draft = draft.copy(start = it) } }
            item { PreferenceChips("Track order", draft.sort, listOf("Recently added", "Title", "Artist", "Recently played")) { draft = draft.copy(sort = it) } }
            item { HorizontalDivider(); Spacer(Modifier.height(9.dp)); SectionHeading("Playback") }
            item { SettingSwitch("Remember playback queue", draft.resume) { draft = draft.copy(resume = it) } }
            item {
                SettingSwitch("Stop playback when app is closed", draft.stopPlaybackOnTaskRemoval,
                    "Automatically stop music when the application is removed from Recent Apps.") {
                    draft = draft.copy(stopPlaybackOnTaskRemoval = it)
                }
            }
            if (folders.isNotEmpty()) {
                item { SectionHeading("Folder visibility", "Hidden folders stay on your device and in existing playlists.") }
                items(folders, key = { it }) { folder ->
                    SettingSwitch(folder.trimEnd('/').ifBlank { "Imported audio" }, folder !in draft.hiddenFolders) { show ->
                        draft = draft.copy(hiddenFolders = if (show) draft.hiddenFolders - folder else draft.hiddenFolders + folder)
                    }
                }
            }
            item { HorizontalDivider(); Spacer(Modifier.height(9.dp)); SectionHeading("Downloads") }
            item { SettingSwitch("Unmetered networks only", draft.wifiOnly) { draft = draft.copy(wifiOnly = it) } }
            item { PreferenceChips("Organize saved files", draft.folderStyle, listOf("Language / Album", "Album", "Flat")) { draft = draft.copy(folderStyle = it) } }
            item { SectionHeading("Optional media fallback", "Undertone does not operate a media extraction server. Configure an instance you own or have permission to use.") }
            item { SettingSwitch("Enable Cobalt fallback", draft.cobaltEnabled) { draft = draft.copy(cobaltEnabled = it) } }
            item {
                SettingSwitch("Allow sending links to this instance", draft.cobaltConsent,
                    "When enabled, a link you choose to process is sent to the configured instance. Do not use an instance you do not trust.") {
                    draft = draft.copy(cobaltConsent = it)
                }
            }
            item { ProviderField("Cobalt instance HTTPS URL", draft.cobaltInstance, type = KeyboardType.Uri) { draft = draft.copy(cobaltInstance = it.trim()) } }
            item { ProviderField("Cobalt API key (optional)", draft.cobaltApiKey, secret = true) { draft = draft.copy(cobaltApiKey = it.trim()) } }
            item {
                TextButton(onClick = { model.checkCobalt() }, enabled = draft.cobaltEnabled && draft.cobaltConsent && draft.cobaltInstance.isNotBlank()) {
                    Text("Check Cobalt connection")
                }
            }
            item { SectionHeading("Optional music sources", "You can import and play local audio without a provider account.") }
            item { ProviderField("Jamendo client ID", draft.jamendo) { draft = draft.copy(jamendo = it.trim()) } }
            item { ProviderField("Personal server HTTPS URL", draft.server, type = KeyboardType.Uri) { draft = draft.copy(server = it.trim()) } }
            item { ProviderField("Server username", draft.serverUser) { draft = draft.copy(serverUser = it.trim()) } }
            item { ProviderField("Server password", draft.serverPassword, secret = true) { draft = draft.copy(serverPassword = it) } }
            item { HorizontalDivider(); Spacer(Modifier.height(9.dp)); SectionHeading("Software Update") }
            item { SoftwareUpdate() }
            item { HorizontalDivider(); Spacer(Modifier.height(9.dp)); SectionHeading("Sponsor this project") }
            item {
                Detail("Voluntary sponsorship supports continued development by harsha754-ml. All core features are free.")
                TextButton(onClick = { link(SPONSORSHIP_URL) }) { Text("Sponsor on GitHub") }
            }
            item { SectionHeading("Contributing", "Share feedback, report an issue, or help improve Undertone.") }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { link(PROJECT_URL) }) { Text("View repository") }
                    TextButton(onClick = { link("$PROJECT_URL/issues") }) { Text("Report an issue") }
                }
            }
            item { TextButton(onClick = { link(AUTHOR_URL) }) { Text("Developer profile") } }
        }
        if (draft != prefs) Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { draft = prefs }) { Text("Reset changes") }
                Button(onClick = { model.saveSettings(draft) }) { Text("Save settings") }
            }
        }
    }
}

@Composable private fun PreferenceChips(label: String, chosen: String, values: List<String>, select: (String) -> Unit) {
    Column {
        Text(label, style = MaterialTheme.typography.titleSmall)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(values) { option -> FilterChip(chosen == option, { select(option) }, label = { Text(option) }) }
        }
    }
}

@Composable private fun SettingSwitch(label: String, value: Boolean, description: String? = null, change: (Boolean) -> Unit) {
    ListItem(headlineContent = { Text(label) }, supportingContent = description?.let { { Text(it) } },
        trailingContent = { Switch(value, change, modifier = Modifier.semanticsLabel(label)) })
}

@Composable private fun ProviderField(
    label: String, value: String, secret: Boolean = false, type: KeyboardType = KeyboardType.Text, changed: (String) -> Unit
) {
    OutlinedTextField(value, { changed(it.take(1024)) }, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else type))
}
