# Testing Undertone V2

## Automated checks

Run `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug`. Tests cover CSV escaping, generic JSON, M3U, Spotify export metadata, local match confidence, disambiguation, and the existing source parsing and recording identity rules.

## Android 16 emulator results

- Installed V2 over V1. The imported WAV, prior download and restored playback state remained available.
- Opened a Spotify-format fixture containing two playlists. Saved one with a reviewed local match and one unresolved track. The saved playlist showed both, and the matched track played with Wi-Fi and mobile data disabled.
- Confirmed that both actions appear in the launcher's long-press menu. Open Downloads showed the queue and Shuffle All started local playback.
- Imported the same WAV again. The queue marked the file ready, and the private audio file count stayed at one.
- Saved AMOLED appearance and confirmed the Sponsor and Contributing sections were reachable in Settings.
- Measured three force-stopped launches per debug version. The medians were 5.75 s for V1 and 5.82 s for V2. The timings were comparable in this small sample.

## Device checks

- Upgrade from an installation signed with the same key. Confirm that V1 tracks, playlists, favorites and playback state are still visible.
- Play local audio with Wi-Fi and mobile data disabled. Test seeking, shuffle, all repeat modes, favorites, queue and Media3 system controls.
- Long-press the Android launcher icon and use **Shuffle all** and **Open downloads**. Test both a cold launch and an app already open.
- Transfer a Spotify account export containing multiple playlists. Choose a playlist, review a matching track, save an unresolved track, and reopen the playlist. Add audio for the missing entry and choose **Check library again**.
- Import the same local file twice and verify a single library item. Import shared audio from Files, then try a corrupted file and retry.
- Queue an authorized HTTPS file and verify file publication and offline playback. Test network interruption and the unmetered-network setting.
- Open Settings. Test appearance, wallpaper accents, artwork visibility, folder hiding, library sorting, grid and list layout, the start screen, control motion, and queue restoration.
- Check sponsor and contribution links. Verify the microphone permission is absent from the built APK.

## Performance checks

Record several cold launches on each target and retain the median, device and build type. Profile long-scroll jank and queue restoration with large libraries on a lower-end physical phone. Emulator numbers alone cannot substantiate a production performance claim.
