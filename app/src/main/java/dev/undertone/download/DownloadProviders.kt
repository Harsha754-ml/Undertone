package dev.undertone.download

import dev.undertone.data.Preferences
import dev.undertone.network.*
import okhttp3.Request

internal data class DownloadSelection(val source: String, val resource: String, val origin: String, val format: String)

internal interface DownloadProvider {
    val name: String
    val authenticated: Boolean get() = false
    val trustedResolution: Boolean get() = false
    val refreshesLinks: Boolean get() = false
    suspend fun request(selection: DownloadSelection, settings: Preferences): Request
}

internal class DownloadProviders(http: Http) {
    private val sources = listOf(DirectProvider, JamendoProvider(http), PersonalServerProvider(http), CobaltProvider(CobaltEngine(http))).associateBy { it.name }

    fun resolve(name: String): DownloadProvider = sources[name] ?: throw ServiceError("This source does not offer downloads.")

    private object DirectProvider : DownloadProvider {
        override val name = DIRECT

        override suspend fun request(selection: DownloadSelection, settings: Preferences): Request {
            val link = parseDownloadLink(selection.resource) as? DownloadLink.Direct
                ?: throw ServiceError("This source does not provide a direct HTTPS audio file.")
            return Request.Builder().url(link.url).build()
        }
    }

    private class JamendoProvider(private val http: Http) : DownloadProvider {
        override val name = JAMENDO
        override val refreshesLinks = true

        override suspend fun request(selection: DownloadSelection, settings: Preferences): Request {
            if (settings.jamendo.isBlank()) throw ServiceError("Set the Jamendo client ID before downloading.")
            if (selection.format !in setOf("", "mp32", "flac")) throw ServiceError("This quality option is unavailable.")
            return JamendoSource(http, settings.jamendo).download(selection.resource, selection.format.ifBlank { "mp32" })
        }
    }

    private class PersonalServerProvider(private val http: Http) : DownloadProvider {
        override val name = SERVER
        override val authenticated = true

        override suspend fun request(selection: DownloadSelection, settings: Preferences): Request {
            if (selection.origin != serverIdentity(settings.server, settings.serverUser)) {
                throw ServiceError("Restore the original HTTPS server settings or search again.")
            }
            return SubsonicSource(http, settings).download(selection.resource)
        }
    }

    private class CobaltProvider(private val engine: CobaltEngine) : DownloadProvider {
        override val name = COBALT
        override val trustedResolution = true

        override suspend fun request(selection: DownloadSelection, settings: Preferences): Request {
            val media = engine.resolve(selection.resource, settings)
            return Request.Builder().url(media.url).header("Accept", "audio/*, application/octet-stream")
                .apply {
                    val instance = dev.undertone.network.httpsUrl(settings.cobaltInstance)
                    if (instance?.host == media.url.host && settings.cobaltApiKey.isNotBlank()) {
                        header("Authorization", "Api-Key ${settings.cobaltApiKey}")
                    }
                }.build()
        }
    }
}

internal const val COBALT = "cobalt"
internal const val YTDLP = "yt-dlp"
