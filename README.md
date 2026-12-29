<div align="center">

<img src="docs/assets/banner.svg" alt="HackerTube for Android" width="100%" />

<p>
  <a href="https://github.com/rsshir60/hackertube-android/actions/workflows/android-ci.yml"><img src="https://github.com/rsshir60/hackertube-android/actions/workflows/android-ci.yml/badge.svg" alt="Android CI" /></a>
  <a href="https://github.com/rsshir60/hackertube-android/releases/tag/v1.1.0"><img src="https://img.shields.io/badge/release-v1.1.0-FF6600?style=flat" alt="Release v1.1.0" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0--or--later-3EA6FF?style=flat" alt="License GPL-3.0-or-later" /></a>
  <a href="app/build.gradle.kts"><img src="https://img.shields.io/badge/Android-12%2B%20(API%2031)-1A1A1A?style=flat&logo=android&logoColor=00D400" alt="Android 12+" /></a>
  <a href="#under-17-mb--how-it-fits"><img src="https://img.shields.io/badge/APK-15.08%20MiB-00D400?style=flat" alt="APK 15.08 MiB" /></a>
  <a href="gradle/libs.versions.toml"><img src="https://img.shields.io/badge/Kotlin-2.5.0-7F52FF?style=flat" alt="Kotlin 2.5.0" /></a>
</p>

<p>
  <strong>The YouTube talks, lectures, and documentaries Hacker News recommends most — shipped as a native, ad-free, offline-first Android 12+ client.</strong><br/>
  No account, no recommendation feed, no tracking SDKs, no FFmpeg bloat.
</p>

<p>
  <a href="#highlights">Highlights</a> ·
  <a href="#architecture">Architecture</a> ·
  <a href="#under-17-mb--how-it-fits">APK Budget</a> ·
  <a href="#quick-install">Install</a> ·
  <a href="#build-from-source">Build</a> ·
  <a href="#ci--signing">CI &amp; Signing</a> ·
  <a href="#tech-stack">Tech Stack</a> ·
  <a href="#license">License</a>
</p>

</div>

---

## Highlights

| Area | Implementation |
| --- | --- |
| **Offline catalog** | Bundles `6,454` videos, `39,834` HN comments, `16` areas, `150` categories, and `27` curated playlists from the 2007–2026 [hackertube.org](https://hackertube.org) archive inside an `8.28 MB` XZ seed streamed into Room `2.8.5` + FTS4 on first launch. |
| **Direct playback** | On-device stream extraction via `NewPipeExtractor def4573680` and playback in Media3 ExoPlayer `1.11.2` (DASH, HLS, progressive), foreground `MediaSessionService`, MediaSession prev/next/seek controls, and dynamic-aspect PiP. |
| **Audio &amp; subtitles** | Live audio-language switching (original vs dubbed tracks) via `MergingMediaSource` and `preferredAudioLanguage`, persisted subtitle scale presets (`Small` / `Medium` / `Large`), fullscreen-safe sheets, scrub timestamp + chapter pill, and pinch-to-zoom (`Fit` / `Crop`). |
| **Community APIs** | SponsorBlock (`skip`, `mute`, `poi`, `chapter`), DeArrow titles/thumbnails, and Return YouTube Dislike. SponsorBlock and DeArrow send only a 4-hex-char SHA-256 video ID prefix, with `Retry-After` backoff, `60s` 429 cooldown, bounded LRU cache, and persistent Room TTL caches. |
| **FFmpeg-free downloads** | WorkManager queue with duplicate guard, notification `Cancel` action, EMA-smoothed ETA, capped exponential backoff retry, and native `MediaExtractor` + `MediaMuxer` stream-copy remuxing of MP4 video and M4A audio tracks. |
| **Reliability &amp; layout** | Non-destructive Room `MIGRATION_1_2`, isolated 200ms `PlaybackProgress` `StateFlow`, `WindowWidthSizeClass.Expanded` two-column watch screen, tap-to-load comment replies, DataStore corruption recovery, `UncaughtExceptionHandler` writing `last_crash.txt`, backup `v2` (retains `v1` + web `localStorage` import), and `usesCleartextTraffic="false"`. |

Deep links open directly in the player for `hackertube.org/watch/*`, `youtu.be/*`, `youtube.com/watch`, `m.youtube.com/watch`, and `/shorts/` / `/live/` routes.

## Architecture

<img src="docs/assets/architecture.svg" alt="HackerTube 4-module architecture diagram" width="100%" />

| Module | Responsibility |
| --- | --- |
| `:app` | Jetpack Compose UI (`2026.12.00` BOM), Material 3 (`1.5.0`), Koin DI, `HackerTubePlaybackService`, `PlayerController`, `DownloadWorker`, `Media3StreamMuxer`, and bundled XZ seed asset. |
| `:core:data` | Room `v2` database + FTS4 (`MIGRATION_1_2`), `SeedImporter` (XZ/ZIP streaming), `HackerTubeApiClient`, `SettingsStore`, `BackupManager`, and persistent RYD/DeArrow TTL caches. |
| `:core:extractor` | `NewPipeVideoExtractor` (`def4573680`), `OkHttpDownloader` with ASCII-sanitized host-scoped cookies, `HttpPoTokenProvider` with invalidation and negative backoff, and `fetchCommentReplies`. |
| `:core:sponsorblock` | Pure JVM OkHttp clients for SponsorBlock, DeArrow, and Return YouTube Dislike with transient `5xx` retry, `429` circuit breaker, and bounded LRU caches. |

## Under 17 MB — How It Fits

<img src="docs/assets/seed-pipeline.svg" alt="Offline seed compression and streaming import pipeline" width="100%" />

<img src="docs/assets/apk-budget.svg" alt="Release APK size budget chart" width="100%" />

- **Compact deduplicated seed**: Upstream catalog records are split into deduplicated story (`31,045`) and author (`17,500`) tables with `[start, len]` quote slices (`31,797,527 B` NDJSON), then XZ-compressed to **`8,282,324 B`** (`3.84x` ratio).
- **Zero-copy asset storage**: `androidResources { noCompress += listOf("xz") }` stores the seed verbatim so `XZInputStream` (`org.tukaani:xz`) streams rows into Room in bounded memory chunks. During initial seeding, FTS4 sync triggers are dropped and rebuilt once via `rebuildFts()` + `PRAGMA optimize`.
- **Lean release packaging**: `isMinifyEnabled = true`, `isShrinkResources = true`, `localeFilters += listOf("en")`, unused metadata excludes, and platform `MediaExtractor`/`MediaMuxer` remuxing bring `resources.arsc` down from `532 KB` to **`67,868 B`** and the signed `v1.1.0` APK to **`15,808,062 B`** (`15.08 MiB`, `-486,238 B` vs `v1.0.0`, **`1,191,938 B`** headroom under CI's `< 17,000,000 B` gate).

## Quick Install

1. Download `app-release.apk` and `SHA256SUMS.txt` from [Release v1.1.0](https://github.com/rsshir60/hackertube-android/releases/tag/v1.1.0) (or any [GitHub Actions](https://github.com/rsshir60/hackertube-android/actions/workflows/android-ci.yml) run artifact).
2. Verify the checksum:
   ```bash
   sha256sum -c SHA256SUMS.txt
   ```
   ```powershell
   Get-FileHash .\app-release.apk -Algorithm SHA256
   ```
3. Install on Android 12+ via your file manager (after allowing **Install unknown apps**) or `adb`:
   ```bash
   adb install -r app-release.apk
   ```

> **Signing note**: Until repository signing secrets are configured, CI builds are signed with an ephemeral debug keystore. Two debug-signed APKs from different runners (or a debug build vs a private-key release build) cannot upgrade in place without uninstalling first.

## Build from Source

Requires **JDK 17 or 21** (CI uses Temurin 21; bytecode targets Java 17 with `desugar_jdk_libs_nio`), Android SDK **`platforms;android-37.2`**, and **`build-tools;36.0.0`**. Gradle is pinned via wrapper to `9.8.2` with `distributionSha256Sum` verification.

```bash
git clone https://github.com/rsshir60/hackertube-android.git
cd hackertube-android
echo "sdk.dir=/path/to/Android/Sdk" > local.properties

./gradlew \
  :core:sponsorblock:test \
  :core:extractor:testDebugUnitTest \
  :core:data:testDebugUnitTest \
  :app:testDebugUnitTest \
  :app:lintVitalRelease \
  :app:assembleRelease
```

Windows PowerShell:

```powershell
.\gradlew.bat `
  :core:sponsorblock:test `
  :core:extractor:testDebugUnitTest `
  :core:data:testDebugUnitTest `
  :app:testDebugUnitTest `
  :app:lintVitalRelease `
  :app:assembleRelease
```

Output APK: `app/build/outputs/apk/release/app-release.apk`.

Current unit test suite (`33` tests, `0` failures): `SponsorBlockClientTest` (`10`), `DataLayerLogicTest` (`9`), `ExtractorLogicTest` (`7`), `AppLogicTest` (`7`). See [CONTRIBUTING.md](CONTRIBUTING.md) for Windows Gradle cache troubleshooting and PR checks.

## CI & Signing

[`.github/workflows/android-ci.yml`](.github/workflows/android-ci.yml) runs on pushes and pull requests to `main`, `v*` tags, and `workflow_dispatch`:

- Validates the Gradle wrapper checksum via `gradle/actions/wrapper-validation@v6`.
- Asserts `v*` tag matches `versionName` in `app/build.gradle.kts`.
- Runs all 4 module test suites, `:app:lintVitalRelease`, and `:app:assembleRelease`.
- Optionally re-signs `app-release.apk` with `apksigner` when secrets are present:

| Secret | Required | Description |
| --- | --- | --- |
| `KEYSTORE_BASE64` | Optional | Base64-encoded JKS or PKCS12 keystore |
| `KEYSTORE_PASSWORD` | Optional | Keystore password |
| `KEY_ALIAS` | Optional | Signing key alias |
| `KEY_PASSWORD` | Optional | Key password (defaults to `KEYSTORE_PASSWORD`) |

- Enforces the `< 17,000,000 B` size gate, checks `zipalign -c -v 4`, verifies signature and `assets/hackertube_seed.ndjson.xz`, writes APK delta/top-entry/JUnit totals to `$GITHUB_STEP_SUMMARY`, and uploads `app-release.apk` + `SHA256SUMS.txt`.
- On `v*` tags, extracts the matching section from [RELEASE_NOTES.md](RELEASE_NOTES.md) and publishes the GitHub Release via `softprops/action-gh-release@v3`.

## Tech Stack

Versions match [`gradle/libs.versions.toml`](gradle/libs.versions.toml).

| Component | Version |
| --- | --- |
| Android Gradle Plugin / Kotlin / KSP | `9.5.3` / `2.5.0` / `2.3.16` |
| Gradle Wrapper | `9.8.2` |
| Jetpack Compose BOM / Material 3 | `2026.12.00` / `1.5.0` |
| Media3 (`exoplayer`, `dash`, `hls`, `datasource-okhttp`, `session`, `ui`, `muxer`) | `1.11.2` |
| Room / DataStore / WorkManager | `2.8.5` / `1.3.0` / `2.12.0` |
| Koin / Coil 3 / OkHttp | `4.2.2` / `3.7.0` / `5.5.1` |
| kotlinx.serialization / kotlinx.coroutines | `1.13.0` / `1.11.0` |
| NewPipeExtractor / XZ for Java | `def4573680` / `1.13` |
| `minSdk` / `targetSdk` / `compileSdk` | `31` / `36` / `37.2` |

## Screenshots

On-device screenshots will be added after capture from physical Android hardware (no synthetic mockups).

## Credits, Developer & License

- **Catalog & archive**: [hackertube.org](https://hackertube.org) (2007–2026 Hacker News comments archive).
- **Stream extraction**: [TeamNewPipe/NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor) (`def4573680`, GPL-3.0-or-later).
- **Companion APIs**: [SponsorBlock](https://sponsor.ajay.app), [DeArrow](https://dearrow.ajay.app), and [Return YouTube Dislike](https://returnyoutubedislikeapi.com).
- **Dependencies & licenses**: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
- **Maintainer**: Ranjeet Shirsath — `ranjeetshirsath358@gmail.com` · [Issues](https://github.com/rsshir60/hackertube-android/issues) · [Security Policy](SECURITY.md)

## License

Licensed under **GNU General Public License v3.0 or later (GPL-3.0-or-later)** due to `NewPipeExtractor` integration. Full verbatim text: [LICENSE](LICENSE).
