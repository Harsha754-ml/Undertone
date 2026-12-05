package dev.undertone.ui

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.text.DateFormat
import java.util.Date

private data class UpdateRelease(val name: String, val code: Long, val notes: String, val url: String, val size: Long, val sha256: String)
private const val RELEASE_API = "https://api.github.com/repos/Harsha754-ml/Undertone/releases/latest"
private val updateHttp = OkHttpClient()

private fun fetchUpdate(): UpdateRelease {
    fun get(url: String, limit: Long): String {
        val request = Request.Builder().url(url).header("User-Agent", "Undertone-updater").build()
        return updateHttp.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "GitHub returned HTTP ${response.code}" }
            val source = requireNotNull(response.body).source()
            check(!source.request(limit + 1)) { "Release response is too large" }
            source.readUtf8()
        }
    }
    val release = JSONObject(get(RELEASE_API, 1024 * 1024))
    check(!release.optBoolean("draft") && !release.optBoolean("prerelease")) { "Release is not published" }
    val assets = release.getJSONArray("assets")
    val entries = (0 until assets.length()).map { assets.getJSONObject(it) }
    val apk = entries.single { it.getString("name") == "undertone.apk" }
    val metadataAsset = entries.single { it.getString("name") == "update.json" }
    fun trustedUrl(item: JSONObject): String {
        val url = item.getString("browser_download_url")
        val parsed = Uri.parse(url)
        check(parsed.scheme == "https" && parsed.host == "github.com" && parsed.path.orEmpty().startsWith("/Harsha754-ml/Undertone/releases/download/")) { "Invalid release asset URL" }
        return url
    }
    val metadata = JSONObject(get(trustedUrl(metadataAsset), 64 * 1024))
    val hash = metadata.getString("sha256").lowercase()
    check(hash.matches(Regex("[0-9a-f]{64}"))) { "Invalid update checksum" }
    check(apk.getLong("size") > 0) { "Invalid update size" }
    return UpdateRelease(metadata.getString("versionName"), metadata.getLong("versionCode"), release.optString("body"),
        trustedUrl(apk), apk.getLong("size"), hash)
}

@Suppress("DEPRECATION")
private fun verifyApk(context: android.content.Context, file: File, update: UpdateRelease) {
    val pm = context.packageManager
    val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    val archive = requireNotNull(pm.getPackageArchiveInfo(file.path, flags)) { "Invalid APK" }
    val installed = pm.getPackageInfo(context.packageName, flags)
    check(archive.packageName == context.packageName) { "APK package does not match" }
    val code = if (Build.VERSION.SDK_INT >= 28) archive.longVersionCode else archive.versionCode.toLong()
    check(code == update.code && code > if (Build.VERSION.SDK_INT >= 28) installed.longVersionCode else installed.versionCode.toLong()) { "APK version does not match" }
    check(archive.versionName == update.name) { "APK version name does not match" }
    if (Build.VERSION.SDK_INT >= 24) check(archive.applicationInfo!!.minSdkVersion <= Build.VERSION.SDK_INT) { "This update requires a newer Android version" }
    fun signatures(info: android.content.pm.PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
        return signatures.orEmpty().map { it.toByteArray().joinToString("") { b -> "%02x".format(b) } }.toSet()
    }
    check(signatures(installed).isNotEmpty() && signatures(installed) == signatures(archive)) { "Update signing certificate does not match this installation" }
}

@Composable internal fun SoftwareUpdate() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("updates", 0) }
    val packageInfo = remember { context.packageManager.getPackageInfo(context.packageName, 0) }
    @Suppress("DEPRECATION")
    val currentCode = if (Build.VERSION.SDK_INT >= 28) packageInfo.longVersionCode else packageInfo.versionCode.toLong()
    var release by remember { mutableStateOf<UpdateRelease?>(null) }
    var message by remember { mutableStateOf("") }
    var lastChecked by remember { mutableLongStateOf(prefs.getLong("lastChecked", 0)) }
    var progress by remember { mutableFloatStateOf(0f) }
    var job by remember { mutableStateOf<Job?>(null) }
    var busy by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    fun checkUpdates() {
        if (busy) return
        job = scope.launch {
            busy = true
            message = "Checking for updates…"
            release = null
            try {
                release = withContext(Dispatchers.IO) { fetchUpdate() }
                lastChecked = System.currentTimeMillis()
                prefs.edit().putLong("lastChecked", lastChecked).apply()
                message = if (release!!.code > currentCode) "Update available" else "You're up to date."
            } catch (e: Exception) { if (e is CancellationException) throw e; message = e.message ?: "Could not check for updates." }
            finally { busy = false }
        }
    }
    fun download(update: UpdateRelease) {
        job = scope.launch {
            busy = true
            downloading = true
            progress = 0f
            val directory = File(context.cacheDir, "updates").apply { mkdirs() }
            val file = File(directory, "undertone.apk")
            try {
                withContext(Dispatchers.IO) {
                    check(directory.usableSpace > update.size + 10L * 1024 * 1024) { "Not enough storage space" }
                    val request = Request.Builder().url(update.url).header("User-Agent", "Undertone-updater").build()
                    updateHttp.newCall(request).execute().use { response ->
                        check(response.isSuccessful) { "Download failed: HTTP ${response.code}" }
                        val digest = MessageDigest.getInstance("SHA-256")
                        var received = 0L
                        requireNotNull(response.body).byteStream().use { input ->
                            file.outputStream().use { output ->
                                val buffer = ByteArray(32768)
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    received += count
                                    check(received <= update.size) { "Download size mismatch" }
                                    digest.update(buffer, 0, count)
                                    output.write(buffer, 0, count)
                                    progress = received.toFloat() / update.size
                                }
                            }
                        }
                        check(received == update.size && digest.digest().joinToString("") { "%02x".format(it) } == update.sha256) { "APK checksum mismatch" }
                    }
                    verifyApk(context, file, update)
                }
                if (!context.packageManager.canRequestPackageInstalls()) {
                    message = "Allow Undertone to install updates, then select Download & Install again."
                    context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
                } else {
                    val uri = FileProvider.getUriForFile(context, context.packageName + ".updates", file)
                    context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    message = "Confirm installation in Android."
                }
            } catch (e: Exception) {
                file.delete()
                message = if (e is CancellationException) "Download cancelled." else e.message ?: "Update failed. Try again."
            } finally { busy = false; downloading = false }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Current version ${packageInfo.versionName} · build $currentCode")
        Text("Last checked: " + if (lastChecked == 0L) "Never" else DateFormat.getDateTimeInstance().format(Date(lastChecked)))
        release?.let { update ->
            Text("Latest version ${update.name} · build ${update.code}")
            if (update.code > currentCode) {
                Text("Download size: ${android.text.format.Formatter.formatFileSize(context, update.size)}")
                if (update.notes.isNotBlank()) Text(update.notes)
            }
        }
        if (message.isNotBlank()) Text(message)
        if (downloading) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (downloading) TextButton(onClick = { job?.cancel() }) { Text("Cancel download") }
            else {
                OutlinedButton(onClick = { checkUpdates() }, enabled = !busy) { Text(if (message.contains("failed", true)) "Retry" else "Check for updates") }
                release?.takeIf { it.code > currentCode }?.let { update ->
                    Button(onClick = { download(update) }, enabled = !busy) { Text("Download & Install") }
                }
            }
        }
        TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Harsha754-ml/Undertone/releases"))) }) { Text("View changelog") }
    }
}
