# Security Policy

## Supported Versions

| Version | Supported |
| --- | --- |
| `1.0.x` | Yes |

## Reporting a Vulnerability

Do not open a public issue on [rsshir60/hackertube-android](https://github.com/rsshir60/hackertube-android/issues) for security vulnerabilities.

Report vulnerabilities privately via email (or GitHub Private Vulnerability Reporting if enabled on the repository):

- **Maintainer**: Ranjeet Shirsath
- **Email**: `ranjeetshirsath358@gmail.com`

Include:
1. Affected version / commit SHA and Android version.
2. Reproduction steps or minimal proof of concept.
3. Impact assessment (e.g., arbitrary file access, intent injection, network exposure, archive parsing crash).

You can expect an acknowledgment within 7 days and coordinated disclosure once a fix is ready.

## Security & Privacy Model

- **Cleartext Disabled**: `android:usesCleartextTraffic="false"` is enforced in `AndroidManifest.xml`; all outbound connections use HTTPS.
- **No Analytics / Tracking SDKs**: No ad SDKs, crash-reporting trackers, or third-party telemetry libraries are compiled into the app.
- **Hash-Prefix Privacy**: SponsorBlock and DeArrow lookups send only the first 4 hex characters of the video ID's SHA-256 hash (`GET /api/skipSegments/<prefix>`, `GET /api/branding/<prefix>`), avoiding sending the exact watched video ID.
- **Direct On-Device Extraction**: Video streams are resolved directly on-device via `NewPipeExtractor` and OkHttp without routing playback through an intermediary proxy.
- **FileProvider Scope**: Shared/exported files are exposed strictly via a non-exported `FileProvider` (`android:exported="false"`, `grantUriPermissions="true"`).
- **Backup & Archive Handling**: User backups and imported `hackertube-data.zip` archives are parsed locally; zip entries are matched strictly by basename (`videos.jsonl`, `mentions.jsonl`, `related.jsonl`) rather than extracting arbitrary filesystem paths (no Zip Slip path writes).
- **Release Signing & Keystores**: Signing keys are never stored in version control. Unconfigured local/CI builds sign with the standard debug keystore for sideload compatibility; production releases should sign with dedicated keys supplied exclusively via GitHub Actions Secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) or local environment variables. Verify downloaded release APKs against the published `SHA256SUMS.txt`.
