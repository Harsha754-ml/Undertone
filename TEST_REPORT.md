# V3 verification report

## Optional link import fallback

- Added deterministic tests for Cobalt tunnel/redirect parsing, unsafe URLs, picker/local-processing responses and structured rate-limit errors, plus estimated transfer progress and authorization-header stripping on cross-host redirects.
- Current verification: `:app:testDebugUnitTest`, `:app:lintDebug` and `:app:assembleDebug` succeeded; 31 JVM tests passed with 0 failures/errors, and lint reported 0 errors and 23 warnings. The debug APK was built but not installed because no Android device/emulator was connected.
- The configured instance must be HTTPS, enabled, and covered by a separately saved user-consent setting. The app does not contact a hardcoded public service.
- Live Cobalt import/download, authentication, rate limits, platform coverage, and expiry behavior require a user-authorized instance and were not exercised in this verification run.
- The yt-dlp Android runtime, video output, picker selection, local FFmpeg processing, format discovery, and independent extractor updater are not implemented. The wrapper reviewed for Android currently declares GPL-3.0 and bundles Python/native components; compatibility, packaging, licensing, and the app's distribution license need review before adding it. [Wrapper license and setup](https://github.com/yausername/youtubedl-android)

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
