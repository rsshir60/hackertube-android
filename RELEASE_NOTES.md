# Release Notes

## v1.1.1

Critical playback reliability patch (`org.hackertube.android`, `versionCode = 3`, `versionName = "1.1.1"`) fixing endless buffering on Android 12+ devices.

### Fixes

- **Reactive `PlayerView` Binding**: Exposed `playerFlow` from `PlayerController` and bound `PlayerView.player` inside `AndroidView` `update` so video surfaces attach reliably even when `MediaController` connects after first composition.
- **Multi-Tier Stream Fallback & Stall Watchdog**: Replaced single-path playback with a deduplicated fallback chain (`HLS` → `MergingMediaSource` → progressive `muxed` → `DASH` → safe `H.264` fallback), automatic HTTP `403` URL refresh, a `10s` service-connection timeout, and a `15s` buffering stall watchdog so streams never spin indefinitely.
- **Multi-Language Audio Parsing (R8 / `protobuf-javalite`)**: Added `-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite { <fields>; }` to `core/extractor/consumer-rules.pro` to protect `Xtags` and YouTube protobuf fields under R8 shrinking.
- **`MediaSession` IPC & Clean CDN Headers**: Implemented `onAddMediaItems` / `onSetMediaItems` URI restoration in `HackerTubePlaybackService`, normalized stream MIME types, and stripped `Cookie`/`Referer`/`Origin` headers on `googlevideo.com` CDN hops (keeping YouTube headers scoped strictly to `youtube.com` / `youtu.be`).
- **Clear Loading & Error Feedback**: Added `loadingStage` status text under the buffering indicator, hid the spinner when an error occurs, and guarded `WatchViewModel.openVideo` against uncaught playback errors.

### Verification

```bash
sha256sum -c SHA256SUMS.txt
```

```powershell
Get-FileHash .\app-release.apk -Algorithm SHA256
```

---

## v1.1.0

Stability, performance, offline resilience, and player polish release (`org.hackertube.android`, `versionCode = 2`, `versionName = "1.1.0"`).

### Highlights

- **Player Performance & UX**:
  - Split the 200ms playback ticker into a dedicated `PlaybackProgress` flow so comments, tabs, and root screens stop recomposing 5x/sec.
  - Dynamic Picture-in-Picture (PiP) aspect ratio matched to video dimensions, MediaSession next/prev/skip actions, and WatchScreen minimize-to-MiniPlayer button.
  - Seekbar floating drag timestamp + active chapter title pill, fullscreen pinch-to-zoom (`Fit` / `Crop`), and persisted subtitle scale preset (`Small` / `Medium` / `Large`).
  - Tablet/landscape two-column `WatchScreen` layout on `Expanded` screens matching `hackertube.org`, plus tap-to-load comment replies.
- **Core Reliability & Offline Resilience**:
  - Room database migrated cleanly from `v1` to `v2` (`MIGRATION_1_2`, non-destructive) with new query indices and persistent RYD/DeArrow caching.
  - Faster cold catalog seeding (temporary FTS4 trigger drop + `rebuildFts()` + `PRAGMA optimize`), partial/corrupt seed self-healing, and fault-tolerant ZIP/JSONL sync.
  - Deterministic pagination (`vid ASC` tie-breaker), uncapped seen-video exclusion subquery, and 1-char tech token search (`C`, `R`, `C++`).
  - SponsorBlock / Companion transient retry + `Retry-After` backoff, `60s` circuit-breaker cooldown, and bounded LRU caching.
  - PoToken invalidation + negative backoff and clear typed extraction error messages; `lastError` offline/retry banner instead of silent empty lists.
  - Backup `v2` fields (keeping `v1` and web `localStorage` import compatible) and DataStore `ReplaceFileCorruptionHandler`.
- **Downloader & Stability Hardening**:
  - Duplicate-download guard by `(vid, qualityLabel, mode)`, notification `Cancel` action, smoothed ETA readout, capped exponential backoff retry, batch concurrency cap, and Android 15/16 `dataSync` timeout handling.
  - Global uncaught-exception recovery writing `last_crash.txt` with one-tap copy/issue prompt on next launch, confirmation dialogs for destructive actions, `HomeScreen` skeleton loading cards, and active-tab re-tap scroll-to-top.
  - Expanded unit test coverage across `:core:sponsorblock`, `:core:extractor`, `:core:data`, and new `:app:testDebugUnitTest` suite.
- **Compact Footprint & Zero Warnings**:
  - Safe resource shrinking (`en` locale filter + unused metadata excludes) keeping `app-release.apk` comfortably under `17,000,000` bytes; zero Kotlin compiler warnings.
- **GitHub & CI Polish**:
  - Added `.gitattributes`, Dependabot (`github-actions` + `gradle`), structured issue/PR templates, Gradle wrapper SHA-256 pinning + CI `wrapper-validation`, post-sign `zipalign -c 4`, tag-to-`versionName` assertion, automated `RELEASE_NOTES.md` extraction, and `$GITHUB_STEP_SUMMARY` APK/test breakdown.

### Verification

```bash
sha256sum -c SHA256SUMS.txt
```

```powershell
Get-FileHash .\app-release.apk -Algorithm SHA256
```

---

## v1.0.0

Initial public release of **HackerTube for Android** (`org.hackertube.android`, `versionCode = 1`, `versionName = "1.0.0"`).

### Highlights

- **Offline-First HackerTube Catalog (< 17 MB APK)**: Bundles the full `hackertube.org` catalog (`6,454` videos, `39,834` Hacker News comments, `16` areas, `150` categories, and `27` curated playlists) inside an `8.28 MB` (`8,282,324` byte) XZ-compressed seed (`app/src/main/assets/hackertube_seed.ndjson.xz`) streamed in O(1) memory chunks into Room + FTS4 on first launch.
- **Zero-Ad Native Playback**: Direct on-device stream extraction via `NewPipeExtractor` (`def4573680`) and playback via AndroidX Media3 ExoPlayer (`1.11.2`) supporting DASH/HLS, background `MediaSessionService` audio playback, and Picture-in-Picture (PiP).
- **Audio Language & Subtitles**: Live audio-language track switching alongside subtitle selection, plus fullscreen-safe Speed, Quality, Audio & Subtitles, and Captcha dialogs.
- **SponsorBlock, DeArrow & Return YouTube Dislike**: Privacy-preserving 4-hex-char SHA-256 hash-prefix lookups for SponsorBlock segment skipping/muting/POI/chapters and DeArrow titles/thumbnails, plus estimated dislike and rating counts.
- **Zero-Bloat Offline Downloads**: WorkManager-backed downloads with native Android `MediaExtractor` + `MediaMuxer` stream-copy remuxing of MP4 video-only and M4A audio-only tracks into playable MP4 files — no FFmpeg dependency.
- **Deep Linking**: Opens `hackertube.org/watch/...`, `youtu.be/...`, `youtube.com/watch`, `m.youtube.com/watch`, and `youtube.com/shorts/...` links directly in the player.
- **Catalog Sync & Backups**: Optional updates from `https://hackertube.org/download/hackertube-data.zip` or local archive import, plus user library/settings backup and restore.
- **Modern Android 12+ UI**: Built with Jetpack Compose (`2026.12.00` BOM), Material 3 (`1.5.0`), splash screen API, and smooth slide/fade navigation transitions (`minSdk = 31`, `targetSdk = 36`, `compileSdk = 37.2`).

### Compliance & Distribution

- Licensed under **GPL-3.0-or-later** (see [LICENSE](LICENSE) and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)).
- CI enforces unit tests across all modules, `:app:lintVitalRelease`, the strict `< 17,000,000` byte APK size gate, and emits `SHA256SUMS.txt` alongside `app-release.apk`.
