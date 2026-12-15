"""On-device yt-dlp adapter. Only sanitized metadata leaves this module."""

import json
import os
import re
import threading
from pathlib import Path

from yt_dlp import YoutubeDL
from yt_dlp.utils import DownloadError

MAX_AUDIO_BYTES = 512 * 1024 * 1024
ALLOWED_AUDIO_EXTENSIONS = {"m4a", "mp3", "aac", "flac", "ogg", "opus", "wav", "webm"}


def _friendly_error(error):
    message = str(error).lower()
    if "512 mb limit" in message or "max-filesize" in message:
        return "This audio exceeds the 512 MB track limit."
    if "no space left" in message:
        return "Free up storage and retry the download."
    if "cancelled" in message:
        return "Download cancelled."
    if "private" in message or "unavailable" in message or "not available" in message:
        return "This video is private or unavailable."
    if "age" in message:
        return "This video is age-restricted and cannot be extracted without authorized access."
    return "yt-dlp could not extract this video. It may be unavailable or the provider may have changed its format."


def _retryable(error):
    message = str(error).lower()
    return any(marker in message for marker in (
        "timed out", "timeout", "connection reset", "connection aborted", "temporary failure",
        "temporary unavailable", "http error 429", "http error 500", "http error 502",
        "http error 503", "http error 504", "unable to download video data",
    ))


def _options():
    return {
        "quiet": True,
        "no_warnings": True,
        "noplaylist": True,
        "socket_timeout": 20,
        "retries": 2,
        "fragment_retries": 2,
        "concurrent_fragment_downloads": 4,
        "max_filesize": MAX_AUDIO_BYTES,
        "nocheckcertificate": False,
        "ignoreerrors": False,
        "remote_components": set(),
    }


def inspect(url):
    try:
        with YoutubeDL(_options()) as ydl:
            info = ydl.extract_info(url, download=False)
        if not info or info.get("_type") in ("playlist", "multi_video"):
            return json.dumps({"ok": False, "message": "Paste a single video link. Playlist downloads are not enabled."})
        formats = {}
        for item in info.get("formats") or []:
            ext = (item.get("ext") or "").lower()
            format_id = str(item.get("format_id") or "")
            if (ext in ALLOWED_AUDIO_EXTENSIONS and item.get("acodec") not in (None, "none")
                    and item.get("vcodec") == "none"
                    and re.fullmatch(r"[A-Za-z0-9._-]{1,64}", format_id)):
                formats[format_id] = {
                    "formatId": format_id,
                    "ext": ext,
                    "codec": str(item.get("acodec") or "")[:24],
                    "abr": item.get("abr"),
                    "sizeBytes": item.get("filesize") or item.get("filesize_approx") or 0,
                }
        if not formats:
            return json.dumps({"ok": False, "message": "No audio-only format is available for this video."})
        choices = sorted(formats.values(), key=lambda item: (item["abr"] or 0, item["sizeBytes"] or 0), reverse=True)[:32]
        return json.dumps({
            "ok": True,
            "title": str(info.get("title") or "Untitled video")[:240],
            "creator": str(info.get("artist") or info.get("uploader") or info.get("channel") or "")[:200],
            "album": str(info.get("album") or info.get("playlist_title") or "")[:200],
            "year": str(info.get("release_year") or (str(info.get("upload_date") or "")[:4]))[:4],
            "durationMs": int(float(info.get("duration") or 0) * 1000),
            "artwork": info.get("thumbnail") if str(info.get("thumbnail") or "").startswith("https://") else "",
            "formats": choices,
        })
    except Exception as error:
        return json.dumps({"ok": False, "message": _friendly_error(error), "retry": _retryable(error)})


def download(url, output_path, progress_path, cancel_path, format_id="best"):
    output = Path(output_path)
    progress = Path(progress_path)
    cancelled = Path(cancel_path)
    progress_lock = threading.Lock()

    def write_progress(value):
        temporary = progress.with_suffix(progress.suffix + ".tmp")
        with progress_lock:
            temporary.write_text(json.dumps(value), encoding="utf-8")
            os.replace(temporary, progress)

    def check_cancelled():
        if cancelled.exists():
            raise DownloadError("Download cancelled")

    def hook(data):
        check_cancelled()
        status = data.get("status")
        downloaded = int(data.get("downloaded_bytes") or 0)
        total = int(data.get("total_bytes") or data.get("total_bytes_estimate") or 0)
        if downloaded > MAX_AUDIO_BYTES or (total and total > MAX_AUDIO_BYTES):
            raise DownloadError("Audio exceeds the 512 MB limit")
        write_progress({"bytes": downloaded, "total": total, "speed": int(data.get("speed") or 0),
                        "status": status or "downloading"})

    try:
        check_cancelled()
        if format_id != "best" and not re.fullmatch(r"[A-Za-z0-9._-]{1,64}", str(format_id)):
            raise DownloadError("The selected audio format is invalid")
        options = _options()
        options.update({
            "format": "bestaudio" if format_id == "best" else str(format_id),
            "outtmpl": {"default": str(output)},
            "progress_hooks": [hook],
            "continuedl": True,
            "overwrites": False,
            "nopart": False,
        })
        with YoutubeDL(options) as ydl:
            ydl.download([url])
        check_cancelled()
        if not output.is_file() or output.stat().st_size <= 0:
            raise DownloadError("yt-dlp did not produce an audio file")
        if output.stat().st_size > MAX_AUDIO_BYTES:
            raise DownloadError("Audio exceeds the 512 MB limit")
        return json.dumps({"ok": True, "bytes": output.stat().st_size})
    except Exception as error:
        output.unlink(missing_ok=True)
        return json.dumps({"ok": False, "message": _friendly_error(error), "retry": _retryable(error)})
    finally:
        progress.unlink(missing_ok=True)
        progress.with_suffix(progress.suffix + ".tmp").unlink(missing_ok=True)
