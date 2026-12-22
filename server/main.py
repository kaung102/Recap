import os
import re
import shutil
import subprocess
import tempfile
from pathlib import Path
from typing import Optional
from urllib.parse import urlparse

from fastapi import Depends, FastAPI, Header, HTTPException, Query
from fastapi.responses import FileResponse
from pydantic import BaseModel
from starlette.background import BackgroundTask
import yt_dlp

app = FastAPI(title="Recap Studio Video Downloader Server", version="1.0.0")

API_TOKEN = os.getenv("API_TOKEN", "").strip()
MAX_DURATION_SEC = int(os.getenv("MAX_DURATION_SEC", "14400"))  # 4 hours default safety cap


def verify_token(x_api_key: Optional[str] = Header(default=None)) -> None:
    if not API_TOKEN:
        return
    if (x_api_key or "").strip() != API_TOKEN:
        raise HTTPException(status_code=401, detail="Invalid or missing X-API-Key token.")


def validate_http_url(raw: str) -> str:
    url = raw.strip()
    parsed = urlparse(url)
    if parsed.scheme not in ("http", "https") or not parsed.netloc:
        raise HTTPException(status_code=400, detail="Only valid http/https URLs are supported.")
    return url


def safe_filename(title: str) -> str:
    cleaned = re.sub(r"[^a-zA-Z0-9_\-\u1000-\u109F\u4e00-\u9fa5]+", "_", title).strip("_")
    return (cleaned[:60] or "video") + ".mp4"


class InfoRequest(BaseModel):
    url: str


@app.get("/health")
def health():
    ytdlp_version = getattr(getattr(yt_dlp, "version", None), "__version__", "unknown")
    ffmpeg_ok = shutil.which("ffmpeg") is not None
    return {
        "ok": True,
        "service": "recap-studio-downloader",
        "ytdlp_version": ytdlp_version,
        "ffmpeg": ffmpeg_ok,
        "auth_required": bool(API_TOKEN),
    }


@app.post("/info", dependencies=[Depends(verify_token)])
def fetch_info(req: InfoRequest):
    url = validate_http_url(req.url)
    ydl_opts = {
        "quiet": True,
        "no_warnings": True,
        "skip_download": True,
        "extract_flat": "in_playlist",
        "noplaylist": False,
        "socket_timeout": 25,
    }
    try:
        with yt_dlp.YoutubeDL(ydl_opts) as ydl:
            info = ydl.extract_info(url, download=False)
    except Exception as exc:
        raise HTTPException(status_code=400, detail=f"yt-dlp extract failed: {exc}")

    if not info:
        raise HTTPException(status_code=404, detail="No video info found for this link.")

    entries = info.get("entries")
    pages = []
    if entries:
        for idx, item in enumerate(entries, start=1):
            if not item:
                continue
            item_url = item.get("url") or item.get("webpage_url") or url
            pages.append(
                {
                    "cid": idx,
                    "pageNumber": idx,
                    "title": item.get("title") or f"Part {idx}",
                    "durationSec": int(item.get("duration") or 0),
                    "sourceUrl": item_url,
                }
            )
    else:
        pages.append(
            {
                "cid": 1,
                "pageNumber": 1,
                "title": info.get("title") or "Full Video",
                "durationSec": int(info.get("duration") or 0),
                "sourceUrl": info.get("webpage_url") or url,
            }
        )

    total_duration = int(info.get("duration") or sum(p["durationSec"] for p in pages))
    extractor_name = (info.get("extractor_key") or info.get("extractor") or "Web Video").replace(":", " ")
    return {
        "id": str(info.get("id") or abs(hash(url))),
        "title": info.get("title") or "Downloaded Video",
        "coverUrl": info.get("thumbnail") or "",
        "durationSec": total_duration,
        "platformLabel": extractor_name,
        "sourceUrl": url,
        "pages": pages[:50],
    }


@app.get("/download", dependencies=[Depends(verify_token)])
def download_video(
    url: str = Query(..., description="Video page URL"),
    quality: str = Query(default="720", pattern="^(360|480|720|1080)$"),
):
    clean_url = validate_http_url(url)
    max_h = int(quality)
    tmp_dir = tempfile.mkdtemp(prefix="recap_dl_")

    def cleanup():
        shutil.rmtree(tmp_dir, ignore_errors=True)

    output_template = os.path.join(tmp_dir, "%(title).60s.%(ext)s")
    fmt_selector = (
        f"bestvideo[height<={max_h}][ext=mp4]+bestaudio[ext=m4a]/"
        f"best[height<={max_h}][ext=mp4]/"
        f"bestvideo[height<={max_h}]+bestaudio/"
        f"best[height<={max_h}]/best"
    )
    ydl_opts = {
        "quiet": True,
        "no_warnings": True,
        "format": fmt_selector,
        "outtmpl": output_template,
        "merge_output_format": "mp4",
        "noplaylist": True,
        "socket_timeout": 30,
        "retries": 3,
        "concurrent_fragment_downloads": 4,
    }

    try:
        with yt_dlp.YoutubeDL(ydl_opts) as ydl:
            meta = ydl.extract_info(clean_url, download=True)
            duration = int((meta or {}).get("duration") or 0)
            if duration > MAX_DURATION_SEC:
                cleanup()
                raise HTTPException(status_code=400, detail="Video exceeds server duration limit.")
            title = (meta or {}).get("title") or "video"
    except HTTPException:
        raise
    except Exception as exc:
        cleanup()
        raise HTTPException(status_code=400, detail=f"Download failed: {exc}")

    files = sorted(Path(tmp_dir).glob("*"), key=lambda p: p.stat().st_size if p.is_file() else 0, reverse=True)
    mp4_file = next((p for p in files if p.is_file() and p.stat().st_size > 1024), None)
    if not mp4_file:
        cleanup()
        raise HTTPException(status_code=500, detail="Server finished download but produced no video file.")

    return FileResponse(
        path=str(mp4_file),
        media_type="video/mp4",
        filename=safe_filename(title),
        background=BackgroundTask(cleanup),
    )
