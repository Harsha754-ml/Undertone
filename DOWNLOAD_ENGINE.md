# Download engine

## Request and recovery

WorkManager stores the selected provider, resource, recording metadata, format and network constraint. Direct HTTPS, Jamendo and OpenSubsonic each resolve the selection through a provider adapter. A shared two-slot queue limits active workers. The job uses exponential backoff with up to four WorkManager attempts for eligible failures.

OkHttp handles the initial request. For public HTTPS files, a transient transport failure can fall back to Android's HTTPS stack using the same resource and selected format. Both paths require HTTPS and verify each redirect. Personal-server requests stay on the first transport and reject redirects. Permission failures, unsupported audio and TLS validation failures do not trigger transport fallback. The Jamendo adapter can refresh an expired link for the same track and format.

A public transfer can resume when the exact effective URL, strong ETag and full byte length agree. The returned Content-Range and byte count must match the stored prefix. If the source ignores Range or supplies an incompatible representation, Undertone retries the full file. Android may evict partial cache files, in which case the transfer starts again. [HTTP Range and validators](https://www.rfc-editor.org/rfc/rfc9110.html) · [WorkManager retry behavior](https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work)

## Storage and validation

Download stages live in the private cache. Known-length downloads check storage before opening the response body. The downloader rejects oversized files, non-audio web responses and inconsistent transfer lengths. It checks container signatures, readable and unencrypted Android audio samples, duration, and the requested format where the provider exposes one. Duration metadata provides a consistency check and does not independently establish recording identity.

Only validated files proceed to library storage. Byte-identical audio reuses the existing copy and reports that outcome. Distinct files can coexist even when they share a recording identifier. Audio is preserved in the format supplied by the source. Screen progress shows bytes, speed and an estimated time when enough data is available.

## Engine research

| Candidate | Decision |
| --- | --- |
| OkHttp | Existing dependency with control over HTTPS, cancellation, headers and error classification. |
| Android HTTPS | Platform transport for compatible public-file fallback. Adds no native dependency. |
| Android DownloadManager | Consider for separate OS-managed download workflows. WorkManager and the current transports allow Undertone to verify responses before publication. |
| yt-dlp and youtubedl-android | Extraction engine and Android runtime wrapper respectively. Review provider authorization, bundled dependencies and update verification before bringing in the runtime. |
| Seal | Reviewed as an Android reference built around the same extraction family. Its code is GPLv3. |
| FFmpeg and FFprobe | Candidates for the later editing and deeper media-verification milestone. Platform inspection covers the current file checks without adding native binaries. FFmpeg licensing depends on the build configuration. |
| aria2 | GPL-licensed native executable with extra protocols and dependencies. Direct HTTPS transfers are sufficient for the current rollout. |

[yt-dlp](https://github.com/yt-dlp/yt-dlp) · [youtubedl-android](https://github.com/yausername/youtubedl-android) · [Seal](https://github.com/JunkFood02/Seal) · [FFmpeg licensing](https://ffmpeg.org/legal.html) · [aria2](https://github.com/aria2/aria2)

See [verification status](TEST_REPORT.md) for the reliability gate.
