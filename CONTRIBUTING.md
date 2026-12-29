# Contributing to HackerTube for Android

Thanks for contributing. HackerTube is licensed under **GPL-3.0-or-later**; by submitting a pull request, you agree that your contribution is licensed under the same terms.

## Prerequisites

- **JDK**: 17 or 21 (CI uses Temurin 21; bytecode targets Java 17 with NIO core library desugaring).
- **Android SDK**:
  - `platforms;android-37.2` (`compileSdk` 37, minor API level 2)
  - `build-tools;36.0.0`
  - `minSdk = 31` (Android 12+)
  - `targetSdk = 36`
- **Gradle**: Use the included wrapper (`./gradlew` / `.\gradlew.bat`) pinned to Gradle `9.8.2`.

## Local Setup

1. Clone the repository (or fork [rsshir60/hackertube-android](https://github.com/rsshir60/hackertube-android)):
   ```bash
   git clone https://github.com/rsshir60/hackertube-android.git
   cd hackertube-android
   ```
2. Create `local.properties` at the repo root (gitignored) pointing to your Android SDK:
   ```properties
   sdk.dir=/path/to/Android/Sdk
   ```
3. Run the unit tests, lint, and release build verification:
   ```bash
   ./gradlew :core:sponsorblock:test :core:extractor:testDebugUnitTest :core:data:testDebugUnitTest :app:testDebugUnitTest :app:lintVitalRelease :app:assembleRelease
   ```
   On Windows PowerShell:
   ```powershell
   .\gradlew.bat :core:sponsorblock:test :core:extractor:testDebugUnitTest :core:data:testDebugUnitTest :app:testDebugUnitTest :app:lintVitalRelease :app:assembleRelease
   ```
   > **Troubleshooting (Windows cache)**: If Gradle prints `Corrupted IndexBlock ... in cache ...\.gradle\caches\journal-1\file-access.bin`, stop Gradle daemons (`.\gradlew.bat --stop`) and delete `~\.gradle\caches\journal-1\file-access.bin` — Gradle rebuilds the journal automatically on the next run.

## Hard Constraints & Conventions

- **APK Size Budget**: `app/build/outputs/apk/release/app-release.apk` must stay strictly under **17,000,000 bytes** (< 17 MB). Do not bundle FFmpeg, duplicate fonts, or uncompressed catalog assets. `hackertube_seed.ndjson.xz` must remain uncompressed in the APK (`noCompress += listOf("xz")`) so it streams zero-copy without double compression.
- **No Secrets or Local Artifacts**: Never commit `local.properties`, `*.jks`, `*.keystore`, `*.p12`, `*.pfx`, `keystore.properties`, `*.apk`, or `*.aab`.
- **Module Boundaries**:
  - `:core:sponsorblock` — Pure JVM Kotlin clients for SponsorBlock, DeArrow, and Return YouTube Dislike (JUnit 5 + MockWebServer tests).
  - `:core:extractor` — `NewPipeExtractor` wrapper and OkHttp downloader (keep consumer ProGuard rules updated when touching reflection paths).
  - `:core:data` — Room database, FTS4 search, XZ/ZIP seed importer, DataStore settings, backup/restore, and `hackertube.org` API client. Commit updated Room schema JSON files under `core/data/schemas/` whenever the DB version changes.
  - `:app` — Jetpack Compose UI, Koin DI, Media3 playback service, PiP, and WorkManager download/muxing pipeline.
- **Formatting**: Follow `kotlin.code.style=official` (declared in `gradle.properties`).
- **License Compliance**: Any new runtime dependency must be compatible with **GPL-3.0-or-later** and added to `THIRD_PARTY_NOTICES.md`.

## Pull Request Checklist

- [ ] Changes are scoped and clearly explained (reference the relevant [issue](https://github.com/rsshir60/hackertube-android/issues) if any).
- [ ] All unit tests pass across `:core:sponsorblock`, `:core:extractor`, `:core:data`, and `:app`.
- [ ] `:app:lintVitalRelease` passes with no new errors.
- [ ] Release APK builds cleanly and remains under `17,000,000` bytes.
- [ ] Room schema exports (`core/data/schemas/**`) updated if `@Database` schema changed.
- [ ] `THIRD_PARTY_NOTICES.md` updated if dependencies or upstream APIs changed.
