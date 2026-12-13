package dev.undertone.ui

import android.content.ClipboardManager
import android.content.Intent
import android.text.format.Formatter
import android.util.Log
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.undertone.download.DownloadLink
import dev.undertone.download.LinkReview
import dev.undertone.download.parseDownloadLink
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable internal fun DownloadLinkDialog(
    model: MusicViewModel, initial: String, close: () -> Unit, search: (String) -> Unit, transfer: () -> Unit
) {
    var input by rememberSaveable { mutableStateOf(initial) }
    var attempt by remember { mutableIntStateOf(0) }
    val link = remember(input) { parseDownloadLink(input) }
    val context = LocalContext.current
    val prefs by model.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var cobaltLoading by remember(link) { mutableStateOf(false) }
    var selectedYtFormat by remember(link, attempt) { mutableStateOf("best") }
    var ytFormatMenuExpanded by remember(link, attempt) { mutableStateOf(false) }
    var review by remember(link, attempt) { mutableStateOf<LinkReview?>(null) }
    val pending = review
    LaunchedEffect(link, attempt) {
        when (link) {
            DownloadLink.Empty -> Unit
            DownloadLink.Invalid -> Log.d(DIAGNOSTICS, "input=invalid queue=disabled")
            else -> {
                val kind = when (link) {
                    is DownloadLink.YouTube -> "youtube/${link.form} ids=${if (link.video != null) "video" else "playlist"}"
                    is DownloadLink.External -> "external/${link.platform}"
                    else -> "direct-https"
                }
                Log.d(DIAGNOSTICS, "recognized=$kind queue=disabled")
                if (link is DownloadLink.Direct || (link is DownloadLink.YouTube && link.video != null)) {
                    review = if (link is DownloadLink.Direct) LinkReview.CheckingAudio else LinkReview.LoadingMetadata
                    delay(450)
                }
                val result = model.inspectLink(link)
                review = result
                Log.d(DIAGNOSTICS, "review=${result.javaClass.simpleName} queue=${result is LinkReview.Ready || result is LinkReview.YtDlpReady}")
            }
        }
    }
    fun open(url: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
            .onFailure { model.notify("No app can open this link.") }
    }
    val ready = pending as? LinkReview.Ready
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Review download link") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(input, { input = it.take(8_000) }, Modifier.fillMaxWidth(),
                    label = { Text("Audio or YouTube link") }, maxLines = 3, isError = link is DownloadLink.Invalid)
                TextButton(onClick = {
                    val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip
                    val pasted = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.let { it.text ?: it.uri?.toString() }
                    if (pasted.isNullOrBlank()) model.notify("The clipboard has no text link.") else input = pasted.toString().take(8_000)
                }) { Text("Paste link") }
                when (pending) {
                    LinkReview.CheckingAudio -> {
                        Detail("Checking the source for a direct audio file…")
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    LinkReview.LoadingMetadata -> {
                        Detail("YouTube link recognized. yt-dlp is checking available audio formats on this device…")
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    is LinkReview.Ready -> {
                        SectionHeading(pending.name)
                        Detail(listOfNotNull(pending.format, pending.bytes?.let { Formatter.formatShortFileSize(context, it) })
                            .joinToString(" · "))
                        Detail("Direct audio detected. Queue it if you have permission to save the file.")
                    }
                    is LinkReview.Listing -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Cover(pending.metadata.artwork, Modifier.size(48.dp))
                            Column(Modifier.weight(1f)) {
                                Text(pending.metadata.title, style = MaterialTheme.typography.titleMedium)
                                if (pending.metadata.creator.isNotBlank()) Detail(pending.metadata.creator)
                            }
                        }
                        Detail("YouTube provides a video listing. Downloading its audio requires a separately authorized audio source.")
                        TextButton(onClick = { search(pending.metadata.title) }) { Text("Search authorized sources") }
                    }
                    is LinkReview.YtDlpReady -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Cover(pending.info.artwork, Modifier.size(48.dp))
                            Column(Modifier.weight(1f)) {
                                Text(pending.info.recording.title, style = MaterialTheme.typography.titleMedium)
                                if (pending.info.recording.artist.isNotBlank()) Detail(pending.info.recording.artist)
                            }
                        }
                        Detail("Choose an audio stream")
                        val selectedFormat = pending.info.formats.firstOrNull { it.formatId == selectedYtFormat }
                        OutlinedButton(onClick = { ytFormatMenuExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(selectedFormat?.displayName() ?: "Best available audio · original format")
                        }
                        DropdownMenu(
                            expanded = ytFormatMenuExpanded,
                            onDismissRequest = { ytFormatMenuExpanded = false },
                            modifier = Modifier.heightIn(max = 320.dp)
                        ) {
                            DropdownMenuItem(
                                text = { Text("Best available audio · original format") },
                                onClick = { selectedYtFormat = "best"; ytFormatMenuExpanded = false }
                            )
                            pending.info.formats.forEach { format ->
                                DropdownMenuItem(
                                    text = { Text(format.displayName(), maxLines = 1) },
                                    onClick = { selectedYtFormat = format.formatId; ytFormatMenuExpanded = false }
                                )
                            }
                        }
                        Detail("Downloaded on this device as the original audio stream, without re-encoding. Only save media you own or are authorized to download.")
                    }
                    is LinkReview.CobaltReady -> {
                        SectionHeading(pending.media.filename)
                        Detail("Audio extraction is ready through your configured Cobalt instance. File size is reported during transfer.")
                        Detail("The link was sent to the instance you configured in Settings.")
                    }
                    is LinkReview.Unavailable -> Detail(pending.message)
                    is LinkReview.Failed -> {
                        Detail(pending.message)
                        if (pending.retry) TextButton(onClick = { attempt++ }) { Text("Retry link check") }
                    }
                    null -> when (link) {
                        DownloadLink.Empty -> Detail("Paste or share a link to get started.")
                        DownloadLink.Invalid -> Detail("Enter a valid HTTPS audio link or a YouTube video or playlist link.")
                        else -> Detail("Link recognized.")
                    }
                }
                when (link) {
                    is DownloadLink.YouTube -> {
                        TextButton(onClick = { open(link.url.toString()) }) { Text("Open on YouTube") }
                        if (link.playlist != null) TextButton(onClick = transfer) { Text("Import playlist file") }
                    }
                    is DownloadLink.External -> {
                        TextButton(onClick = { open(link.url.toString()) }) { Text("Open ${link.platform}") }
                        TextButton(onClick = transfer) { Text("Import playlist file") }
                    }
                    else -> Unit
                }
                if (link !is DownloadLink.Invalid && link !is DownloadLink.Empty &&
                    pending !is LinkReview.CobaltReady && prefs.cobaltEnabled && prefs.cobaltConsent) {
                    Detail("Use your configured instance only for media you own or are authorized to save.")
                    OutlinedButton(enabled = !cobaltLoading, onClick = {
                        cobaltLoading = true
                        scope.launch {
                            try {
                                review = model.inspectCobalt(link)
                            } catch (error: Exception) {
                                review = LinkReview.Failed(error.message ?: "The configured media instance could not process this link.", false)
                            } finally {
                                cobaltLoading = false
                            }
                        }
                    }) {
                        if (cobaltLoading) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        else Text("Try configured Cobalt instance")
                    }
                }
            }
        },
        confirmButton = {
            when {
                ready != null && link is DownloadLink.Direct -> Button(onClick = {
                    model.direct(link, ready.name)
                    close()
                }) { Text("Queue download") }
                pending is LinkReview.YtDlpReady && link is DownloadLink.YouTube -> Button(onClick = {
                    model.downloadYtDlp(link, pending.info, selectedYtFormat)
                    close()
                }) { Text("Download audio") }
                pending is LinkReview.CobaltReady -> Button(onClick = {
                    model.downloadCobalt(link, pending.media)
                    close()
                }) { Text("Queue audio") }
            }
        },
        dismissButton = { TextButton(onClick = close) { Text("Close") } }
    )
}

private const val DIAGNOSTICS = "UndertoneLinkReview"
