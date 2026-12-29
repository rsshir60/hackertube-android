# Release Notes — v1.0.0

Initial public release of **HackerTube for Android** (`org.hackertube.android`, `versionCode = 1`, `versionName = "1.0.0"`).

## Highlights

- **Offline-First HackerTube Catalog (< 17 MB APK)**: Bundles the full `hackertube.org` catalog (`6,454` videos, `39,834` Hacker News comments, `16` areas, `150` categories, and `27` curated playlists) inside an `8.28 MB` (`8,282,324` byte) XZ-compressed seed (`app/src/main/assets/hackertube_seed.ndjson.xz`) streamed in O(1) memory chunks into Room + FTS4 on first launch.
- **Zero-Ad Native Playback**: Direct on-device stream extraction via `NewPipeExtractor` (`def4573680`) and playback via AndroidX Media3 ExoPlayer (`1.11.2`) supporting DASH/HLS, background `MediaSessionService` audio playback, and Picture-in-Picture (PiP).
- **SponsorBlock, DeArrow & Return YouTube Dislike**: Privacy-preserving 4-hex-char SHA-256 hash-prefix lookups for SponsorBlock segment skipping/muting/POI/chapters and DeArrow titles/thumbnails, plus estimated dislike and rating counts.
- **Zero-Bloat Offline Downloads**: WorkManager-backed downloads with native Android `MediaExtractor` + `MediaMuxer` stream-copy remuxing of MP4 video-only and M4A audio-only tracks into playable MP4 files — no FFmpeg dependency.
- **Deep Linking**: Opens `hackertube.org/watch/...`, `youtu.be/...`, `youtube.com/watch`, `m.youtube.com/watch`, and `youtube.com/shorts/...` links directly in the player.
- **Catalog Sync & Backups**: Optional updates from `https://hackertube.org/download/hackertube-data.zip` or local archive import, plus user library/settings backup and restore.
- **Modern Android 12+ UI**: Built with Jetpack Compose (`2026.12.00` BOM), Material 3 (`1.5.0`), splash screen API, and smooth slide/fade navigation transitions (`minSdk = 31`, `targetSdk = 36`, `compileSdk = 37.2`).

## Compliance & Distribution

- Licensed under **GPL-3.0-or-later** (see [LICENSE](LICENSE) and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)).
- CI enforces unit tests across all modules, `:app:lintVitalRelease`, the strict `< 17,000,000` byte APK size gate, and emits `SHA256SUMS.txt` alongside `app-release.apk`.

## Verification

Verify any downloaded release APK before sideloading:

```bash
sha256sum -c SHA256SUMS.txt
```

```powershell
Get-FileHash .\app-release.apk -Algorithm SHA256
```
