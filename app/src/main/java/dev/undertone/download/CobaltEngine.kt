package dev.undertone.download

import dev.undertone.data.Preferences
import dev.undertone.network.Http
import dev.undertone.network.ServiceError
import dev.undertone.network.httpsUrl
import dev.undertone.network.text
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

internal data class CobaltMedia(
    val url: okhttp3.HttpUrl,
    val filename: String,
    val mimeType: String = ""
)

/** Uses only an instance the user configured and explicitly enabled. */
internal class CobaltEngine(private val http: Http) {
    suspend fun resolve(source: String, settings: Preferences): CobaltMedia {
        if (!settings.cobaltEnabled || !settings.cobaltConsent) {
            throw ServiceError("Enable Cobalt and consent to sending links to your configured instance in Settings.")
        }
        val sourceUrl = httpsUrl(source) ?: throw ServiceError("Enter a valid HTTPS media link.")
        val base = instance(settings.cobaltInstance)
        val endpoint = base
        val body = JSONObject().put("url", sourceUrl.toString()).put("downloadMode", "audio")
            .put("audioFormat", "best").put("localProcessing", "disabled")
            .toString().toRequestBody(JSON)
        val request = Request.Builder().url(endpoint).header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .apply { settings.cobaltApiKey.takeIf(String::isNotBlank)?.let { header("Authorization", "Api-Key $it") } }
            .post(body).build()
        val response = try {
            http.json(request)
        } catch (error: ServiceError) {
            throw when {
                error.message?.contains("rate-limit", true) == true -> ServiceError("The configured media instance is rate-limiting requests. Try again later.", true)
                else -> error
            }
        }
        return parseCobaltMedia(response, base)
    }

    suspend fun check(settings: Preferences): String {
        if (!settings.cobaltEnabled || !settings.cobaltConsent) {
            throw ServiceError("Enable Cobalt and save your consent before checking the instance.")
        }
        val base = instance(settings.cobaltInstance)
        val request = Request.Builder().url(base).header("Accept", "application/json")
            .apply { settings.cobaltApiKey.takeIf(String::isNotBlank)?.let { header("Authorization", "Api-Key $it") } }
            .get().build()
        val response = http.json(request)
        val service = response.optJSONObject("cobalt") ?: throw ServiceError("This URL did not respond as a Cobalt API instance.")
        return service.text("version").takeIf(String::isNotBlank)?.let { "Connected · Cobalt $it" }
            ?: "Connected to Cobalt"
    }

    private fun instance(value: String): okhttp3.HttpUrl {
        val url = httpsUrl(value) ?: throw ServiceError("Set a valid HTTPS Cobalt instance URL in Settings.")
        if (url.query != null || url.fragment != null || url.encodedPath.split('/').any { it == ".." }) {
            throw ServiceError("Use a base URL without query parameters or fragments.")
        }
        return url.newBuilder().encodedPath(url.encodedPath.trimEnd('/') + "/").build()
    }

    private companion object { val JSON = "application/json; charset=utf-8".toMediaType() }
}

internal fun parseCobaltMedia(response: JSONObject, base: okhttp3.HttpUrl): CobaltMedia = when (response.text("status")) {
    "tunnel", "redirect" -> {
        val resolved = response.text("url").take(8_000).let { base.resolve(it) }
            ?: throw ServiceError("The configured instance returned an invalid media URL.")
        if (!resolved.isHttps || resolved.username.isNotEmpty() || resolved.password.isNotEmpty()) {
            throw ServiceError("The configured instance returned an insecure media URL.")
        }
        val filename = safeCobaltFilename(response.text("filename"))
            ?: throw ServiceError("The configured instance did not provide a usable audio filename.")
        CobaltMedia(resolved, filename)
    }
    "picker" -> throw ServiceError("This link contains multiple media items. Choose one item in the source app and share it again.")
    "local-processing" -> throw ServiceError("This result needs local media processing, which is not available in this build.")
    "error" -> throw ServiceError(cobaltError(response.optJSONObject("error")?.text("code").orEmpty()))
    else -> throw ServiceError("The configured instance returned an unsupported response.")
}

private fun safeCobaltFilename(value: String): String? = value.take(240)
    .substringAfterLast('/').substringAfterLast('\\')
    .replace(Regex("[\\u0000-\\u001f\\u007f]"), "")
    .trim().takeIf { it.isNotBlank() && it !in setOf(".", "..") }

private fun cobaltError(code: String): String = when {
    code.contains("rate", true) || code.contains("limit", true) -> "The configured media instance is rate-limiting requests. Try again later."
    code.contains("url", true) || code.contains("unsupported", true) -> "This media link is unsupported by the configured instance."
    code.contains("private", true) || code.contains("unavailable", true) -> "This media is private or unavailable to the configured instance."
    code.contains("auth", true) -> "The configured media instance requires a valid API key."
    code.isBlank() -> "The configured media instance could not process this link."
    else -> "The configured media instance could not process this link ($code)."
}
