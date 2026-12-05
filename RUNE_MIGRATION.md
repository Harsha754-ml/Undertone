# Rune migration

The migration is isolated on `codex/rune-migration`. The original Android implementation at commit `2cdcb91` remains the entry point. The development preview is opt-in and does not replace the app's navigation or services.

## Baseline

The original debug APK, debug unit tests and debug lint passed locally. One Android 16 emulator cold launch reported 4,771 ms and 62,001 KiB total PSS immediately after launch. These are single observations on an emulator, not performance benchmarks. The debug APK was 17,213,416 bytes. A baseline screenshot is saved locally under the ignored `build/undertone-baseline.png`; scroll frame timing, other screens, physical devices and release performance have not yet been measured.

## Current inventory

Every item below still uses the existing Android implementation. Rune equivalents and bridge contracts require implementation and verification.

| Feature | Current implementation and behavior | Migration and testing |
| --- | --- | --- |
| Navigation and Home | `ui/MusicApp.kt` owns Home, Library, Playlists, Search and Downloads destinations, responsive rail/bar, recent/favorites, quick actions, permission prompt, snackbar and Back. | Rune navigation, state restoration, permissions, small and wide layouts, empty and populated libraries. |
| Library | `ui/LibraryV2.kt`, `ui/LibraryScreens.kt`, `data/Library.kt` cover filtering, scans, audio imports and track actions. | Bridge paged/stable library state and commands, document picker, metadata edits and large collections. |
| Playback and queue | `ui/PlayerScreens.kt`, `ui/MusicViewModel.kt`, `playback/PlaybackService.kt` own mini-player, now playing, seek, shuffle/repeat and queue presentation. Media3 service owns playback. | Bridge snapshots and commands without recreating the player, validate lifecycle, lock screen, Bluetooth and accessibility. |
| Playlists and transfer | `ui/PlaylistScreens.kt`, `transfer/TransferViewModel.kt`, `transfer/PlaylistImport.kt` implement file selection, matching, review, unresolved entries and playlist actions. | Preserve SAF grants, progress, matching, list updates and dialogs. |
| Search and versions | `ui/DiscoveryScreens.kt`, `network/MusicSources.kt` provide local/provider search, version dialog and previews. | Async search bridge, loading/error states, cancellation and previews. |
| Download flow | `ui/LibraryScreens.kt`, `ui/DownloadLinkDialog.kt`, `download/` cover URL review, authorized sources, workers and transfer status. | Preserve WorkManager independence, cancellation, file validation, retry and offline playback. |
| Settings and updater | `ui/SettingsScreen.kt`, `ui/SoftwareUpdate.kt`, `data/Settings.kt` expose preferences, provider credentials, sponsorship and update check/install. | Preserve values, system installation permission, certificate verification, progress and error flows. |
| Shared controls and theme | `ui/Design.kt`, `ui/PlayerScreens.kt`, Android vector resources and Material 3 implement typography, artwork, icons, controls and motion. | Replace with Rune tokens and accessible mobile components only after render, font, contrast and motion tests. |
| System entry points | `MainActivity.kt`, `navigation/AppShortcut.kt`, manifest, `res/xml/shortcuts.xml` handle share intents, shortcuts, splash, lifecycle and media permissions. | Preserve system contracts, picker results, permission handling and shortcuts in the Android host. |
| Application state and storage | `UndertoneApplication.kt`, `data/LibraryDatabase.kt`, `data/ImportQueue.kt`, settings and ViewModels own Room, import queue and state. | Keep Kotlin authoritative, avoid destructive migrations and batch changes across a typed JNI contract. |

The app currently has direct HTTPS, Jamendo and OpenSubsonic download pathways. Its repository does not currently contain yt-dlp, youtubedl-android or FFmpeg integrations.

## Rune feasibility

The official Rune source is pinned as the `third_party/rune` submodule. Its Android host uses a SurfaceView, JNI and Choreographer. It includes GLES and Vulkan paths and an Android accessibility adapter. Their behavior on Undertone devices remains to be tested.

The opt-in `-PrunePreview=true` debug configuration adds Rune's Android host and a separate Rust preview surface. It leaves the regular launcher and release build unchanged. The preview is an integration test, not a migrated app screen. Rune revision `1063cb9b76606425641dd7bc19b3b65215a86c08`, Rust 1.99.1 and Android NDK 28.2.13676358 are pinned. The official upstream Android example compiled for x86_64, and its ELF load segments reported 16 KB alignment.

The Undertone debug preview builds and installs over the emulator's existing app. On the Android 16 x86_64 emulator, the ordinary debug build failed during GPU startup with a SIGSEGV at `vk_common_SetDebugUtilsObjectNameEXT` in `/vendor/lib64/hw/vulkan.ranchu.so`. The screen remained black and the process was killed after an ANR. A separate diagnostic build with `CARGO_PROFILE_DEV_DEBUG_ASSERTIONS=false` rendered the preview, responded to a touch, retained the displayed touch state through Home and return, and returned to the launcher on Back. This diagnostic setting is not a production fix or a validation of other Vulkan drivers. The original Undertone entry point reopened with its test track after the crash.

A text input was added to the preview and the diagnostic build compiled, but the emulator rejected its installation with insufficient storage. Keyboard, rotation, TalkBack, GLES, arm64, API 26 and physical-device results remain unverified. The initial native builds also exhausted workspace disk space, so the preview's debug profile omits symbols and incremental compilation. The emulator's low-storage threshold was temporarily changed for the earlier diagnostic install and restored afterward.

Required release gates include Android touch, text and keyboard, Back, rotation, surface lifecycle, accessibility, API 26, x86_64 and arm64, 16 KB pages, business-logic parity, signed in-place updates and actual performance comparison. Until those gates pass, the Compose entry point remains authoritative and no Rune release should be published.
