package dev.undertone.network

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject

class ServiceError(message: String, val retry: Boolean = false) : IOException(message)

internal fun httpsUrl(text: String): HttpUrl? = text.trim().toHttpUrlOrNull()?.takeIf {
    it.isHttps && it.username.isEmpty() && it.password.isEmpty()
}

class Http {
    val client = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val request = chain.request()
            chain.proceed(if (request.header("User-Agent") == null) request.newBuilder()
                .header("User-Agent", "Undertone/0.1.0 (Android music player)").build() else request)
        }
        .followSslRedirects(false)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()
    val providers = client.newBuilder().followRedirects(false).callTimeout(35, TimeUnit.SECONDS).build()

    suspend fun json(request: Request): JSONObject {
        return suspendCancellableCoroutine { continuation ->
            val call = providers.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching {
                        response.use {
                            it.requireSuccess()
                            val source = it.body?.source() ?: throw ServiceError("The service sent an empty response.")
                            if (source.request(MAX_JSON_BYTES + 1)) throw ServiceError("The service response is too large.")
                            JSONObject(source.readUtf8())
                        }
                    }
                    continuation.resumeWith(result)
                }
            })
        }
    }

    suspend fun open(request: Request, authenticated: Boolean): Response =
        suspendCancellableCoroutine { continuation ->
            val call = (if (authenticated) client.newBuilder().followRedirects(false).build() else client).newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)
                override fun onResponse(call: Call, response: Response) {
                    continuation.resume(response) { _, unused, _ -> unused.close() }
                }
            })
        }

    private companion object { const val MAX_JSON_BYTES = 4L * 1024 * 1024 }
}

internal fun Response.requireSuccess() {
    if (isSuccessful) return
    throw when (code) {
        401, 403 -> ServiceError("The server denied access. Verify your provider credentials or download permission.")
        404, 410 -> ServiceError("This resource is no longer available.")
        408, 429 -> ServiceError("The provider is busy or rate-limiting requests. Try again later.", true)
        in 500..599 -> ServiceError("The provider is temporarily unavailable.", true)
        else -> ServiceError("The server returned HTTP $code.")
    }
}

internal fun JSONObject.objects(key: String): List<JSONObject> = optJSONArray(key).objects()
internal fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else
    (0 until length()).mapNotNull(::optJSONObject)
internal fun JSONObject.text(key: String): String = if (isNull(key)) "" else optString(key).trim()
