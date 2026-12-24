package com.lastwave.app.data.local

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.lastwave.app.R

/** User-selected launcher actions. The playlist itself is always read at launch time. */
object LauncherShortcuts {
    const val ACTION_RECENT = "dev.undertone.player.SHORTCUT_RECENT"
    const val ACTION_SHUFFLE = "dev.undertone.player.SHORTCUT_SHUFFLE"
    private const val PREFS = "launcher_shortcuts"
    private const val RECENT = "recent"
    private const val SHUFFLE = "shuffle"
    private const val PLAYLIST = "playlist"

    fun recentEnabled(context: Context) = context.getSharedPreferences(PREFS, 0).getBoolean(RECENT, true)
    fun shuffleEnabled(context: Context) = context.getSharedPreferences(PREFS, 0).getBoolean(SHUFFLE, false)
    fun playlistId(context: Context) = context.getSharedPreferences(PREFS, 0).getLong(PLAYLIST, -1L)
    fun setRecent(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, 0).edit().putBoolean(RECENT, enabled).apply()
        refresh(context)
    }
    fun setShuffle(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, 0).edit().putBoolean(SHUFFLE, enabled).apply()
        refresh(context)
    }
    fun setPlaylist(context: Context, id: Long) {
        context.getSharedPreferences(PREFS, 0).edit().putLong(PLAYLIST, id).apply()
        refresh(context)
    }

    fun refresh(context: Context): Boolean = runCatching {
        val launcher = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: return false
        val activity = launcher.component ?: return false
        val shortcuts = mutableListOf<ShortcutInfoCompat>()
        fun shortcut(id: String, label: String, action: String) = ShortcutInfoCompat.Builder(context, id)
            .setShortLabel(label)
            .setIcon(IconCompat.createWithResource(context, R.drawable.ic_launcher_logo))
            .setActivity(activity)
            .setIntent(Intent(launcher).setAction(action))
            .build()
        if (recentEnabled(context)) shortcuts += shortcut("recent", "Recently played", ACTION_RECENT)
        if (shuffleEnabled(context) && playlistId(context) >= 0) shortcuts += shortcut("shuffle", "Shuffle playlist", ACTION_SHUFFLE)
        ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts)
    }.getOrDefault(false)
}
