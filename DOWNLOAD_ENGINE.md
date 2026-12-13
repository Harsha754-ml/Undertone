# Download engine

## Request and recovery

WorkManager stores the selected provider, resource, recording metadata, format and network constraint. Direct HTTPS, Jamendo, OpenSubsonic and the optional configured Cobalt instance resolve the selection through provider adapters. Cobalt links are re-resolved when a worker starts or retries, so expiring tunnel URLs are not stored in persistent work data. A shared two-slot queue limits active workers. The job uses exponential backoff with up to four WorkManager attempts for eligible failures.

OkHttp handles the initial request. For public HTTPS files, a transient transport failure can fall back to Android's HTTPS stack using the same resource and selected format. Both paths require HTTPS and verify each redirect. Personal-server requests stay on the first transport and reject redirects. Permission failures, unsupported audio and TLS validation failures do not trigger transport fallback. The Jamendo adapter can refresh an expired link for the same track and format.

A public transfer can resume when the exact effective URL, strong ETag and full byte length agree. The returned Content-Range and byte count must match the stored prefix. If the source ignores Range or supplies an incompatible representation, Undertone retries the full file. Android may evict partial cache files, in which case the transfer starts again. [HTTP Range and validators](https://www.rfc-editor.org/rfc/rfc9110.html) · [WorkManager retry behavior](https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work)

## Optional Cobalt fallback

Cobalt is disabled by default. In Settings, the user must configure an HTTPS instance, enable the fallback, and separately consent to sending selected links to that instance. The import sheet then offers an explicit action; links are not sent automatically. API keys are encrypted with Android Keystore and are not written into WorkManager input data or logs. Requests use the documented `POST /` audio contract and map redirect, tunnel, picker, local-processing and structured error responses. Only HTTPS media results are accepted, and authorization headers are removed when a media transfer crosses to a different host. The existing audio validator prevents video or non-audio results from entering the music library.

This adapter supports Cobalt audio results that can be delivered as a tunnel or redirect. Picker results need a selection UI, and `local-processing` results need an Android-compatible media processor; both fail with an actionable message. Cobalt does not provide a general metadata/format-discovery contract. The preview therefore uses its returned filename and does not invent bitrate or file-size details. The user must own the instance or have permission to use it; Undertone does not hardcode or contact a public Cobalt service.

## Storage and validation

Download stages live in the private cache. Known-length downloads check storage before opening the response body. The downloader rejects oversized files, non-audio web responses and inconsistent transfer lengths. It checks container signatures, readable and unencrypted Android audio samples, duration, and the requested format where the provider exposes one. Duration metadata provides a consistency check and does not independently establish recording identity.

Only validated files proceed to library storage. Byte-identical audio reuses the existing copy and reports that outcome. Distinct files can coexist even when they share a recording identifier. Audio is preserved in the format supplied by the source. Screen progress shows bytes, speed and an estimated time when enough data is available.

## On-device yt-dlp

YouTube single-video links are inspected by the pinned yt-dlp Python package in an embedded Python 3.12 runtime. No URL is sent to a media-conversion service. The review displays audio-only formats actually reported by the extractor and lets the user choose one, or choose the best available audio stream. The selected format ID is persisted with the WorkManager job and re-used on retry; yt-dlp preserves the source encoding. It reports downloaded bytes, known or estimated total size, and transfer speed to the existing WorkManager row. Cancelling a job signals the extractor and its partial cache file is removed. The output then passes Undertone's normal audio-container, size, Android decoder, duration and library validation before it is published.

The current package contains yt-dlp 2026.10.26 and yt-dlp-ejs 0.9.0. The build targets arm64-v8a and x86_64 because the embedded CPython 3.12 runtime is 64-bit. It does not bundle FFmpeg or a QuickJS/Deno/Node runtime, so it does not transcode or convert the source and some videos which require a JavaScript challenge runtime may fail. A public test video was successfully inspected and downloaded without a host JavaScript runtime, but that does not establish support for every current YouTube video. Playlist extraction, DRM, authentication-cookie importing and private-video access are not enabled. Use the feature only for media you own or are authorized to save.

## Other engine research

| Candidate | Decision |
| --- | --- |
| OkHttp | Existing dependency with control over HTTPS, cancellation, headers and error classification. |
| Android HTTPS | Platform transport for compatible public-file fallback. Adds no native dependency. |
| Android DownloadManager | Consider for separate OS-managed download workflows. WorkManager and the current transports allow Undertone to verify responses before publication. |
| yt-dlp and youtubedl-android | Undertone embeds yt-dlp through Chaquopy. The older youtubedl-android wrapper was not used because its bundled Python 3.8 runtime cannot run current yt-dlp. No FFmpeg or wrapper binaries are bundled. |
| Cobalt API | Optional, explicit-consent adapter for a user-configured instance; requires no additional Android library. |
| Seal | Reviewed as an Android reference built around the same extraction family. Its code is GPLv3. |
| FFmpeg and FFprobe | Candidates for the later editing and deeper media-verification milestone. Platform inspection covers the current file checks without adding native binaries. FFmpeg licensing depends on the build configuration. |
| aria2 | GPL-licensed native executable with extra protocols and dependencies. Direct HTTPS transfers are sufficient for the current rollout. |

[yt-dlp](https://github.com/yt-dlp/yt-dlp) · [youtubedl-android](https://github.com/yausername/youtubedl-android) · [Seal](https://github.com/JunkFood02/Seal) · [FFmpeg licensing](https://ffmpeg.org/legal.html) · [aria2](https://github.com/aria2/aria2)

See [verification status](TEST_REPORT.md) for the reliability gate.
