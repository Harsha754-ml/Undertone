package dev.undertone.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.SystemClock
import androidx.media3.common.MediaItem
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class ListeningTrack(val id: String, val title: String, val artist: String, val album: String) {
    constructor(item: MediaItem) : this(item.mediaId, item.mediaMetadata.title?.toString().orEmpty(),
        item.mediaMetadata.artist?.toString().orEmpty(), item.mediaMetadata.albumTitle?.toString().orEmpty())
}

internal data class ListeningRank(val label: String, val detail: String, val millis: Long, val plays: Long)

internal data class ListeningStats(
    val millis: Long,
    val plays: Long,
    val days: Int,
    val streak: Int,
    val peakHour: Int?,
    val tracks: List<ListeningRank>,
    val artists: List<ListeningRank>,
    val albums: List<ListeningRank>,
    val daily: List<Pair<LocalDate, Long>>,
    val distinctTracks: Int
)

internal class ListeningHistory(context: Context) : SQLiteOpenHelper(context, "listening.db", null, 1) {
    private val disk = Dispatchers.IO.limitedParallelism(1)
    private val writer = CoroutineScope(SupervisorJob() + disk)
    private val revisions = MutableStateFlow(0L)
    val changes = revisions.asStateFlow()
    private var clearedAt = 0L

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE listening (
                day INTEGER NOT NULL, hour INTEGER NOT NULL, id TEXT NOT NULL,
                title TEXT NOT NULL, artist TEXT NOT NULL, album TEXT NOT NULL,
                millis INTEGER NOT NULL, plays INTEGER NOT NULL,
                PRIMARY KEY(day, hour, id)
            ) WITHOUT ROWID
        """.trimIndent())
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun record(track: ListeningTrack, endMillis: Long, elapsedStart: Long, elapsedEnd: Long, newPlay: Boolean) {
        if (track.id.isBlank()) return
        writer.launch {
            try {
                val cutoff = clearedAt
                val listenedMillis = (elapsedEnd - maxOf(elapsedStart, cutoff)).coerceAtLeast(0)
                if (listenedMillis == 0L) return@launch
                val zone = ZoneId.systemDefault()
                var start = Instant.ofEpochMilli(endMillis - listenedMillis)
                val end = Instant.ofEpochMilli(endMillis)
                var plays = if (newPlay && elapsedStart >= cutoff) 1 else 0
                val db = writableDatabase
                db.beginTransaction()
                try {
                    do {
                        val local = start.atZone(zone)
                        val boundary = local.truncatedTo(ChronoUnit.HOURS).plusHours(1).toInstant()
                        val until = minOf(boundary, end)
                        val day = local.toLocalDate().toEpochDay()
                        db.execSQL("INSERT OR IGNORE INTO listening VALUES (?, ?, ?, ?, ?, ?, 0, 0)",
                            arrayOf<Any>(day, local.hour, track.id, track.title, track.artist, track.album))
                        db.execSQL("UPDATE listening SET millis=millis+?, plays=plays+?, title=?, artist=?, album=? WHERE day=? AND hour=? AND id=?",
                            arrayOf<Any>(until.toEpochMilli() - start.toEpochMilli(), plays, track.title, track.artist,
                                track.album, day, local.hour, track.id))
                        start = until
                        plays = 0
                    } while (start < end)
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
                revisions.value++
            } catch (error: android.database.sqlite.SQLiteException) {
                android.util.Log.w("ListeningHistory", "Could not save listening history", error)
            }
        }
    }

    suspend fun clear() {
        withContext(disk) {
            writableDatabase.delete("listening", null, null)
            clearedAt = SystemClock.elapsedRealtime()
            revisions.value++
        }
    }

    suspend fun load(from: LocalDate?, through: LocalDate): ListeningStats = withContext(disk) {
        val tracks = mutableMapOf<String, ListeningRank>()
        val artists = mutableMapOf<String, ListeningRank>()
        val albums = mutableMapOf<Pair<String, String>, ListeningRank>()
        val days = sortedMapOf<LocalDate, Long>()
        val hours = LongArray(24)
        fun <K> MutableMap<K, ListeningRank>.add(key: K, label: String, detail: String, ms: Long, plays: Long) {
            val previous = this[key]
            this[key] = ListeningRank(label, detail, ms + (previous?.millis ?: 0), plays + (previous?.plays ?: 0))
        }
        var plays = 0L
        readableDatabase.rawQuery(
            "SELECT day, hour, id, title, artist, album, millis, plays FROM listening WHERE day BETWEEN ? AND ? ORDER BY day, hour",
            arrayOf((from?.toEpochDay() ?: Long.MIN_VALUE).toString(), through.toEpochDay().toString())
        ).use { rows ->
            val coroutine = currentCoroutineContext()
            while (rows.moveToNext()) {
                coroutine.ensureActive()
                val day = LocalDate.ofEpochDay(rows.getLong(0))
                val ms = rows.getLong(6)
                val count = rows.getLong(7)
                val title = rows.getString(3).ifBlank { "Untitled track" }
                val artist = rows.getString(4)
                val album = rows.getString(5)
                tracks.add(rows.getString(2), title, artist, ms, count)
                if (artist.isNotBlank()) artists.add(artist, artist, "", ms, count)
                if (album.isNotBlank()) albums.add(artist to album, album, artist, ms, count)
                hours[rows.getInt(1)] += ms
                if (ms > 0) days[day] = (days[day] ?: 0) + ms
                plays += count
            }
        }
        var current = 0
        var longest = 0
        var previous: LocalDate? = null
        for (day in days.keys) {
            current = if (previous?.plusDays(1) == day) current + 1 else 1
            longest = maxOf(longest, current)
            previous = day
        }
        fun Collection<ListeningRank>.top() = sortedWith(compareByDescending<ListeningRank> { it.millis }
            .thenByDescending { it.plays }.thenBy { it.label }).take(10)
        ListeningStats(days.values.sum(), plays, days.size, longest, hours.indices.maxByOrNull { hours[it] }
            ?.takeIf { hours[it] > 0 }, tracks.values.top(), artists.values.top(), albums.values.top(),
            days.entries.takeLastDays(), tracks.size)
    }

    private fun Set<Map.Entry<LocalDate, Long>>.takeLastDays() =
        toList().takeLast(14).map { it.key to it.value }
}
