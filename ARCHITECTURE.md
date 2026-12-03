# Architecture

Undertone is one native Android application module. The packages separate responsibilities and the application container owns shared dependencies. The lightweight container keeps the provider implementations replaceable without adding a dependency injection framework.

| Package | Responsibility |
| --- | --- |
| `ui` | Compose Material 3 screens, permission and picker flows, navigation, view model and playback controller |
| `core` | Recording and source models, identity checks and search scoring |
| `network` | AudD recognition, microphone capture, MusicBrainz, Jamendo, OpenSubsonic and HTTP |
| `download` | WorkManager scheduling, download constraints, progress, retry and file handoff |
| `data` | Room tables and DAO, storage, metadata extraction and encrypted local settings |
| `playback` | Media3 session and ExoPlayer, playback queue and position persistence |

## Recognition and version discovery

Microphone capture runs only on user request. It reads 8 seconds of mono PCM into memory, updates an amplitude signal and releases the microphone before AudD is contacted. A cancelled capture discards the sample, and cancellation propagates to an in-flight HTTP request. History stores recording metadata in Room.

Confirmation starts MusicBrainz discovery. Recording identity uses a shared MBID, exact ISRC, or corroborating title, artist, album and duration. A translated work requires a MusicBrainz other-version relationship with the translated attribute and a supported language tag from the related work. A separately linked recording becomes a selectable version.

## Downloads and library storage

WorkManager owns durable job state. Unique work prevents two active downloads of the same source resource. New jobs can require an unmetered network and sufficient storage. Jamendo permission is checked at download time. Server credentials are applied at execution time, and account and origin changes invalidate unused work. Android Keystore encrypts AudD and server secrets. Cleartext networking is disabled.

Downloads are staged, size-limited, hashed and validated as audio. Android 10 and newer use MediaStore pending publication. Older Android releases and imports use private app files. Embedded metadata and album artwork are extracted locally. Room observes changes and refreshes the library. App-only metadata edits preserve the original audio.

## Playback

A MediaSessionService owns the ExoPlayer instance and supports notification and system media controls. It manages focus and headphone disconnect handling through Media3. The app’s controller connects over a media session, and local queue, repeat, shuffle and position are persisted. Preview playback is separate and stops when the app goes to the background.
