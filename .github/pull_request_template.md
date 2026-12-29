## Summary

<!-- Briefly describe what changed and why. Link related issue(s). -->

## Test Plan

- [ ] `./gradlew :core:sponsorblock:test :core:extractor:testDebugUnitTest :core:data:testDebugUnitTest :app:testDebugUnitTest :app:lintVitalRelease :app:assembleRelease`

## Checklist

- [ ] Release APK (`app/build/outputs/apk/release/app-release.apk`) stays strictly under **17,000,000 bytes** (< 17 MB).
- [ ] No secrets, keystores, `local.properties`, APKs, or build caches staged.
- [ ] Room schema exports (`core/data/schemas/**`) and explicit `Migration` added if `@Database` schema changed.
- [ ] Changes are compatible with **GPL-3.0-or-later**, and `THIRD_PARTY_NOTICES.md` updated if dependencies or upstream APIs changed.
- [ ] Unit tests added or updated for new behavior.
