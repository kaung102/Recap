# Recap Studio — Self-Hosted Video Downloader Server (yt-dlp + FFmpeg)

Public downloader APIs (Cobalt / Piped / Invidious) can get rate-limited or blocked.
Deploy this tiny Docker server once on **Render**, **Railway**, **Fly.io**, a **VPS**, or **Termux** on your phone, then paste its URL into the app's **Video Downloader → ကိုယ်ပိုင် Server (yt-dlp)**.

The app will automatically send **YouTube, TikTok, Bilibili, Instagram, Facebook, X/Twitter, Douyin, and 1,000+ other sites** through your own server first.

## Option 1: Free/Easy Deploy on Render.com (Recommended)
1. Push this repo to GitHub.
2. Go to https://render.com → **New +** → **Web Service** → select your GitHub repo.
3. Choose **Docker**, set:
   - **Root Directory**: `server`
   - **Dockerfile Path**: `Dockerfile`
4. Optional security: add environment variable `API_TOKEN` (any secret password you pick).
5. Deploy! Copy your server URL (e.g. `https://recap-studio-downloader.onrender.com`).
6. Open the app → **Video Downloader** → expand **Self-Hosted Server (yt-dlp)** → paste the URL (and `API_TOKEN` if you set one) → tap **Save & Test**.

## Option 2: Run Locally on a VPS / PC with Docker
```bash
cd server
docker build -t recap-dl .
docker run -d -p 8080:8080 -e API_TOKEN=mysecret --restart unless-stopped recap-dl
```

## Option 3: Run Directly Inside Termux (Same Phone, No Cloud Needed!)
```bash
pkg install python ffmpeg
pip install -r requirements.txt
uvicorn main:app --host 127.0.0.1 --port 8080
```
Then paste `http://127.0.0.1:8080` in the app's Downloader Server setting.

## Endpoints
- `GET /health` — verifies server, `yt-dlp` version, and `ffmpeg` availability
- `POST /info` — `{ "url": "..." }` returns video metadata + playlist/multi-page entries
- `GET /download?url=...&quality=720|360` — streams merged `.mp4` directly to the phone
