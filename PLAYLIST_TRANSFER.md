# Playlist transfer

Open **Playlists → Transfer playlist** and choose an unzipped export file. Review the playlist name and proposed track matches, then save it. Matches use an exact ISRC where both sides have one, or consistent title and artist metadata with album and duration checks when supplied. Title-only and ambiguous results require review. Unresolved entries stay in the saved playlist. Link them manually or choose **Check library again** after adding audio.

## Supported inputs

| Format | What Undertone reads |
| --- | --- |
| Spotify account data JSON | Music playlist names and track metadata from the playlists array in files such as Playlist1.json. Pick one playlist when the file contains several. |
| CSV | A header with `title` or `Track Name`. Optional fields include artist, album, ISRC, duration in milliseconds, and playlist name. Quoted CSV fields are supported. Supply one playlist per CSV file. |
| Generic JSON | An object with `name` and a `tracks` array, or an array of tracks on its own. Each track uses `title`, with optional `artist`, `album`, `isrc`, and `durationMs`. |
| M3U and M3U8 | Extended track labels or filenames. Paths and URLs serve as metadata references. Undertone matches the audio already in its library. |

```csv
playlist,title,artist,album,isrc,duration_ms
Evening Mix,Example Song,Example Artist,Example Album,,180000
```

The importer accepts UTF-8 files up to 2 MB and up to 5,000 entries per playlist. A repeated match to the same local track creates one playlist entry. Spotify episodes and entries without music track metadata are skipped. Request account data from Spotify and extract the ZIP before opening the playlists file. [Spotify account data guide](https://support.spotify.com/article/understanding-your-data/)

## Service integrations

Spotify import uses account export files. Web links and OAuth are pending. Apple Music, YouTube Music and Amazon Music have no direct adapter in V2. If you already have a compatible CSV, generic JSON or M3U export, you can use that file regardless of its source. Playlists describe track metadata and do not supply audio.
