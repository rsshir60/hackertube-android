# HackerTube for Android

[![Android CI](https://github.com/rsshir60/hackertube-android/actions/workflows/android-ci.yml/badge.svg)](https://github.com/rsshir60/hackertube-android/actions/workflows/android-ci.yml)
[![License: GPL v3+](https://img.shields.io/badge/License-GPLv3%2B-blue.svg)](LICENSE)
[![Android 12+](https://img.shields.io/badge/Android-12%2B%20(API%2031)-3DDC84?logo=android&logoColor=white)](app/build.gradle.kts)
[![APK Size](https://img.shields.io/badge/APK%20Size-%3C%2017%20MB-success)](#compact-offline-first-design)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.5.0-7F52FF?logo=kotlin&logoColor=white)](gradle/libs.versions.toml)

The YouTube videos that Hacker News keeps telling each other to watch — packaged as a native, ad-free, offline-first Android 12+ client powered by **NewPipeExtractor**, **Media3 ExoPlayer**, **SponsorBlock**, and a complete bundled catalog from [hackertube.org](https://hackertube.org).

## Features

- **Complete Bundled Archive (Offline-First)**: Ships **6,454 videos**, **39,834 Hacker News comments**, **16 areas**, **150 categories**, and **27 curated playlists** from the 2007–2026 Hacker News archive — browseable and full-text searchable immediately with zero account or server login.
- **Native Ad-Free Playback**: Extracts streams directly on-device with `NewPipeExtractor` (`def4573680`) and plays DASH/HLS/progressive streams in **Media3 ExoPlayer (`1.11.2`)**.
- **Background Playback & PiP**: Foreground `MediaSessionService` supports background audio playback, media controls, and Picture-in-Picture.
- **SponsorBlock, DeArrow & Return YouTube Dislike**:
  - Automatic SponsorBlock handling (`skip`, `mute`, `poi`, `chapter`) via SHA-256 4-hex-char hash prefixes.
  - Optional DeArrow non-clickbait titles and thumbnail timestamps via hash-prefix lookups.
  - Return YouTube Dislike vote/rating estimates.
- **Offline Downloads Without FFmpeg**: WorkManager-scheduled downloads combine separate MP4 video and M4A audio streams using Android's native `MediaExtractor` and `MediaMuxer` (zero re-encoding, zero FFmpeg APK bloat).
- **Live Catalog Sync & Backups**: Pull updated archives from `hackertube.org/download/hackertube-data.zip` or import local zip backups, with full backup/restore for local state.
- **Deep Link Support**: Handles `hackertube.org/watch/*`, `youtu.be/*`, `youtube.com/watch`, `m.youtube.com/watch`, and `youtube.com/shorts/*`.
- **Android 12+ Native Stack**: Jetpack Compose (`2026.12.00` BOM), Material 3 (`1.5.0`), splash screen API, edge-to-edge layout, HTTPS-only networking (`usesCleartextTraffic="false"`), and no tracking/analytics SDKs.

## Architecture

```mermaid
flowchart TD
    subgraph UI["app (org.hackertube.android)"]
        Screens["Compose Screens & ViewModels"]
        Player["Media3 PlaybackService & PiP"]
        Downloads["WorkManager & Media3StreamMuxer"]
        Seed["assets/hackertube_seed.ndjson.xz (8.28 MB)"]
    end

    subgraph Data["core:data"]
        Room["Room + FTS4 Database"]
        Importer["SeedImporter (XZ / ZIP O(1) stream)"]
        Api["HackerTubeApiClient (hackertube.org)"]
        Store["DataStore Settings & BackupManager"]
    end

    subgraph Extractor["core:extractor"]
        NPE["NewPipeExtractor (def4573680)"]
        OkHttpDL["OkHttpDownloader"]
    end

    subgraph Companion["core:sponsorblock"]
        SB["SponsorBlockClient (SHA-256 prefix)"]
        DA["DeArrowClient (SHA-256 prefix)"]
        RYD["ReturnYouTubeDislikeClient"]
    end

    Screens --> Room
    Screens --> Store
    Screens --> Player
    Screens --> Downloads
    Screens --> SB
    Screens --> DA
    Screens --> RYD
    Player --> NPE
    Downloads --> NPE
    Seed --> Importer
    Api --> Importer
    Importer --> Room
    NPE --> OkHttpDL
```

### Module Breakdown

| Module | Purpose |
| --- | --- |
| `:app` | Jetpack Compose UI, Koin DI, `HackerTubePlaybackService`, PiP, `DownloadWorker`, native `Media3StreamMuxer`, and bundled XZ seed asset. |
| `:core:data` | Room entities/DAOs + FTS4 search, `SeedImporter`, `HackerTubeApiClient`, `SettingsStore` (DataStore), and `BackupManager`. |
| `:core:extractor` | `NewPipeVideoExtractor` and `OkHttpDownloader` wrapping `com.github.TeamNewPipe:NewPipeExtractor`. |
| `:core:sponsorblock` | Pure JVM Kotlin clients for SponsorBlock, DeArrow, and Return YouTube Dislike. |

## Compact Offline-First Design (< 17 MB)

Shipping nearly 20 years of curated video metadata and 39,834 Hacker News comments without blowing up APK size relies on three deliberate choices:

1. **Deduplicated NDJSON + XZ Compression**: `app/src/main/assets/hackertube_seed.ndjson.xz` (`8,282,324` bytes / ~7.90 MiB) stores videos, taxonomy, playlists, related edges, deduplicated author/story tables, and slice-referenced comment quotes as compact arrays compressed with XZ.
2. **Zero-Copy Asset Packaging**: `androidResources { noCompress += listOf("xz") }` prevents ZIP from double-compressing the seed so `AssetManager` opens it cleanly and `XZInputStream` (`org.tukaani:xz`) streams rows into Room + FTS4 in bounded memory chunks on first launch.
3. **R8 Shrinking & Native Muxing**: Release builds enable `isMinifyEnabled = true` and `isShrinkResources = true`, and downloads remux streams using platform `MediaExtractor`/`MediaMuxer` instead of bundling FFmpeg binaries. CI enforces a hard **`< 17,000,000 bytes`** APK size gate on every build.

## Build Instructions

### Requirements

- **JDK**: 17 or 21 (CI uses Temurin 21; bytecode targets Java 17 with `desugar_jdk_libs_nio`).
- **Android SDK**: `platforms;android-37.2` (`compileSdk` 37, minor API level 2) and `build-tools;36.0.0`.
- **Gradle**: Included wrapper pinned to `9.8.2`.

### Local Build

1. Clone the repository and create `local.properties` (gitignored):
   ```bash
   git clone https://github.com/rsshir60/hackertube-android.git
   cd hackertube-android
   ```
   ```properties
   sdk.dir=/path/to/Android/Sdk
   ```
2. Run tests, lint, and assemble the release APK:
   ```bash
   ./gradlew :core:sponsorblock:test :core:extractor:testDebugUnitTest :core:data:testDebugUnitTest :app:testDebugUnitTest :app:lintVitalRelease :app:assembleRelease
   ```
   On Windows PowerShell:
   ```powershell
   .\gradlew.bat :core:sponsorblock:test :core:extractor:testDebugUnitTest :core:data:testDebugUnitTest :app:testDebugUnitTest :app:lintVitalRelease :app:assembleRelease
   ```
3. Output APK: `app/build/outputs/apk/release/app-release.apk`.

Without custom signing credentials, `assembleRelease` signs with the standard local debug keystore so the APK installs directly on Android 12+ devices for testing and sideloading.

## GitHub Actions CI & Sideloading Releases

The workflow in [`.github/workflows/android-ci.yml`](.github/workflows/android-ci.yml):

- Runs on pushes and pull requests to `main`, on `v*` tags, and via manual `workflow_dispatch`.
- Executes unit tests across `:core:sponsorblock`, `:core:extractor`, `:core:data`, and `:app`, runs `:app:lintVitalRelease`, and builds `:app:assembleRelease`.
- Fails the build if `app-release.apk` is `>= 17,000,000` bytes.
- Optionally re-signs the APK with a production keystore when repository secrets are configured:
  - `KEYSTORE_BASE64` — base64-encoded `.jks`/`.keystore` file
  - `KEYSTORE_PASSWORD` — keystore password
  - `KEY_ALIAS` — signing key alias
  - `KEY_PASSWORD` — key password (falls back to `KEYSTORE_PASSWORD` if omitted)
- Generates `SHA256SUMS.txt` and uploads both `app-release.apk` and `SHA256SUMS.txt` as workflow artifacts.
- Automatically publishes a GitHub Release on `v*` tags via `softprops/action-gh-release@v3`.

### Installing a Release APK

1. Download `app-release.apk` and `SHA256SUMS.txt` from [GitHub Releases](https://github.com/rsshir60/hackertube-android/releases) (or a [GitHub Actions](https://github.com/rsshir60/hackertube-android/actions/workflows/android-ci.yml) run artifact).
2. Verify integrity:
   ```bash
   sha256sum -c SHA256SUMS.txt
   ```
3. Enable **Install unknown apps** for your browser or file manager on Android 12+, then install `app-release.apk` (or via `adb install -r app-release.apk`).

> **Note**: APKs signed with a debug keystore (from local builds or unsigned-secret CI runs) and APKs signed with a private release keystore cannot update over each other without uninstalling first.

## Credits & Attributions

- **Catalog & Taxonomy**: Exported from [hackertube.org](https://hackertube.org) (2007–2026 Hacker News comments archive).
- **Stream Extraction**: [TeamNewPipe/NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor) (`def4573680`, GPL-3.0-or-later).
- **Community APIs**: [SponsorBlock](https://sponsor.ajay.app), [DeArrow](https://dearrow.ajay.app), and [Return YouTube Dislike](https://returnyoutubedislikeapi.com).
- Full library and license inventory: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## Developer

- **Ranjeet Shirsath** — Android Developer & Creator
- Repository: [github.com/rsshir60/hackertube-android](https://github.com/rsshir60/hackertube-android)
- Issues: [github.com/rsshir60/hackertube-android/issues](https://github.com/rsshir60/hackertube-android/issues)
- Contact: `ranjeetshirsath358@gmail.com`
- Security disclosures: see [SECURITY.md](SECURITY.md)

## License

This project is licensed under the **GNU General Public License v3.0 or later (GPL-3.0-or-later)** because it links against `NewPipeExtractor`. See [LICENSE](LICENSE) for the full verbatim license text and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for third-party licenses and attributions.
