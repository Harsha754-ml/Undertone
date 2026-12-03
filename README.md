# Undertone

A local-first Android music player. Import your audio, organize it into playlists, and listen offline. Playback, playlist file transfer, and customization work without an account or subscription.

## Install and build

Undertone supports Android 8.0 and newer. Open a debug APK on your phone or install it with Android Debug Bridge. Installing over a build signed with the same key preserves your library and playlists.

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

On macOS and Linux use `./gradlew`. Install JDK 17 and Android SDK Platform 36 with build tools 35.0.0. Configure the Gradle JDK and SDK in Android Studio or set `JAVA_HOME` and `ANDROID_HOME`. Initial build setup needs network access to the pinned dependency repositories. The APK is generated in `app/build/outputs/apk/debug`. The GitHub Actions workflow runs the same checks and publishes a debug build artifact.

## Add music

- **Import audio** copies selected audio to app storage. You can also share audio to Undertone from another Android app.
- **Scan device** indexes existing audio through Android’s MediaStore after you grant permission.
- **Downloads** lists the import and download queues, their progress and recovery options. Use an authorized HTTPS link, or optionally configure Jamendo or your personal OpenSubsonic server in Settings.
- **Transfer playlist** reads a playlist export, checks it against the library and shows match confidence before you save. See [playlist transfer](PLAYLIST_TRANSFER.md).

Downloads on Android 10 and later are published under Music/Undertone. Older devices save them in app storage. Metadata edits apply in the app. Uninstalling removes the private imports, preferences and database. Shared downloads remain in shared music storage.

Long-press Undertone’s launcher icon for **Shuffle all** and **Open downloads**. Settings cover appearance, wallpaper or fixed accents, artwork, grouped grid or list view, start screen, sorting, folder visibility, queue restoration and control motion.

Song recognition is paused in V2. The app has no microphone permission or recognition settings. Existing recognition code and history remain available for a future release.

## Project links

- [Architecture](ARCHITECTURE.md)
- [Playlist import support and limitations](PLAYLIST_TRANSFER.md)
- [Roadmap](ROADMAP.md)
- [Build and device checks](TESTING.md)
- [Contributing](CONTRIBUTING.md)

For optional online providers, use the fields in [provider configuration](provider-config.example.json). Enable downloads only from sources you have permission to use.
