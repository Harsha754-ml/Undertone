package dev.undertone.data

import android.annotation.SuppressLint
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray

data class Preferences(
    val appearance: String = "System",
    val accent: String = "Stone",
    val albumLayout: String = "Grid",
    val artwork: Boolean = true,
    val start: String = "Home",
    val sort: String = "Recently added",
    val resume: Boolean = true,
    val stopPlaybackOnTaskRemoval: Boolean = true,
    val motion: Boolean = true,
    val glass: Boolean = true,
    val listeningHistory: Boolean = true,
    val hiddenFolders: Set<String> = emptySet(),
    val wifiOnly: Boolean = true,
    val cobaltEnabled: Boolean = false,
    val cobaltConsent: Boolean = false,
    val cobaltInstance: String = "",
    val cobaltApiKey: String = "",
    val folderStyle: String = "Language / Album",
    val jamendo: String = "",
    val server: String = "",
    val serverUser: String = "",
    val serverPassword: String = ""
)

class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("preferences", Context.MODE_PRIVATE)
    private val secrets = DeviceSecrets()
    private val mutable = MutableStateFlow(load())
    val state = mutable.asStateFlow()
    private val recent = MutableStateFlow(readSearches())
    val searches = recent.asStateFlow()

    // Publish the new settings only if SharedPreferences confirms the disk write.
    @SuppressLint("UseKtx")
    @Synchronized fun save(value: Preferences) {
        val edit = prefs.edit()
        edit.putString("appearance", value.appearance)
        edit.putString("accent", value.accent)
        edit.putString("albumLayout", value.albumLayout)
        edit.putBoolean("artwork", value.artwork)
        edit.putString("start", value.start)
        edit.putString("sort", value.sort)
        edit.putBoolean("resume", value.resume)
        edit.putBoolean("stopPlaybackOnTaskRemoval", value.stopPlaybackOnTaskRemoval)
        edit.putBoolean("motion", value.motion)
        edit.putBoolean("glass", value.glass)
        edit.putBoolean("listeningHistory", value.listeningHistory)
        edit.putStringSet("hiddenFolders", value.hiddenFolders)
        edit.putBoolean("wifi", value.wifiOnly)
        edit.putBoolean("cobaltEnabled", value.cobaltEnabled)
        edit.putBoolean("cobaltConsent", value.cobaltConsent)
        edit.putString("cobaltInstance", value.cobaltInstance)
        edit.putString("cobaltApiKey", if (value.cobaltApiKey.isBlank()) "" else secrets.encrypt(value.cobaltApiKey))
        edit.putString("folders", value.folderStyle)
        edit.putString("jamendo", value.jamendo)
        edit.putString("server", value.server)
        edit.putString("user", value.serverUser)
        edit.putString("password", if (value.serverPassword.isBlank()) "" else secrets.encrypt(value.serverPassword))
        check(edit.commit()) { "Could not save settings." }
        mutable.value = value
    }

    @Synchronized fun remember(query: String) {
        recent.value = (listOf(query) + recent.value.filterNot { it.equals(query, true) }).take(8)
        prefs.edit { putString("searches", JSONArray(recent.value).toString()) }
    }

    private fun readSearches(): List<String> = runCatching {
        val array = JSONArray(prefs.getString("searches", "[]"))
        List(array.length()) { array.getString(it) }
    }.getOrDefault(emptyList())

    private fun load() = Preferences(
        appearance = prefs.getString("appearance", "System").orEmpty(),
        accent = prefs.getString("accent", "Stone").orEmpty(),
        albumLayout = prefs.getString("albumLayout", "Grid").orEmpty(),
        artwork = prefs.getBoolean("artwork", true),
        start = prefs.getString("start", "Home").orEmpty(),
        sort = prefs.getString("sort", "Recently added").orEmpty(),
        resume = prefs.getBoolean("resume", true),
        stopPlaybackOnTaskRemoval = prefs.getBoolean("stopPlaybackOnTaskRemoval", true),
        motion = prefs.getBoolean("motion", true),
        glass = prefs.getBoolean("glass", true),
        listeningHistory = prefs.getBoolean("listeningHistory", true),
        hiddenFolders = prefs.getStringSet("hiddenFolders", emptySet()).orEmpty().toSet(),
        wifiOnly = prefs.getBoolean("wifi", true),
        cobaltEnabled = prefs.getBoolean("cobaltEnabled", false),
        cobaltConsent = prefs.getBoolean("cobaltConsent", false),
        cobaltInstance = prefs.getString("cobaltInstance", "").orEmpty(),
        cobaltApiKey = secret("cobaltApiKey"),
        folderStyle = prefs.getString("folders", "Language / Album").orEmpty(),
        jamendo = prefs.getString("jamendo", "").orEmpty(),
        server = prefs.getString("server", "").orEmpty(),
        serverUser = prefs.getString("user", "").orEmpty(),
        serverPassword = secret("password")
    )

    private fun secret(name: String): String =
        prefs.getString(name, "").orEmpty().takeIf(String::isNotBlank)?.let {
            runCatching { secrets.decrypt(it) }.getOrDefault("")
        }.orEmpty()
}

private class DeviceSecrets {
    private val alias = "undertone-provider-credentials"

    @Synchronized private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build())
        }.generateKey()
    }

    fun encrypt(text: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(cipher.iv + cipher.doFinal(text.toByteArray()), Base64.NO_WRAP)
    }

    fun decrypt(text: String): String {
        val bytes = Base64.decode(text, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOf(12)))
        }
        return cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString()
    }
}
