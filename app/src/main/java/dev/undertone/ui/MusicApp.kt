package dev.undertone.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.PredictiveBackHandler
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.undertone.R
import dev.undertone.data.Track
import dev.undertone.navigation.AppShortcut
import dev.undertone.transfer.TransferViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class Destination(val label: String) {
    Home("Home"), Library("Library"), Playlists("Playlists"), Search("Search"), Downloads("Downloads"), Listening("Listening")
}

private val dockDestinations = Destination.entries.filterNot { it == Destination.Listening }

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun MusicApp(model: MusicViewModel, transfer: TransferViewModel) {
    val prefs by model.settings.collectAsStateWithLifecycle()
    val allTracks by model.tracks.collectAsStateWithLifecycle()
    val tracks by produceState(emptyList<Track>(), allTracks, prefs.hiddenFolders) {
        value = withContext(Dispatchers.Default) {
            allTracks.filterNot { it.folder in prefs.hiddenFolders }
        }
    }
    val playback by model.playback.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val shortcut by model.shortcut.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var destination by rememberSaveable { mutableStateOf(Destination.entries.firstOrNull { it.label == prefs.start } ?: Destination.Home) }
    var previousDestination by rememberSaveable { mutableStateOf(Destination.Home) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var nowPlaying by rememberSaveable { mutableStateOf(false) }
    var transferOpen by rememberSaveable { mutableStateOf(false) }
    var openedPlaylist by rememberSaveable { mutableStateOf<Long?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var options by remember { mutableStateOf<Track?>(null) }
    var backProgress by remember { mutableFloatStateOf(0f) }
    var backEdge by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { files ->
        if (files.isNotEmpty()) {
            model.importFiles(files)
            destination = Destination.Downloads
        }
    }
    val media = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) model.scanDevice() else model.notify("Media access was denied. You can still import individual audio files.")
    }
    fun select(page: Destination) {
        if (destination != page) {
            model.stopPreview()
            previousDestination = destination
        }
        destination = page
        settings = false
        transferOpen = false
        if (page != Destination.Playlists) openedPlaylist = null
    }
    fun scan() {
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        if (context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) model.scanDevice()
        else media.launch(permission)
    }
    fun openTransfer() { transfer.reset(); transferOpen = true }
    fun searchTitle(title: String) {
        select(Destination.Search)
        query = title
    }
    PredictiveBackHandler(!nowPlaying && options == null &&
        (settings || transferOpen || openedPlaylist != null || destination != Destination.Home)) { events ->
        try {
            events.collect { event ->
                backProgress = event.progress
                backEdge = event.swipeEdge
            }
            when {
                settings -> settings = false
                transferOpen -> { transfer.reset(); transferOpen = false }
                openedPlaylist != null -> openedPlaylist = null
                else -> {
                    val previous = previousDestination
                    select(previous)
                    previousDestination = Destination.Home
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } finally {
            backProgress = 0f
        }
    }
    LaunchedEffect(shortcut) {
        val action = shortcut ?: return@LaunchedEffect
        when (action) {
            AppShortcut.Shuffle -> { select(Destination.Home); model.shuffleAll() }
            AppShortcut.Downloads -> select(Destination.Downloads)
        }
        model.consumeShortcut(action)
    }
    LaunchedEffect(notice) {
        notice?.let {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(it, withDismissAction = true, duration = SnackbarDuration.Short)
            model.clearNotice(it)
        }
    }
    UndertoneTheme(prefs) {
        BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            val expanded = maxWidth >= 720.dp
            Row(Modifier.fillMaxSize()) {
                if (expanded) NavigationRail {
                    Spacer(Modifier.height(14.dp))
                    dockDestinations.forEach { page ->
                        NavigationRailItem(destination == page && !settings && !transferOpen, { select(page) },
                            icon = { DestinationIcon(page) }, label = { Text(page.label) })
                    }
                }
                Scaffold(
                    modifier = Modifier.weight(1f),
                    snackbarHost = { SnackbarHost(snackbar) },
                    containerColor = MaterialTheme.colorScheme.background,
                    topBar = {
                        TopAppBar(
                            title = { Row(verticalAlignment = Alignment.CenterVertically) {
                                if (!settings && !transferOpen && destination == Destination.Home) {
                                    Icon(painterResource(R.drawable.ic_undertone_mark), null,
                                        Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text(when {
                                settings -> "Settings"
                                transferOpen -> "Transfer playlist"
                                destination == Destination.Home -> stringResource(R.string.app_name)
                                else -> destination.label
                            }, fontWeight = FontWeight.SemiBold) } },
                            navigationIcon = {
                                if (settings || transferOpen) IconButton(onClick = {
                                    if (settings) settings = false else { transfer.reset(); transferOpen = false }
                                }) { Icon(Icons.Default.Close, if (settings) "Close settings" else "Close transfer") }
                            },
                            actions = {
                                if (!settings && !transferOpen && destination != Destination.Listening) {
                                    TextButton(onClick = { select(Destination.Listening) }) { Text("Stats") }
                                }
                                if (!settings && !transferOpen) IconButton(onClick = { model.stopPreview(); settings = true }) {
                                    Icon(Icons.Default.Settings, "Settings")
                                }
                            }
                        )
                    },
                    bottomBar = {
                        Column(Modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            if (playback.trackId.isNotBlank()) {
                                val track = remember(allTracks, playback.trackId) { allTracks.firstOrNull { it.id == playback.trackId } }
                                MiniPlayer(playback, track, { nowPlaying = true }, model::toggle)
                            }
                            if (!expanded && !settings && !transferOpen) NavigationBar(
                                modifier = Modifier.undertoneGlass(28), containerColor = Color.Transparent,
                                tonalElevation = 0.dp, windowInsets = WindowInsets(0, 0, 0, 0)
                            ) {
                                dockDestinations.forEach { page ->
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
                    Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.TopCenter) {
                        val content = Modifier.widthIn(max = 920.dp).fillMaxSize()
                        if (backProgress > 0f) {
                            val priorDestination = if (settings || transferOpen || openedPlaylist != null) destination else previousDestination
                            Box(content.background(MaterialTheme.colorScheme.background)) {
                                when (priorDestination) {
                                    Destination.Home -> HomeScreen(tracks, playback, model::toggle, { nowPlaying = true },
                                        model::shuffleAll, { picker.launch(arrayOf("audio/*")) }, ::openTransfer, model::play, { options = it }, content)
                                    Destination.Library -> LibraryScreen(tracks, prefs, model, { picker.launch(arrayOf("audio/*")) },
                                        ::scan, { select(Destination.Playlists) }, { options = it }, content)
                                    Destination.Playlists -> PlaylistsScreen(allTracks, model, null, { openedPlaylist = it }, ::openTransfer,
                                        ::searchTitle, { options = it }, content)
                                    Destination.Search -> SearchScreen(query, { query = it }, model, tracks, { options = it }, content)
                                    Destination.Listening -> ListeningScreen(model, content)
                                    Destination.Downloads -> DownloadsScreen(model, { picker.launch(arrayOf("audio/*")) }, { title ->
                                        searchTitle(title); model.search(title)
                                    }, ::openTransfer, content)
                                }
                            }
                        }
                        Box(content.graphicsLayer {
                            val direction = if (backEdge == 1) -1f else 1f
                            translationX = direction * size.width * 0.12f * backProgress
                            scaleX = 1f - 0.04f * backProgress
                            scaleY = scaleX
                            alpha = 1f - 0.12f * backProgress
                        }.background(MaterialTheme.colorScheme.background)) {
                        when {
                            settings -> SettingsScreen(prefs, allTracks, model, content)
                            transferOpen -> TransferScreen(transfer, { id ->
                                select(Destination.Playlists)
                                openedPlaylist = id
                            }, content)
                            else -> when (destination) {
                                Destination.Home -> HomeScreen(tracks, playback, model::toggle, { nowPlaying = true },
                                    model::shuffleAll, { picker.launch(arrayOf("audio/*")) }, ::openTransfer, model::play, { options = it }, content)
                                Destination.Library -> LibraryScreen(tracks, prefs, model, { picker.launch(arrayOf("audio/*")) },
                                    ::scan, { openedPlaylist = null; select(Destination.Playlists) }, { options = it }, content)
                                Destination.Playlists -> PlaylistsScreen(allTracks, model, openedPlaylist, { openedPlaylist = it }, ::openTransfer,
                                    ::searchTitle, { options = it }, content)
                                Destination.Search -> SearchScreen(query, { query = it }, model, tracks, { options = it }, content)
                                Destination.Listening -> ListeningScreen(model, content)
                                Destination.Downloads -> DownloadsScreen(model, { picker.launch(arrayOf("audio/*")) }, { title ->
                                    searchTitle(title)
                                    model.search(title)
                                }, ::openTransfer, content)
                            }
                        }
                        }
                    }
                }
            }
        }
        if (nowPlaying) {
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
    when (page) {
        Destination.Home -> Icon(Icons.Default.Home, null)
        Destination.Search -> Icon(Icons.Default.Search, null)
        Destination.Library -> PlayerGlyph(Glyph.Library)
        Destination.Playlists -> Icon(Icons.AutoMirrored.Filled.List, null)
        Destination.Downloads -> PlayerGlyph(Glyph.Download)
        Destination.Listening -> Icon(Icons.AutoMirrored.Filled.List, null)
    }
}

@Composable private fun HomeScreen(
    tracks: List<Track>, playing: Playback, toggle: () -> Unit, openPlayer: () -> Unit, shuffle: () -> Unit,
    import: () -> Unit, transfer: () -> Unit, play: (Track, List<Track>) -> Unit, options: (Track) -> Unit, modifier: Modifier
) {
    val recent by produceState(emptyList<Track>(), tracks) {
        value = withContext(Dispatchers.Default) {
            tracks.asSequence().filter { it.playedAt > 0 }.sortedByDescending { it.playedAt }.take(5).toList()
        }
    }
    val favorites by produceState(emptyList<Track>(), tracks) {
        value = withContext(Dispatchers.Default) { tracks.asSequence().filter(Track::favorite).take(5).toList() }
    }
    val current = remember(tracks, playing.trackId) { tracks.firstOrNull { it.id == playing.trackId } }
    LazyColumn(modifier, contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)) {
        item { Text("Your music", style = MaterialTheme.typography.displaySmall) }
        item {
            Surface(color = Ink, contentColor = Mist, shape = RoundedCornerShape(24.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 155.dp).padding(17.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text(if (playing.trackId.isBlank()) "Start your library" else "Continue listening",
                            style = MaterialTheme.typography.headlineMedium)
                        Text(if (playing.trackId.isBlank()) "Add your audio and take it offline." else current?.title ?: playing.title,
                            color = Color(0xFFC3D3C6), style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                        Button(onClick = if (playing.trackId.isBlank()) import else toggle,
                            colors = ButtonDefaults.buttonColors(containerColor = Mist, contentColor = Ink)) {
                            if (playing.playing) PlayerGlyph(Glyph.Pause)
                            else Icon(if (playing.trackId.isBlank()) Icons.Default.Add else Icons.Default.PlayArrow, null)
                            Spacer(Modifier.width(7.dp))
                            Text(if (playing.trackId.isBlank()) "Import audio" else if (playing.playing) "Pause" else "Resume")
                        }
                    }
                    if (playing.trackId.isNotBlank()) Cover(current?.artwork.orEmpty(),
                        Modifier.size(82.dp).clickable(onClickLabel = "Open now playing", onClick = openPlayer), 12)
                    else Icon(painterResource(R.drawable.ic_undertone_mark), null, Modifier.size(84.dp), tint = Mist)
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = shuffle, modifier = Modifier.weight(1f), enabled = tracks.isNotEmpty(),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)) {
                    PlayerGlyph(Glyph.Shuffle, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Shuffle all")
                }
                OutlinedButton(onClick = transfer, modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)) { Text("Transfer playlist") }
            }
        }
        if (recent.isNotEmpty()) {
            item { SectionHeading("Recently played") }
            items(recent, key = { "recent:${it.id}" }) { TrackRow(it, { play(it, recent) }, { options(it) }) }
        }
        if (favorites.isNotEmpty()) {
            item { SectionHeading("Favorites") }
            items(favorites, key = { "favorite:${it.id}" }) { TrackRow(it, { play(it, favorites) }, { options(it) }) }
        }
        if (tracks.isNotEmpty()) {
            item { SectionHeading("Recently added") }
            items(tracks.take(8), key = { "added:${it.id}" }) { TrackRow(it, { play(it, tracks) }, { options(it) }) }
        }
    }
}

@Composable internal fun TrackRow(track: Track, play: () -> Unit, options: () -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).heightIn(min = 62.dp).clickable(onClick = play).padding(vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Cover(track.artwork, Modifier.size(44.dp), 8)
                TrackLabel(track.title, listOf(track.artist, track.album).filter(String::isNotBlank).joinToString(" · "), Modifier.weight(1f))
            }
            IconButton(onClick = options) { Icon(Icons.Default.MoreVert, "Options for ${track.title}") }
        }
        HorizontalDivider()
    }
}
