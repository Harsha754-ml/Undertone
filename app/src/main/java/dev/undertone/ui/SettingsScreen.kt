package dev.undertone.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dev.undertone.data.Preferences

@Composable internal fun SettingsScreen(prefs: Preferences, model: MusicViewModel, modifier: Modifier) {
    var draft by remember(prefs) { mutableStateOf(prefs) }
    LazyColumn(modifier, contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)) {
        item {
            SectionHeading("Appearance")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf("System", "Light", "Dark", "AMOLED")) { mode ->
                    FilterChip(draft.appearance == mode, {
                        val clean = draft == prefs
                        draft = draft.copy(appearance = mode)
                        if (clean) model.saveSettings(draft)
                    }, label = { Text(mode) })
                }
            }
        }
        item {
            SectionHeading("Downloads")
            ListItem(headlineContent = { Text("Unmetered networks only") },
                supportingContent = { Text("Typically Wi-Fi. Applies to newly queued downloads.") },
                trailingContent = { Switch(draft.wifiOnly, { draft = draft.copy(wifiOnly = it) }) })
            Detail("Organize saved files under Music/Undertone")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf("Language / Album", "Album", "Flat")) { style ->
                    FilterChip(draft.folderStyle == style, { draft = draft.copy(folderStyle = style) }, label = { Text(style) })
                }
            }
        }
        item {
            HorizontalDivider()
            Spacer(Modifier.height(12.dp))
            SectionHeading("Recognition", "AudD receives a short audio sample when you tap Detect song.")
        }
        item { ProviderField("AudD API token", draft.audd, secret = true) { draft = draft.copy(audd = it.trim()) } }
        item {
            HorizontalDivider()
            Spacer(Modifier.height(12.dp))
            SectionHeading("Authorized sources", "Configure a Jamendo client ID or your personal OpenSubsonic server.")
        }
        item { ProviderField("Jamendo client ID", draft.jamendo) { draft = draft.copy(jamendo = it.trim()) } }
        item { ProviderField("Server HTTPS base URL", draft.server, type = KeyboardType.Uri) { draft = draft.copy(server = it.trim()) } }
        item { ProviderField("Server username", draft.serverUser) { draft = draft.copy(serverUser = it.trim()) } }
        item { ProviderField("Server password", draft.serverPassword, secret = true) { draft = draft.copy(serverPassword = it) } }
        item {
            Button(onClick = { model.saveSettings(draft) }, enabled = prefs != draft) { Text("Save settings") }
        }
        item { Detail("AudD and server credentials are encrypted on this phone. Recognition samples are discarded after the request.") }
    }
}

@Composable private fun ProviderField(
    label: String, value: String, secret: Boolean = false, type: KeyboardType = KeyboardType.Text, changed: (String) -> Unit
) {
    OutlinedTextField(value, { changed(it.take(1024)) }, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else type))
}
