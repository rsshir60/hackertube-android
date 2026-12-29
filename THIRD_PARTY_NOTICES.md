# Third-Party Notices & Attributions

HackerTube for Android is distributed under the **GNU General Public License v3.0 or later (GPL-3.0-or-later)** (see [LICENSE](LICENSE)), as required by its integration with `NewPipeExtractor`.

## Data & Service Attributions

| Source / API | Attribution & Notes |
| --- | --- |
| **HackerTube (`hackertube.org`)** | Curated catalog, taxonomy, playlists, and Hacker News comment archive (2007–2026: 6,454 videos, 39,834 HN comments, 16 areas, 150 categories, 27 playlists). Offline seed packaged as `app/src/main/assets/hackertube_seed.ndjson.xz`, with optional incremental/archive updates from `https://hackertube.org/download/hackertube-data.zip`. |
| **Hacker News (`news.ycombinator.com`)** | Source community stories and comments referenced in the HackerTube archive. HackerTube Android is an independent client and is not affiliated with Y Combinator. |
| **SponsorBlock (`sponsor.ajay.app`)** | Crowdsourced sponsorship and segment-skipping API by Ajay Ramachandran and contributors. Queries use privacy-preserving 4-character SHA-256 video ID hash prefixes. SponsorBlock database data is licensed under CC BY-NC-SA 4.0 by its upstream project. |
| **DeArrow (`sponsor.ajay.app` / `dearrow.ajay.app`)** | Crowdsourced non-clickbait title and thumbnail branding API by Ajay Ramachandran and contributors. Queries use privacy-preserving 4-character SHA-256 video ID hash prefixes. |
| **Return YouTube Dislike (`returnyoutubedislikeapi.com`)** | Crowdsourced dislike and rating estimate API. |
| **YouTube (`youtube.com` / `i.ytimg.com`)** | Video streams and thumbnails are fetched directly on-device via `NewPipeExtractor` and OkHttp. This project is not affiliated with or endorsed by Google LLC or YouTube. |

## Runtime Libraries

Versions match `gradle/libs.versions.toml`.

| Library | Coordinate / Ref | License |
| --- | --- | --- |
| **NewPipeExtractor** | `com.github.TeamNewPipe:NewPipeExtractor:def4573680` | **GPL-3.0-or-later** |
| **XZ for Java** | `org.tukaani:xz:1.13` | 0BSD |
| **AndroidX Core KTX** | `androidx.core:core-ktx:1.20.0` | Apache-2.0 |
| **AndroidX Core SplashScreen** | `androidx.core:core-splashscreen:1.2.0` | Apache-2.0 |
| **AndroidX Activity Compose** | `androidx.activity:activity-compose:1.13.1` | Apache-2.0 |
| **AndroidX Lifecycle** | `androidx.lifecycle:lifecycle-*-compose:2.11.1` | Apache-2.0 |
| **AndroidX Navigation Compose** | `androidx.navigation:navigation-compose:2.10.2` | Apache-2.0 |
| **AndroidX DocumentFile** | `androidx.documentfile:documentfile:1.1.0` | Apache-2.0 |
| **Jetpack Compose BOM & Material 3** | `androidx.compose:compose-bom:2026.12.00`, `material3:1.5.0` | Apache-2.0 |
| **AndroidX Media3 (ExoPlayer)** | `androidx.media3:media3-*:1.11.2` (`exoplayer`, `dash`, `hls`, `datasource-okhttp`, `session`, `ui`, `muxer`) | Apache-2.0 |
| **AndroidX Room** | `androidx.room:room-*:2.8.5` | Apache-2.0 |
| **AndroidX WorkManager** | `androidx.work:work-runtime-ktx:2.12.0` | Apache-2.0 |
| **AndroidX DataStore Preferences** | `androidx.datastore:datastore-preferences:1.3.0` | Apache-2.0 |
| **Koin** | `io.insert-koin:koin-android`, `koin-androidx-compose` (`4.2.2`) | Apache-2.0 |
| **OkHttp** | `com.squareup.okhttp3:okhttp:5.5.1` | Apache-2.0 |
| **kotlinx.serialization JSON** | `org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0` | Apache-2.0 |
| **kotlinx.coroutines** | `org.jetbrains.kotlinx:kotlinx-coroutines-{core,android}:1.11.0` | Apache-2.0 |
| **Coil 3** | `io.coil-kt.coil3:coil-compose`, `coil-network-okhttp` (`3.7.0`) | Apache-2.0 |
| **Core Library Desugaring (NIO)** | `com.android.tools:desugar_jdk_libs_nio:2.1.5` | GPL-2.0-with-classpath-exception |

Transitive dependencies resolved via `NewPipeExtractor` (for example, `nanojson`, `jsoup`, `rhino`, `protobuf-javalite`, and `jsr305`) and other libraries remain governed by their respective upstream licenses.

## Build & Test Tooling

| Tool / Library | Version | License |
| --- | --- | --- |
| Android Gradle Plugin | `9.5.3` | Apache-2.0 |
| Kotlin & Compose/Serialization plugins | `2.5.0` | Apache-2.0 |
| KSP | `2.3.16` | Apache-2.0 |
| Room Gradle Plugin | `2.8.5` | Apache-2.0 |
| JUnit 4 (test only) | `4.13.2` | EPL-1.0 |
| JUnit Jupiter (test only) | `5.14.5` | EPL-2.0 |
| OkHttp MockWebServer (test only) | `5.5.1` | Apache-2.0 |
| kotlinx-coroutines-test (test only) | `1.11.0` | Apache-2.0 |
| Gradle Wrapper | `9.8.2` | Apache-2.0 |

## Copyleft Notice

Because `NewPipeExtractor` is licensed under GPL-3.0-or-later, any redistribution of modified or compiled binaries of this application must also provide the corresponding source code under the terms of GPL-3.0-or-later.
