package dev.undertone.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import dev.undertone.network.ServiceError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class ImportStage { Queued, Importing, Saved, Failed }

internal data class AudioImport(
    val uri: Uri, val name: String = "Audio file", val stage: ImportStage = ImportStage.Queued,
    val progress: Int = -1, val trackId: String = "", val message: String = ""
)

internal class ImportQueue(
    private val resolver: ContentResolver,
    private val library: Library,
    private val scope: CoroutineScope
) {
    private val pending = ArrayDeque<Uri>()
    private val current = MutableStateFlow<List<AudioImport>>(emptyList())
    val state = current.asStateFlow()
    private var worker: Job? = null

    fun enqueue(uris: List<Uri>) {
        val active = current.value.filter { it.stage == ImportStage.Queued || it.stage == ImportStage.Importing }
            .mapTo(hashSetOf(), AudioImport::uri)
        val fresh = uris.filter { it.scheme == "content" && active.add(it) }
        if (fresh.isEmpty()) return
        pending.addAll(fresh)
        val ids = fresh.toHashSet()
        current.update { fresh.map { uri -> AudioImport(uri) } + it.filterNot { entry -> entry.uri in ids } }
        if (worker?.isActive == true) return
        worker = scope.launch {
            while (pending.isNotEmpty()) {
                val uri = pending.removeFirst()
                val name = withContext(Dispatchers.IO) {
                    runCatching {
                        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                            if (it.moveToFirst()) it.getString(0) else null
                        }
                    }.getOrNull()
                }.orEmpty().ifBlank { "Audio file" }
                update(uri) { it.copy(name = name, stage = ImportStage.Importing) }
                try {
                    val track = library.import(uri) { progress -> update(uri) { it.copy(progress = progress) } }
                    update(uri) { it.copy(stage = ImportStage.Saved, trackId = track.id) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val message = (e as? ServiceError)?.message ?: "Check that the file is still available, or pick it again."
                    update(uri) { it.copy(stage = ImportStage.Failed, message = message) }
                }
            }
            current.update { it.take(30) }
        }
    }

    private fun update(uri: Uri, change: (AudioImport) -> AudioImport) {
        current.update { entries -> entries.map { if (it.uri == uri) change(it) else it } }
    }

}
