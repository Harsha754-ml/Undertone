# Architecture

Undertone uses a single native Android application module. The application container lazily creates the shared dependencies. Compose, Media3, Room and WorkManager own UI, playback, database and durable download work respectively.

| Package | Responsibility |
| --- | --- |
| `ui` | Material 3 screens, local library filters and group layouts, Settings, player controller |
| `playback` | MediaSessionService, ExoPlayer, system controls, queue and position restoration |
| `data` | Room, MediaStore, file validation, hash deduplication, import queue and preferences |
| `transfer` | Export parsing, Spotify decoder, matching, transfer review and confirmation |
| `download` | Durable WorkManager downloads, network constraints, progress, retry and storage handoff |
| `network` | Public metadata search, optional source adapters and paused recognition code |
| `navigation` | Typed launcher shortcut actions |

## Upgrading an existing library

Room schema 2 adds a table for unresolved playlist tracks with a version 1 to 2 migration. Existing tracks, favorites, playlists and recognition history keep their existing storage. Import confirmation inserts playlist metadata and the available and unresolved entries in one transaction. Playback keeps the matching entries in source order and deduplicates repeated references to the same local file.

## Import and playback

Android document access and audio sharing feed the file import queue. Its coroutine copies and validates files sequentially. Application-scoped WorkManager handles downloads and stores their status across process restarts. Imports finish in private storage, and supported Android versions publish downloads through MediaStore. Hash comparison prevents repeated copies of byte-identical imported or downloaded audio.

The download coordinator separates provider requests from HTTPS transports and validates resumable ranges before audio inspection and publication. Intent-based link shares open a confirmation screen. See [download engine](DOWNLOAD_ENGINE.md).

Queue restoration fetches tracks in batches. The service serializes the queue when its timeline changes and samples position only during playback. Visible artwork uses Coil’s size-aware image loading. The player’s queue uses lazy rows, and scrubber updates stay inside the position component. Library filtering and grouping run off the main thread. Native splash behavior needs no fixed launch delay.

## Discovery and privacy

Transfer stays on-device. A file describes tracks and never starts a download. You can search configured sources explicitly from unresolved entries. Jamendo permission is checked before downloads. OpenSubsonic requests use the configured HTTPS account, and server secrets are encrypted locally.

Recognition provider and microphone capture code remain in the project. The current build omits the microphone permission and recognition entry point.
