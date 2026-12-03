# Undertone

Undertone is a personal Android music library. Import audio from your phone, detect songs through AudD, look up language versions through MusicBrainz, and save music from authorized sources for offline playback.

## Install

- Use the debug APK linked in the delivery message, or build it below. The app supports Android 8.0 and newer.
- Open the APK on your phone and follow Android’s installation prompts. Alternatively, connect a device with USB debugging enabled and run `adb install -r app/build/outputs/apk/debug/app-debug.apk`.
- Open Undertone and choose **Import audio**. The Android picker lets you select multiple files. **Library → Scan device** indexes audio already visible to Android.

## Configure online providers

Open **Settings**, enter the applicable values and tap **Save settings**. See [the configuration template](provider-config.example.json) for the fields.

| Provider | Configuration | Purpose |
| --- | --- | --- |
| AudD | API token from your AudD account | Microphone recognition |
| MusicBrainz | No account | Recording search and linked language versions |
| Jamendo | Developer client ID | Catalog, previews and artist-enabled downloads |
| OpenSubsonic or Navidrome | HTTPS base URL, username and password | Search and download from a personal music server |
| Direct HTTPS audio | Paste an authorized audio URL in Downloads | Save an audio file from a source you can download from |

AudD lists an eligible 300-request trial and paid plans starting at US$5 per month for 1,000 requests. Review the provider’s terms and pricing before enabling it. [AudD pricing](https://audd.io/pricing/index.html) · [Jamendo developer portal](https://developer.jamendo.com/v3.0) · [OpenSubsonic API](https://opensubsonic.github.io/docs/opensubsonic-api/)

Tap **Detect song**, confirm the match, then choose the original or any evidenced language versions. For each version, Undertone searches the configured authorized providers and only offers a source when recording identity matches the available evidence. You can also search manually or supply your own authorized link. Saved downloads appear in **Library** and work offline.

Android 10 and newer publish new downloads to Music/Undertone. Earlier releases store downloads inside the app. Files picked for import are copied into app storage. Device scans keep references to files in their existing locations. App metadata changes are stored in the library database. Uninstalling removes the app’s database, preferences and private imports.

## Build and verify

Install JDK 17 and Android SDK Platform 36 with build tools 35.0.0. Set `JAVA_HOME` and `ANDROID_HOME`, or open the project in Android Studio and configure its Gradle JDK and SDK. Initial dependency resolution requires access to Google Maven, Maven Central and the Gradle Plugin Portal.

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

From macOS or Linux use `./gradlew`. The APK is generated at `app/build/outputs/apk/debug/app-debug.apk`. GitHub Actions runs the same checks and uploads the APK for enabled repositories.

To rename or rebrand the app, edit `app/src/main/res/values/strings.xml` and `app/src/main/res/drawable/ic_undertone.xml`. Keep the application ID if you plan to install updates over the same Android library.

- [Architecture](ARCHITECTURE.md)
- [Roadmap and progress](ROADMAP.md)
- [Manual checks](TESTING.md)
- [Provider and dependency decisions](DEPENDENCIES.md)

## Known limitations

- Regional catalog coverage depends on AudD, MusicBrainz and your configured sources. There is no measured recognition benchmark for the target Indian languages. A recording can be recognizable even when no downloadable source or language relationship exists.
- Downloads retry after transient failure and can be cancelled or started again. Byte-range resume, long-running foreground downloads, and multiple named queues are pending. Each track is limited to 512 MB.
- Local search includes typo tolerance. Online search uses each provider’s capabilities and tries Latin transliteration on Android 10 and newer when the first query returns no results. The reverse transliteration direction and composer-aware online search are pending.
- Imported and downloaded files are checked by hash. Scanned audio is indexed by MediaStore location. File tags and embedded artwork are read when present. Editing updates app metadata. In-file tag writing, remote artwork caching for library tracks, lyrics and library backup are pending.
- Development builds use debug signing. See the testing checklist for device-specific and credential-backed checks that still need to be run.
