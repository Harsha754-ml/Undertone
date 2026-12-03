# Roadmap and progress

| Phase | Status | Result or remaining work |
| --- | --- | --- |
| 1. Research and foundation | Implemented | Native project, Gradle wrapper, architecture, design system, provider decisions |
| 2. Offline player | Implemented | File picker and MediaStore scan, library, playlists, favorites, metadata editing, Media3 background player |
| 3. Recognition | Implemented, live check pending | AudD adapter, bounded microphone capture, input-reactive display, confirmation, retry and history |
| 4. Search and language discovery | Implemented, coverage check pending | Local search, MusicBrainz, Jamendo, OpenSubsonic, language filtering and evidence-backed versions |
| 5. Downloads | Direct HTTPS verified | Queued transfer, shared storage and offline playback verified on the emulator. Jamendo and OpenSubsonic account checks remain. |
| 6. Release and polish | Debug APK and emulator smoke tests | Continue with credential-backed recognition-to-download and physical-device acceptance. |

After the acceptance checks, prioritize resilient byte-range downloads, metadata artwork enrichment and export, richer linguistic search, and signed release builds. Keep synchronized lyrics, equalization, recommendations, statistics and cross-device sync as later work.
