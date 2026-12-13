package dev.undertone.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.undertone.R
import dev.undertone.data.ListeningRank
import dev.undertone.data.ListeningStats
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private enum class ListeningRange(val label: String) {
    Week("7 days"), Month("30 days"), Year("This year"), All("All time");

    fun firstDay(today: LocalDate): LocalDate? = when (this) {
        Week -> today.minusDays(6)
        Month -> today.minusDays(29)
        Year -> today.withDayOfYear(1)
        All -> null
    }
}

@Composable internal fun ListeningScreen(model: MusicViewModel, modifier: Modifier) {
    var range by rememberSaveable { mutableStateOf(ListeningRange.Month) }
    var recap by rememberSaveable { mutableStateOf(false) }
    var yearOffset by rememberSaveable { mutableIntStateOf(0) }
    var slide by rememberSaveable { mutableIntStateOf(0) }
    var retry by remember { mutableIntStateOf(0) }
    val change by model.listeningHistory.changes.collectAsStateWithLifecycle()
    val prefs by model.settings.collectAsStateWithLifecycle()
    val today = LocalDate.now()
    val year = today.year + yearOffset
    val from = if (recap) LocalDate.of(year, 1, 1) else range.firstDay(today)
    val through = if (recap && yearOffset < 0) LocalDate.of(year, 12, 31) else today
    var stats by remember(from, through) { mutableStateOf<ListeningStats?>(null) }
    var failed by remember(from, through) { mutableStateOf(false) }
    LaunchedEffect(from, through, change, retry) {
        failed = false
        try {
            stats = model.listeningHistory.load(from, through)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            failed = true
        }
    }
    androidx.activity.compose.BackHandler(recap) { recap = false }
    LazyColumn(modifier, contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                SectionHeading(if (recap) "Undertone Wrap" else "Listening stats")
                TextButton(onClick = { recap = !recap; slide = 0 }) {
                    Text(if (recap) "View stats" else "Open Wrap")
                }
            }
        }
        if (recap) item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(yearOffset == 0, { yearOffset = 0; slide = 0 }, { Text(today.year.toString()) })
                FilterChip(yearOffset == -1, { yearOffset = -1; slide = 0 }, { Text((today.year - 1).toString()) })
            }
        } else item {
            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ListeningRange.entries.size) { index ->
                    val choice = ListeningRange.entries[index]
                    FilterChip(choice == range, { range = choice }, { Text(choice.label) })
                }
            }
        }
        val report = stats
        when {
            failed -> item {
                Detail("Could not load listening history.")
                TextButton(onClick = { retry++ }) { Text("Try again") }
            }
            report == null -> item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            report.plays == 0L && report.millis == 0L -> item {
                SectionHeading("No listening history for this period")
                Detail(if (prefs.listeningHistory) "Play music in Undertone to start building your stats."
                    else "Turn on listening history in Settings → Privacy to record new plays.")
            }
            recap -> item { WrapStory(year, report, slide, { slide = it }, model::notify) }
            else -> {
                item {
                    Column(Modifier.fillMaxWidth().undertoneGlass(24).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(listeningTime(report.millis), style = MaterialTheme.typography.headlineMedium)
                        Detail(listOf(countLabel(report.plays, "play"), trackCount(report.distinctTracks),
                            countLabel(report.days.toLong(), "active day")).joinToString(" · "))
                        Detail("Longest streak: ${countLabel(report.streak.toLong(), "day")}")
                        report.peakHour?.let { Detail("Most active hour: ${hourLabel(it)}") }
                    }
                }
                if (report.daily.isNotEmpty()) item {
                    SectionHeading("Recent active days")
                    val max = report.daily.maxOf { it.second }.coerceAtLeast(1)
                    report.daily.takeLast(7).forEach { (date, ms) ->
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)))
                            Text(listeningTime(ms))
                        }
                        LinearProgressIndicator(progress = { ms.toFloat() / max }, modifier = Modifier.fillMaxWidth())
                    }
                }
                if (report.tracks.isNotEmpty()) item { Ranking("Top tracks", report.tracks) }
                if (report.artists.isNotEmpty()) item { Ranking("Top artists", report.artists) }
                if (report.albums.isNotEmpty()) item { Ranking("Top albums", report.albums) }
            }
        }
    }
}

@Composable private fun Ranking(title: String, ranks: List<ListeningRank>) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeading(title)
        ranks.forEachIndexed { index, rank ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text((index + 1).toString(), style = MaterialTheme.typography.labelLarge)
                TrackLabel(rank.label, rank.detail.ifBlank { countLabel(rank.plays, "play") }, Modifier.weight(1f))
                Text(listeningTime(rank.millis), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable private fun WrapStory(year: Int, report: ListeningStats, slide: Int, select: (Int) -> Unit, notice: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var sharing by remember { mutableStateOf(false) }
    val topTrack = report.tracks.firstOrNull()
    val topArtist = report.artists.firstOrNull()
    val topAlbum = report.albums.firstOrNull()
    val slides = remember(year, report) {
        listOf(
            "A year in sound" to "Your $year in Undertone",
            listeningTime(report.millis) to
                "${countLabel(report.plays, "play")} across ${countLabel(report.days.toLong(), "listening day")}",
            (topTrack?.label ?: "Top track") to (topTrack?.detail?.ifBlank { "Your most listened track" }.orEmpty()),
            (topArtist?.label ?: topAlbum?.label ?: trackCount(report.distinctTracks)) to
                (if (topArtist != null) "Your top artist" else if (topAlbum != null) "Your top album" else "In your rotation"),
            countLabel(report.streak.toLong(), "day") to "Your longest listening streak",
            "$year in Undertone" to listOfNotNull(topTrack?.label, topArtist?.label, listeningTime(report.millis)).joinToString(" · ")
        )
    }
    val (title, caption) = slides[slide]
    val shades = listOf(Color(0xFF132D25), Color(0xFF342935), Color(0xFF223648))
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.fillMaxWidth().heightIn(min = 320.dp).clip(RoundedCornerShape(28.dp))
            .background(Brush.verticalGradient(listOf(shades[slide % shades.size], Color(0xFF101D19))))) {
            Image(painterResource(R.drawable.undertone_wrap_rings), null, Modifier.matchParentSize(),
                contentScale = ContentScale.Crop, alpha = 0.44f)
            Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Image(painterResource(R.drawable.ic_undertone_mark), null, Modifier.size(44.dp))
                Text("UNDERTONE WRAP / $year", color = Mist, style = MaterialTheme.typography.labelLarge)
                Text(title, color = Color.White, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold)
                Text(caption, color = Mist, style = MaterialTheme.typography.titleMedium)
            }
        }
        LinearProgressIndicator(progress = { (slide + 1f) / slides.size }, modifier = Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(enabled = slide > 0, onClick = { select(slide - 1) }) { Text("Back") }
            if (slide < slides.lastIndex) Button(onClick = { select(slide + 1) }) { Text("Next") }
            else Button(enabled = !sharing, onClick = {
                val lines = listOfNotNull("My $year Undertone Wrap", "${listeningTime(report.millis)} listened · ${countLabel(report.plays, "play")}",
                    topTrack?.let { "Top track: ${it.label}" }, topArtist?.let { "Top artist: ${it.label}" },
                    topAlbum?.let { "Top album: ${it.label}" }, "Longest streak: ${countLabel(report.streak.toLong(), "day")}")
                sharing = true
                scope.launch {
                    try {
                        shareWrap(context, year, lines)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        notice("Could not share your Wrap.")
                    } finally {
                        sharing = false
                    }
                }
            }) { Text("Share recap") }
        }
    }
}

private fun hourLabel(hour: Int): String =
    LocalTime.of(hour, 0).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

private fun countLabel(count: Long, unit: String): String = if (count == 1L) "$count $unit" else "$count ${unit}s"

private fun listeningTime(ms: Long): String {
    val minutes = ms / 60_000
    return when {
        minutes >= 60 -> "${minutes / 60} hr ${minutes % 60} min"
        minutes > 0 -> "$minutes min"
        else -> "${ms / 1_000} sec"
    }
}
