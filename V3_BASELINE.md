# V3 baseline

Baseline is V2 commit `76cdf9b`. The signed V2 debug recovery artifact is `build/recovery/undertone-0.2.0-debug.apk`. Its SHA-256 is `48d620236d29b91f2ec3148494783a64995a4d18e4952f38eaf889f1609ac84d`.

Gradle assembly, Android lint and the existing suite of 13 tests passed on the current Windows workstation with JDK 17 and SDK 36. The build reused its cached baseline outputs. The [V2 device checks](TESTING.md) cover an upgrade, offline playback, launcher shortcuts, and playlist transfer. Physical-device performance remains to be measured.

| Area | Baseline finding |
| --- | --- |
| Download | WorkManager bounded retries but discarded partial files, and the HTTP transfer and source selection lived in the worker. |
| Data integrity | Explicit container and Android audio stream checks existed. Deduplicating by recording identifier could return a previously saved quality. |
| Library and playback | Room schema 2 preserves unresolved playlist entries. Media3 owns playback and updates progress while playing. |
| Search and transfer | MusicBrainz and configured providers returned separate recordings. Spotify playlist exports, CSV, JSON and M3U were supported. |
| Permissions | Scoped MediaStore and SAF were in use. Recognition permission remained removed. |
| Build and dependencies | Kotlin, Compose, Room, WorkManager, Media3 and OkHttp were pinned. [Dependency review](DEPENDENCIES.md). The repository still needs a project license decision. |
| Settings | The sponsor entry linked to a profile until a verified destination was furnished. |
