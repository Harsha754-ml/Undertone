package dev.undertone.download

import java.io.InputStream
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request

internal interface TransferEngine {
    val label: String
    suspend fun <T> receive(request: Request, read: suspend (TransferResponse) -> T): T
}

internal class TransferResponse(
    val status: Int,
    val length: Long,
    val header: (String) -> String?,
    val body: () -> InputStream?
)

internal class OkHttpTransfer(client: OkHttpClient) : TransferEngine {
    override val label = "OkHttp"
    private val client = client.newBuilder().followRedirects(false).build()

    override suspend fun <T> receive(request: Request, read: suspend (TransferResponse) -> T): T {
        val call = client.newCall(request)
        return cancelTransport(call::cancel) {
            call.execute().use { response ->
                read(TransferResponse(response.code, response.body?.contentLength() ?: -1, response::header) {
                    response.body?.byteStream()
                })
            }
        }
    }
}

internal class PlatformHttpsTransfer : TransferEngine {
    override val label = "Android HTTPS"

    override suspend fun <T> receive(request: Request, read: suspend (TransferResponse) -> T): T {
        val connection = request.url.toUrl().openConnection() as HttpsURLConnection
        connection.instanceFollowRedirects = false
        connection.useCaches = false
        connection.connectTimeout = 12_000
        connection.readTimeout = 25_000
        request.headers.forEach { (name, value) -> connection.addRequestProperty(name, value) }
        return cancelTransport(connection::disconnect) {
            try {
                val status = connection.responseCode
                val length = connection.getHeaderField("Content-Length")?.toLongOrNull() ?: -1
                read(TransferResponse(status, length, connection::getHeaderField) {
                    if (status in 200..299) connection.inputStream else null
                })
            } finally {
                connection.disconnect()
            }
        }
    }
}

private suspend fun <T> cancelTransport(close: () -> Unit, block: suspend () -> T): T = coroutineScope {
    val watcher = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
        try {
            awaitCancellation()
        } finally {
            close()
        }
    }
    try {
        block()
    } finally {
        watcher.cancel()
    }
}
