# Playlist transfer

Open **Playlists → Transfer playlist** and choose an unzipped export file. Review the playlist name and proposed track matches, then save it. Matches use an exact ISRC where both sides have one, or consistent title and artist metadata with album and duration checks when supplied. Title-only and ambiguous results require review. Unresolved entries stay in the saved playlist. Link them manually or choose **Check library again** after adding audio.

## Supported inputs

| Format | What Undertone reads |
| --- | --- |
| Spotify account data JSON | Music playlist names and track metadata from the playlists array in files such as Playlist1.json. Pick one playlist when the file contains several. |
| CSV, including TuneMyMusic exports | A header with `title` or `Track Name`. Optional fields include artist, album, ISRC, duration in milliseconds, and playlist name. When a file names multiple playlists, choose one to review. |
| Generic and saved-track JSON | An object with `name` and a `tracks` array, or an array of tracks on its own. Each track can use `title` or the Spotify saved-track field `track`, with optional `artist`, `album`, `isrc`, and `durationMs`. |
| M3U and M3U8 | Extended track labels or filenames. Paths and URLs serve as metadata references. Undertone matches the audio already in its library. |
| TXT and PLS | Plain titles or `Artist - Title` lines in TXT. PLS uses track titles and file references in index order. |

```csv
playlist,title,artist,album,isrc,duration_ms
Evening Mix,Example Song,Example Artist,Example Album,,180000
```

The importer accepts UTF-8 files up to 2 MB and up to 5,000 entries per playlist. A repeated match to the same local track creates one playlist entry. Spotify episodes and entries without music track metadata are skipped. Request account data from Spotify and extract the ZIP before opening the playlists file. [Spotify account data guide](https://support.spotify.com/article/understanding-your-data/)

## Service integrations

Spotify import uses account export files. For TuneMyMusic select **Export to file → CSV**, then open the CSV from **Transfer playlist**. Direct web-link and account integrations remain pending. The same file workflow works for exports prepared from Apple Music, YouTube Music, Amazon Music or other services. Add the audio separately. [TuneMyMusic export help](https://www.tunemymusic.com/help?fsource=spotify)
