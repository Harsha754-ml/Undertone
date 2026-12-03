# Undertone 0.3.1 hotfix verification

## Builds

Gradle assembled Debug and Release, ran all 26 unit tests for each variant, and completed Android lint with no errors. The installable APK uses debug signing. A locally test-signed Release build also opened a shared YouTube listing and enabled queueing for verified direct audio on the Android 16 emulator.

```text
:app:assembleDebug :app:assembleRelease :app:testDebugUnitTest :app:testReleaseUnitTest :app:lintDebug --offline
BUILD SUCCESSFUL in 44s
```

## Download flow

| Check | Result |
| --- | --- |
| Original V3 regression | Reproduced. The clickable Queue download button reported disabled for a short YouTube URL with a share parameter. |
| Standard, shortened, tracked, Music, Shorts and playlist URLs | Unit tests passed. Public metadata is requested without tracking parameters or silently selecting a different recording. |
| Real YouTube link | The emulator displayed the Blender video title and uploader, the source restriction, and actions to open the listing or search authorized sources. A download action was absent for the listing. |
| Empty and malformed input | Parser tests passed. The review screen renders the relevant guidance before any network check. |
| Metadata request offline | The emulator displayed a connection message and Retry link check. |
| Direct authorized audio | In the Android 16 emulator, the shared public-domain Ogg reached Ready, downloaded, and played with Wi-Fi and mobile data disabled. Its saved SHA-1 was `6b5b7d6dd93f3e5524cc705250b6b96dd8783af3`. [Wikimedia fixture](https://commons.wikimedia.org/wiki/File:440.ogg) |
| Interrupted transfer and auth failures | Coordinator fixture tests cover matching-range fallback, restart on a changed validator, and denial without trying another engine. Provider-specific integration and device-level interruption tests are pending. |
| Native initialization and unavailable formats | APK has no external extraction engine. Android audio inspection validates the completed file, and bytes served by a video-only or unsupported source stay outside the library. |

## Lifecycle

| Check | Android 16 emulator result |
| --- | --- |
| Home, switch apps, screen off, rotate | MediaSession reported the same track playing during each transition. |
| Swipe away with default enabled | Actual launcher gesture removed Undertone's task. Android then showed no Undertone playback service, media session or playback notification. |
| Reopen after task removal | The same track and four-track queue returned paused at the saved position. A second pass with shuffle on and repeat one preserved both settings and restored playback paused at 10,034 ms. |
| Setting disabled | MediaSession kept playing after an actual launcher swipe removed Undertone's task. |
| Force stop | Android stopped playback. The next launch restored the track paused at the latest saved checkpoint of 4,055 ms. |
| Clear all | The emulator launcher removed Undertone's task and the playback service stopped. |
| Download during task removal | A direct audio download queued with connectivity disabled before Clear all. After connectivity returned, the worker completed and recognized identical audio already in the library. |
| Other Android versions and physical phones | The installed system image was Android 16 (API 36). Older Android releases, a secure lock screen, and manufacturer-specific launchers remain unverified. |
