package dev.undertone

import android.app.Application
import androidx.room.Room
import dev.undertone.data.Library
import dev.undertone.data.ImportQueue
import dev.undertone.data.LibraryDatabase
import dev.undertone.data.Settings
import dev.undertone.download.Downloads
import dev.undertone.network.CatalogSearch
import dev.undertone.network.Http
import dev.undertone.network.MusicBrainz
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class UndertoneApplication : Application() {
    val settings by lazy { Settings(this) }
    internal val listeningHistory by lazy { dev.undertone.data.ListeningHistory(this) }
    val library by lazy {
        Library(this, Room.databaseBuilder(this, LibraryDatabase::class.java, "undertone.db")
            .addMigrations(LibraryDatabase.migration1To2).build().library())
    }
    val http by lazy { Http() }
    val musicBrainz by lazy { MusicBrainz(http) }
    val search by lazy { CatalogSearch(http, musicBrainz) }
    val downloads by lazy { Downloads(this) }
    internal val localYtDlp by lazy { dev.undertone.download.LocalYtDlp(this) }
    internal val imports by lazy {
        ImportQueue(contentResolver, library, CoroutineScope(Dispatchers.Main.immediate + SupervisorJob()))
    }
}
