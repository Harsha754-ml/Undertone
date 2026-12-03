package dev.undertone.navigation

internal enum class AppShortcut(val action: String) {
    Shuffle("dev.undertone.action.SHUFFLE_ALL"),
    Downloads("dev.undertone.action.OPEN_DOWNLOADS");

    companion object {
        fun from(action: String?) = entries.firstOrNull { it.action == action }
    }
}
