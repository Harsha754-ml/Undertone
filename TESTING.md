# Manual testing checklist

## Verified on the Android 16 emulator

- Installed the debug APK and opened the app.
- Imported a generated 50-second WAV using Android's file picker. The track appeared in the library and played with Wi-Fi and mobile data disabled.
- Sent the app to the background while the imported track was playing. Android reported an active Media3 foreground session at an advancing playback position.
- Downloaded a CC0 Ogg file from Wikimedia Commons. Its on-device checksum matched the published file. The download appeared in the app and shared music storage, and played with both networks disabled. [Fixture and checksum](https://commons.wikimedia.org/wiki/File:440_Sine_wave.ogg)
- Searched for “Naatu Naatu” and displayed the RRR recording from MusicBrainz as an external listing.
- Verified that detection with no AudD token opens a recovery state with a Settings shortcut.

AudD matching, language choices for recognized songs, Jamendo and OpenSubsonic downloads, Bluetooth controls, and physical-device behavior remain acceptance checks.

## Offline library and playback

- Install on a clean Android 8+ device or emulator. Launch once with network disabled.
- Import a supported audio file through the picker. Verify title, duration and format. Import the same file again and verify a single item.
- Scan device audio. Test both granting and denying media access. Confirm picker import still works when scan access is denied.
- Play a file, seek, shuffle, repeat one track and repeat a playlist. Test next and previous, then open the mini-player and inspect the queue.
- Favorite and edit a track. Add it to a playlist, play the playlist and remove one member.
- Press Home and lock the screen while playing. Check system controls and Bluetooth buttons on a phone. Disconnect headphones and check for pause.
- Restart the app after playing at least 5 seconds. Verify the last track and position can be resumed.
- Verify light, dark, AMOLED, system font scaling and reduced-motion behavior.

## Recognition and version discovery

- Start with an unconfigured AudD token and verify that the screen points to Settings. Configure your own test token.
- Deny microphone permission, then enable it and record a known song. Verify recording stops after eight seconds, when cancelled, and when leaving the foreground during capture.
- Test invalid credentials, offline recognition, no match and retry. Check that a recognized song still needs confirmation.
- Confirm a recording with a known MusicBrainz translated work and one without a translation. Verify the version names and external source behavior. Check several Telugu, Tamil, Kannada, Hindi and Malayalam tracks for coverage.
- Check that a cover or alternate recording with only a matching title is excluded from verified download matches.

## Download and offline acceptance

- Configure Jamendo and a permissioned OpenSubsonic server separately. Test search, restricted tracks, supported quality selection, and secured server authentication.
- Download a known authorized HTTPS test file. Confirm progress, cancel and retry with networking interrupted. Test blocked redirects to HTTP and an HTTPS URL returning HTML.
- Verify file visibility under Music/Undertone on Android 10+. Disconnect the network and play the new item.
- Restrict downloads to an unmetered network and verify queued downloads stay pending on a metered connection. Free space and retry when testing a low-storage device.

## Automated checks

Run `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`. Unit tests check recording identity, language metadata, local search, provider parsing, and secure URL handling. Live provider checks require the corresponding accounts and catalog data.
