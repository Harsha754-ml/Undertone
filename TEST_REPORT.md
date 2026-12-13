# V3 verification report

## Local yt-dlp import

- Added an embedded Python 3.12 runtime and pinned yt-dlp 2026.10.26 plus yt-dlp-ejs 0.9.0. YouTube video links are inspected locally; the user sees the title, creator, and audio-only formats reported by yt-dlp, chooses a specific format or best available audio, then explicitly chooses **Download audio**.
- Downloads use the existing persistent WorkManager queue, report bytes/total/speed from yt-dlp's progress hook, honor cancellation, and pass through Undertone's existing size, audio-container, Android decoder, and library checks. WebM/Opus signatures and extensions are now accepted. No FFmpeg conversion is included.
- Live extractor smoke verification on 2026-12-06: metadata extraction succeeded for the existing Blender sample (`aqz-KE-bpKQ`), returning actual `m4a` and `webm` audio-only formats. The download hook fetched its audio-only stream (10,202,210 bytes); `ffprobe` identified one Opus audio stream and no video. No user media was downloaded.
- Runtime coverage is limited: the APK bundles yt-dlp-ejs but no JavaScript runtime, so some videos requiring an external challenge runtime may not extract. This sample succeeded with host JavaScript runtimes removed from PATH. No video downloads, format conversion, playlist extraction, or independent extractor updates were implemented in this local audio scope.
- Local verification on 2026-12-13: `:app:testDebugUnitTest`, `:app:lintDebug`, and `:app:assembleDebug` succeeded. The suite contains 35 JVM tests with 0 failures/errors; lint reports 0 errors and 24 warnings. Python source syntax compilation also passed. The debug APK is `app/build/outputs/apk/debug/app-debug.apk` (61,732,242 bytes, version 0.3.1/code 4).
- The current APK passed `apksigner verify` and 16 KiB `zipalign` verification. It is signed with the Android debug key; this is not a release-signed APK.
- Device installation was not performed: `adb devices -l` found no attached device/emulator. Device-side UI, Chaquopy invocation, and Android `MediaExtractor` validation remain to be exercised on a phone.
- The embedded CPython 3.12 build targets arm64-v8a and x86_64. The release and debug workflows use JDK 21 and Python 3.12; generated app bytecode stays Java 17 compatible.

## Optional link import fallback

- Added deterministic tests for Cobalt tunnel/redirect parsing, unsafe URLs, picker/local-processing responses and structured rate-limit errors, plus estimated transfer progress and authorization-header stripping on cross-host redirects.
- Historical verification at the Cobalt implementation stage: 31 JVM tests passed with 0 failures/errors and lint reported 0 errors and 23 warnings. The later aggregate run is summarized in the Local yt-dlp section above.
- The configured instance must be HTTPS, enabled, and covered by a separately saved user-consent setting. The app does not contact a hardcoded public service.
- Live Cobalt import/download, authentication, rate limits, platform coverage, and expiry behavior require a user-authorized instance and were not exercised in this verification run.

## Build checks

- V2 baseline assembly, unit tests and lint completed before changes. [Baseline report](V3_BASELINE.md)
- V3 assembled a signed debug APK for Android 8 and newer. The 21 JVM unit tests passed. Android lint reported zero errors, with advisory warnings for the adaptive-icon qualifier and the conservative free-space check.
- The existing V2 installation upgraded in place on the Android 16 emulator. Its earlier downloaded track remained visible. The final V3 APK passed signature verification.

## Download scenarios

| Scenario | Status | Evidence or remaining check |
| --- | --- | --- |
| Shared URL, valid download, offline playback | Passed on Android 16 emulator | Shared the public-domain Ogg into Undertone and confirmed the request. The saved file matched the published SHA-1 and played with Wi-Fi and mobile data disabled. [Authorized fixture](https://commons.wikimedia.org/wiki/File:440_Hz.ogg) |
| Queue survives app restart and duplicate | Passed on Android 16 emulator | Queued the same URL offline, force-stopped and relaunched Undertone, then restored connectivity. The job reused the existing identical audio and reported it in Downloads. |
| Interrupted public transfer and compatible fallback | Passed in a controlled fixture | The second transport requested the saved range using If-Range and produced the original bytes. |
| Replaced resource during transfer | Passed in controlled fixtures | A mismatched ETag triggered a clean request. A full response after a range request replaced the partial file. |
| Permission denial and private server redirect | Passed in controlled fixtures | The coordinator rejected access and did not try another transport. |
| Unsupported response and unsafe URL | Passed in controlled fixtures | HTML and HTTP redirects were rejected before opening the audio body. |
| Public HTML page pasted as an audio URL | Passed on Android 16 emulator | The queue reported that the URL was a web page. The Music/Undertone audio file list stayed unchanged. |
| Low storage | Passed in a controlled fixture | A supplied low-space measurement stopped the transfer before reading its body. A device-level low-storage test remains pending. |
| Multi-job queue, process restart, reboot and interrupted network | Implemented in part | WorkManager queues and persists jobs with bounded retries. Verify the complete lifecycle and concurrency matrix on Android. |
| Incorrect quality and damaged audio | Implemented | Android checks sample readability, declared duration and Jamendo format. Provider-backed wrong-format and corrupt-file acceptance tests remain pending. |
| Metadata correction | Retained | Review the existing track editing flow after a provider download. |
| Provider links and login | Pending | Live Jamendo and OpenSubsonic checks require user-configured accounts or an authorized server. |
| Manual pause, notifications and audio editing | Pending | Audio editing starts after download acceptance. |

## Other checks

- Playlist fixtures cover grouped CSV, TXT, PLS, generic JSON, Spotify playlist JSON and saved-track JSON.
- GitHub Sponsors returned HTTP 200 at the supplied destination.
- Low-end physical-device performance and Bluetooth playback remain pending.
