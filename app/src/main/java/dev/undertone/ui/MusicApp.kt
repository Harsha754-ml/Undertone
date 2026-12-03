package dev.undertone.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.undertone.R
import dev.undertone.data.Track
import kotlinx.coroutines.delay

internal enum class Destination(val label: String, val icon: ImageVector) {
    Home("Home", Icons.Default.Home),
    Search("Search", Icons.Default.Search),
    Recognize("Detect", Icons.Default.FavoriteBorder),
    Library("Library", Icons.AutoMirrored.Filled.List),
    Downloads("Downloads", Icons.Default.ArrowDropDown)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun MusicApp(model: MusicViewModel) {
    val prefs by model.settings.collectAsStateWithLifecycle()
    val allTracks by model.tracks.collectAsStateWithLifecycle()
    val playback by model.playback.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val importing by model.importing.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var destination by rememberSaveable { mutableStateOf(Destination.Home) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var nowPlaying by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var options by remember { mutableStateOf<Track?>(null) }
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), model::importFiles)
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) model.recognize()
        else model.notify("Microphone permission is needed to detect a song. You can enable it in Android Settings.")
    }
    val media = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) model.scanDevice() else model.notify("Media access was denied. You can still import individual audio files.")
    }
    fun select(page: Destination) {
        if (destination == Destination.Recognize && page != Destination.Recognize) model.stopListeningInBackground()
        model.stopPreview()
        destination = page
        settings = false
    }
    fun scan() {
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        if (context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) model.scanDevice()
        else media.launch(permission)
    }
    fun detect() {
        if (prefs.audd.isBlank()) {
            model.recognize()
        } else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            model.recognize()
        } else mic.launch(Manifest.permission.RECORD_AUDIO)
    }
    BackHandler(settings || destination != Destination.Home) {
        if (settings) settings = false else select(Destination.Home)
    }
    LaunchedEffect(notice) {
        notice?.let {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(it, withDismissAction = true, duration = SnackbarDuration.Short)
            model.clearNotice(it)
        }
    }
    UndertoneTheme(prefs.appearance) {
        BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            val expanded = maxWidth >= 720.dp
            Row(Modifier.fillMaxSize()) {
                if (expanded) NavigationRail {
                    Spacer(Modifier.height(14.dp))
                    Destination.entries.forEach { page ->
                        NavigationRailItem(destination == page && !settings, { select(page) },
                            icon = { DestinationIcon(page) }, label = { Text(page.label) })
                    }
                }
                Scaffold(
                    modifier = Modifier.weight(1f),
                    snackbarHost = { SnackbarHost(snackbar) },
                    containerColor = MaterialTheme.colorScheme.background,
                    topBar = {
                        TopAppBar(
                            title = { Text(if (settings) "Settings" else if (destination == Destination.Home) stringResource(R.string.app_name)
                                else if (destination == Destination.Recognize) "Detect a song" else destination.label,
                                fontWeight = FontWeight.SemiBold) },
                            navigationIcon = {
                                if (settings) IconButton(onClick = { settings = false }) {
                                    Icon(Icons.Default.Close, "Close settings")
                                }
                            },
                            actions = {
                                if (!settings) IconButton(onClick = { model.stopListeningInBackground(); settings = true }) {
                                    Icon(Icons.Default.Settings, "Settings")
                                }
                            }
                        )
                    },
                    bottomBar = {
                        Column {
                            if (playback.trackId.isNotBlank()) {
                                val track = allTracks.firstOrNull { it.id == playback.trackId }
                                MiniPlayer(playback, track, { nowPlaying = true }, model::toggle)
                            }
                            if (!expanded && !settings) NavigationBar {
                                Destination.entries.forEach { page ->
                                    NavigationBarItem(destination == page, { select(page) },
                                        icon = { DestinationIcon(page) }, label = { Text(page.label, maxLines = 1) },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                            selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                            indicatorColor = MaterialTheme.colorScheme.secondaryContainer
                                        ))
                                }
                            }
                        }
                    }
                ) { insets ->
                    val content = Modifier.fillMaxSize().padding(insets).widthIn(max = 960.dp)
                    if (settings) SettingsScreen(prefs, model, content)
                    else when (destination) {
                        Destination.Home -> HomeScreen(allTracks, importing, { select(Destination.Recognize) },
                            { picker.launch(arrayOf("audio/*")) }, { select(Destination.Library) }, model::play, { options = it }, content)
                        Destination.Library -> LibraryScreen(allTracks, model, importing, { picker.launch(arrayOf("audio/*")) },
                            ::scan, { options = it }, content)
                        Destination.Recognize -> RecognitionScreen(model, ::detect, { settings = true }, { text ->
                            query = text
                            select(Destination.Search)
                            if (text.isNotBlank()) model.search(text)
                        }, content)
                        Destination.Search -> SearchScreen(query, { query = it }, model, allTracks, { options = it }, content)
                        Destination.Downloads -> DownloadsScreen(model, content)
                    }
                }
            }
        }
        if (nowPlaying) {
            LaunchedEffect(playback.playing, nowPlaying) {
                while (playback.playing) {
                    delay(500)
                    model.refreshPlayback()
                }
            }
            ModalBottomSheet(onDismissRequest = { nowPlaying = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
                NowPlaying(playback, allTracks, model, onClose = { nowPlaying = false }, onOptions = { track ->
                    nowPlaying = false
                    options = track
                })
            }
        }
        options?.let { track -> TrackOptions(track, model, onDismiss = { options = null }) }
    }
}

@Composable private fun DestinationIcon(page: Destination) {
    if (page == Destination.Downloads) {
        val color = LocalContentColor.current
        androidx.compose.foundation.Canvas(Modifier.size(24.dp)) {
            val x = center.x
            val y = center.y
            val stroke = 2.dp.toPx()
            fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(color,
                androidx.compose.ui.geometry.Offset(x * x1, y * y1),
                androidx.compose.ui.geometry.Offset(x * x2, y * y2), stroke,
                androidx.compose.ui.graphics.StrokeCap.Round)
            line(1f, 0.25f, 1f, 1.30f)
            line(0.66f, 0.96f, 1f, 1.30f)
            line(1.34f, 0.96f, 1f, 1.30f)
            line(0.35f, 1.66f, 1.65f, 1.66f)
        }
    } else if (page == Destination.Recognize) {
        androidx.compose.foundation.Canvas(Modifier.size(24.dp)) {
            repeat(5) { i ->
                val height = size.height * (0.28f + (2 - kotlin.math.abs(i - 2)) * 0.19f)
                val x = size.width * (0.18f + 0.16f * i)
                drawLine(Color(0xFF607F45), androidx.compose.ui.geometry.Offset(x, center.y - height / 2),
                    androidx.compose.ui.geometry.Offset(x, center.y + height / 2), strokeWidth = 2.dp.toPx(),
                    cap = androidx.compose.ui.graphics.StrokeCap.Round)
            }
        }
    } else Icon(page.icon, null)
}

@Composable private fun HomeScreen(
    tracks: List<Track>, importing: Boolean, detect: () -> Unit, import: () -> Unit, library: () -> Unit,
    play: (Track, List<Track>) -> Unit, options: (Track) -> Unit, modifier: Modifier
) {
    val recent = remember(tracks) { tracks.filter { it.playedAt > 0 }.sortedByDescending { it.playedAt }.take(5) }
    val favorites = remember(tracks) { tracks.filter(Track::favorite).take(5) }
    LazyColumn(modifier, contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Your music", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.SemiBold)
                if (tracks.isNotEmpty()) TextButton(onClick = library) { Text("Library") }
            }
        }
        item {
            Surface(color = Color(0xFF222C24), contentColor = Color(0xFFF0F3EA), shape = RoundedCornerShape(24.dp)) {
                Box(Modifier.fillMaxWidth().heightIn(min = 188.dp).clickable(onClick = detect)) {
                    SignalOrb(false, false, 0f, Modifier.align(Alignment.CenterEnd).size(144.dp).offset(x = 12.dp))
                    Column(Modifier.fillMaxWidth(0.65f).padding(start = 20.dp, top = 24.dp, bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("What’s that song?", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                        Text("Identify music playing around you.", style = MaterialTheme.typography.bodyMedium, color = Color(0xFFCDD8C9))
                        Button(onClick = detect, colors = ButtonDefaults.buttonColors(containerColor = Signal, contentColor = Color(0xFF192708))) {
                            Text("Detect song")
                        }
                    }
                }
            }
        }
        if (tracks.isEmpty()) {
            item { SectionHeading("Start your library", "Import audio files from your phone and play them offline.") }
            item { OutlinedButton(onClick = import, enabled = !importing) {
                Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp)); Text(if (importing) "Importing…" else "Import audio")
            } }
        } else {
            if (recent.isNotEmpty()) {
                item { SectionHeading("Recently played") }
                items(recent, key = { "recent:${it.id}" }) { TrackRow(it, { play(it, recent) }, { options(it) }) }
            }
            if (favorites.isNotEmpty()) {
                item { SectionHeading("Favorites") }
                items(favorites, key = { "favorite:${it.id}" }) { TrackRow(it, { play(it, favorites) }, { options(it) }) }
            }
            item { SectionHeading("Recently added") }
            items(tracks.take(8), key = { "added:${it.id}" }) { TrackRow(it, { play(it, tracks) }, { options(it) }) }
        }
    }
}

@Composable internal fun TrackRow(track: Track, play: () -> Unit, options: () -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).heightIn(min = 64.dp).clickable(onClick = play).padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Cover(track.artwork, Modifier.size(48.dp), 8)
                TrackLabel(track.title, listOf(track.artist, track.album).filter(String::isNotBlank).joinToString(" · "), Modifier.weight(1f))
            }
            IconButton(onClick = options) { Icon(Icons.Default.MoreVert, "Options for ${track.title}") }
        }
        HorizontalDivider()
    }
}
