# Download-link investigation

## Root cause

The 0.3.0 emulator reproduced the report with a `youtu.be` share link carrying a `si` parameter. Its clickable Queue download node reported `enabled=false`. The old dialog classified the host as a service link and explicitly gated the button on `url != null && !serviceLink`. A valid YouTube URL therefore reached the generic provider message but could never reach downloader initialization. The build includes direct HTTPS, Jamendo and OpenSubsonic adapters. It has no yt-dlp, Android yt-dlp wrapper or FFmpeg extractor to initialize. FFmpeg and Seal remain separate research options for appropriate sources. [Engine evaluation](DOWNLOAD_ENGINE.md)

## Updated flow

Pasted text and Android shares pass through the same parser. It preserves the YouTube video and playlist IDs, strips share tracking and handles YouTube Music, Shorts and shortened links. Public video details can provide a title, uploader and thumbnail. This endpoint does not supply duration or a downloadable recording. A user can open YouTube, search Undertone for an authorized audio source or import a playlist file.

A direct link is checked using a bounded HTTPS request and an audio container signature. Undertone enables Queue download only after that check, then performs the existing resumable transfer and verifies the saved audio. The worker rejects video containers with video tracks. Metadata or network failures show a retry action where appropriate. YouTube API policies require approval to download or separate its audiovisual content, so a YouTube listing never enables this file-download action. [YouTube Developer Policies](https://developers.google.com/youtube/terms/developer-policies)

The `UndertoneLinkReview` and `UndertoneDownload` log tags emit classification, state, transport, retry category and verification outcomes. URL strings, identifiers, query tokens and raw exception messages are excluded from those diagnostics.

## Changed areas

- Link recognition and checks live in `download/DownloadLink.kt` and `download/LinkInspector.kt`.
- The clipboard, review and alternative actions live in `ui/DownloadLinkDialog.kt`, with navigation and shared-text handling in the existing Downloads UI and view model.
- The provider and coordinator guard the worker path. `data/AudioSignature.kt` and `data/Library.kt` share audio-signature inspection and enforce audio-only downloads.
- `download/DownloadLinkTest.kt` under the test source set covers share formats, boundary conditions, audio sniffing and network failure.

See [test results](HOTFIX_TEST_REPORT.md) and [supported providers](PROVIDER_INTEGRATIONS.md).

## Files in the 0.3.1 hotfix

| Directory | Files |
| --- | --- |
| Repository root | `CHANGELOG.md`, `README.md`, `DOWNLOAD_LINK_FIX.md`, `HOTFIX_TEST_REPORT.md`, `PLAYBACK_LIFECYCLE.md` |
| `app` | `build.gradle.kts` |
| `app/src/main/java/dev/undertone` | `UndertoneApplication.kt` |
| `app/src/main/java/dev/undertone/data` | `AudioSignature.kt`, `Library.kt`, `Settings.kt` |
| `app/src/main/java/dev/undertone/download` | `DownloadLink.kt`, `DownloadProviders.kt`, `Downloads.kt`, `LinkInspector.kt`, `TransferCoordinator.kt` |
| `app/src/main/java/dev/undertone/playback` | `PlaybackService.kt` |
| `app/src/main/java/dev/undertone/ui` | `DownloadLinkDialog.kt`, `LibraryScreens.kt`, `MusicApp.kt`, `MusicViewModel.kt`, `SettingsScreen.kt` |
| `app/src/test/java/dev/undertone/download` | `DownloadLinkTest.kt` |
