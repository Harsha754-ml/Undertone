package dev.undertone.data

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(indices = [Index("sha256", unique = true)])
data class Track(
    @PrimaryKey val id: String,
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val composer: String,
    val genre: String,
    val year: String,
    val durationMs: Long,
    val size: Long,
    val bitrate: Long,
    val format: String,
    val artwork: String,
    val sha256: String?,
    val language: String = "",
    val movie: String = "",
    val folder: String = "",
    val recordingId: String = "",
    val favorite: Boolean = false,
    val addedAt: Long = System.currentTimeMillis(),
    val playedAt: Long = 0
)

@Entity
data class RecognitionEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val resultJson: String,
    val accepted: Boolean? = null,
    val detectedAt: Long = System.currentTimeMillis()
)

@Entity
data class Playlist(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String)

@Entity(
    primaryKeys = ["playlistId", "trackId"],
    foreignKeys = [
        ForeignKey(entity = Playlist::class, parentColumns = ["id"], childColumns = ["playlistId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = Track::class, parentColumns = ["id"], childColumns = ["trackId"], onDelete = ForeignKey.CASCADE)
    ],
    indices = [Index("trackId")]
)
data class PlaylistEntry(val playlistId: Long, val trackId: String, val position: Long = System.currentTimeMillis())

@Entity(
    primaryKeys = ["playlistId", "position"],
    foreignKeys = [ForeignKey(
        entity = Playlist::class, parentColumns = ["id"], childColumns = ["playlistId"], onDelete = ForeignKey.CASCADE
    )]
)
data class UnresolvedSong(
    val playlistId: Long, val position: Long, val title: String, val artist: String,
    val album: String, val isrc: String, val durationMs: Long
)

@Dao
interface LibraryDao {
    @Query("SELECT * FROM Track ORDER BY addedAt DESC") fun observeTracks(): Flow<List<Track>>
    @Query("SELECT * FROM Track ORDER BY addedAt DESC") suspend fun allTracks(): List<Track>
    @Query("SELECT * FROM Track WHERE id = :id") suspend fun track(id: String): Track?
    @Query("SELECT * FROM Track WHERE sha256 = :hash LIMIT 1") suspend fun byHash(hash: String): Track?
    @Query("SELECT * FROM Track WHERE recordingId = :recordingId LIMIT 1") suspend fun byRecording(recordingId: String): Track?
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertTrack(track: Track): Long
    @Query("DELETE FROM Track WHERE id = :id") suspend fun deleteTrack(id: String)
    @Query("UPDATE Track SET favorite = NOT favorite WHERE id = :id") suspend fun favorite(id: String)
    @Query("UPDATE Track SET favorite = 1 WHERE id IN (:ids)") suspend fun favoriteBatch(ids: List<String>)
    @Query("SELECT * FROM Track WHERE id IN (:ids)") suspend fun tracksById(ids: List<String>): List<Track>
    @Query("UPDATE Track SET playedAt = :time WHERE id = :id") suspend fun markPlayed(id: String, time: Long)
    @Query("""
        UPDATE Track SET title = :title, artist = :artist, album = :album, movie = :movie, composer = :composer,
        language = :language, year = :year, genre = :genre WHERE id = :id
    """)
    suspend fun edit(id: String, title: String, artist: String, album: String, movie: String, composer: String, language: String, year: String, genre: String)

    @Insert suspend fun saveRecognition(entry: RecognitionEntry): Long
    @Query("UPDATE RecognitionEntry SET accepted = :accepted WHERE id = :id") suspend fun confirm(id: Long, accepted: Boolean)
    @Query("SELECT * FROM RecognitionEntry ORDER BY detectedAt DESC LIMIT 100") fun history(): Flow<List<RecognitionEntry>>
    @Query("DELETE FROM RecognitionEntry") suspend fun clearHistory()

    @Query("SELECT * FROM Playlist ORDER BY name COLLATE NOCASE") fun playlists(): Flow<List<Playlist>>
    @Query("SELECT * FROM PlaylistEntry ORDER BY position, trackId") fun playlistEntries(): Flow<List<PlaylistEntry>>
    @Insert suspend fun createPlaylist(playlist: Playlist): Long
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addToPlaylist(entry: PlaylistEntry)
    @Query("DELETE FROM PlaylistEntry WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun removeFromPlaylist(playlistId: Long, trackId: String)
    @Query("DELETE FROM Playlist WHERE id = :id") suspend fun deletePlaylist(id: Long)

    @Query("SELECT * FROM UnresolvedSong ORDER BY position")
    fun unresolvedSongs(): Flow<List<UnresolvedSong>>

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addPlaylistEntries(entries: List<PlaylistEntry>)
    @Insert suspend fun addUnresolvedSongs(entries: List<UnresolvedSong>)
    @Query("DELETE FROM UnresolvedSong WHERE playlistId = :id AND position = :position")
    suspend fun dismissUnresolved(id: Long, position: Long)

    @Transaction
    suspend fun favoriteTracks(ids: List<String>) {
        ids.chunked(400).forEach { favoriteBatch(it) }
    }

    @Transaction
    suspend fun importPlaylist(name: String, available: List<PlaylistEntry>, unresolved: List<UnresolvedSong>): Long {
        val id = createPlaylist(Playlist(name = name))
        addPlaylistEntries(available.map { it.copy(playlistId = id) })
        addUnresolvedSongs(unresolved.map { it.copy(playlistId = id) })
        return id
    }

    @Transaction
    suspend fun resolvePlaylistSong(song: UnresolvedSong, trackId: String) {
        addToPlaylist(PlaylistEntry(song.playlistId, trackId, song.position))
        dismissUnresolved(song.playlistId, song.position)
    }
}

@Database(entities = [Track::class, RecognitionEntry::class, Playlist::class, PlaylistEntry::class, UnresolvedSong::class], version = 2)
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun library(): LibraryDao

    companion object {
        val migration1To2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS UnresolvedSong (
                        playlistId INTEGER NOT NULL, position INTEGER NOT NULL, title TEXT NOT NULL,
                        artist TEXT NOT NULL, album TEXT NOT NULL, isrc TEXT NOT NULL, durationMs INTEGER NOT NULL,
                        PRIMARY KEY(playlistId, position),
                        FOREIGN KEY(playlistId) REFERENCES Playlist(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
            }
        }
    }
}
