> **Current app:** The LastWave-based Undertone Android project is in [`undertone-native/`](undertone-native/). GitHub Actions builds and releases that project. The original local-first prototype remains in `app/` for reference and is not the APK published by these workflows. See [release and update setup](UPDATING.md).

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
- **Downloads** accepts pasted or shared authorized HTTPS audio links. It shows progress and can resume compatible transfers. Jamendo and personal OpenSubsonic servers are optional.
- **Transfer playlist** reads playlist and saved-track exports, checks them against your library and shows match confidence before you save. See [playlist transfer](PLAYLIST_TRANSFER.md).

Downloads on Android 10 and later are published under Music/Undertone. Older devices save them in app storage. Metadata edits apply in the app. Uninstalling removes the private imports, preferences and database. Shared downloads remain in shared music storage.

Long-press Undertone’s launcher icon for **Shuffle all** and **Open downloads**. Settings cover appearance, wallpaper or fixed accents, artwork, grouped grid or list view, start screen, sorting, folder visibility, queue restoration and control motion.

**Stop playback when app is closed** defaults to on in Settings → Playback. Swiping Undertone away from Recent Apps stops the player. Home, switching apps and locking the phone keep playback active. [Playback lifecycle](PLAYBACK_LIFECYCLE.md)

Song recognition remains paused. V3 keeps the recognition code and existing history for future use and omits the microphone permission.

## Project links

- [Architecture](ARCHITECTURE.md)
- [Playlist import support and limitations](PLAYLIST_TRANSFER.md)
- [Roadmap](ROADMAP.md)
- [Build and device checks](TESTING.md)
- [Contributing](CONTRIBUTING.md)
- [Download engine](DOWNLOAD_ENGINE.md)
- [Link review and supported downloads](DOWNLOAD_LINK_FIX.md)
- [Provider integrations](PROVIDER_INTEGRATIONS.md)
- [V3 verification report](TEST_REPORT.md)
- [Known limitations](KNOWN_LIMITATIONS.md)

Support is voluntary and core features are free. [Sponsor Undertone on GitHub](https://github.com/sponsors/harsha754-ml)

For optional online providers, use the fields in [provider configuration](provider-config.example.json). Enable downloads only from sources you have permission to use.
