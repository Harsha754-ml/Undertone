# Provider integrations

| Path | Supported behavior |
| --- | --- |
| Direct HTTPS | Paste or share a user-authorized audio file link and confirm it in Downloads. |
| Jamendo | Configure a client ID in Settings. Artist-enabled tracks can be selected for MP3 or FLAC where served. |
| OpenSubsonic | Connect your own HTTPS server. Server search and downloading the original files use your authorization. |
| MusicBrainz | Public metadata search and language versions supported by explicitly cataloged work relationships. Audio options are checked independently with configured sources. |
| Spotify account files | Playlist records and saved-track metadata can be imported offline. |
| TuneMyMusic | Use Export to file, choose CSV, then import that file from Playlists. Undertone can separate playlists when their names are included in the file. |

Spotify, Apple Music, YouTube Music, Amazon Music, SoundCloud, Deezer and TIDAL links are streaming or catalog destinations. Use an export for playlist migration or an independently authorized file source for playback. Direct account integration requires a provider-approved OAuth flow and appropriate application registration. No such credential is required for local use.

TuneMyMusic documents CSV and TXT export. Public developer API or SDK access for Undertone was not verified. Any direct destination integration requires first contacting the provider to confirm partner access, permitted use, authentication and pricing. The file import workflow has no dependency on a partner API. [TuneMyMusic export help](https://www.tunemymusic.com/help?fsource=spotify)
