# ORCA v1.1.0 — Engineering, Migration & Verification Report

**Project**: ORCA (based on `notPipe`, WTFPL v2)  
**Developer**: Malek Hassan Ashour  
**Copyright**: Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.  
**License**: GNU General Public License v3.0 (`GPL-3.0-only`)  
**Application ID**: `com.malekhassan.orca`  
**Java Namespace**: `io.github.gohoski.orca`  
**Version**: `v1.1.0` (`versionCode = 3`)  
**Target Android**: Android 7.0 – Android 16+ (`minSdk = 24`, `compileSdk = 36`, `targetSdk = 36`)

> **Note on Android 17 (API 37)**: The build environment ships Android SDK Platform `36` and Build Tools `36.0.0`. `compileSdk` and `targetSdk` remain pinned to `36` until API 37 is available in the SDK toolchain.

---

## 1. Pre-Change Audit & Security Hardening Summary

| Area | Earlier State | Risk / Limitation | ORCA Remediation |
|---|---|---|---|
| Build System | Gradle 3.3, AGP 2.3.2, `AndResGuard`, `jcenter` | Incompatible with JDK 17/21 and modern Android SDKs | Upgraded to Gradle 9.3.1, AGP 9.1.1, JDK 21, `google()` + `mavenCentral()` |
| SDK & Manifest | `minSdk 1`, `targetSdk 25`, `android:allowBackup="true"` | Fails Android 12+ `exported` & Play target SDK rules; backups risked including `orca_auth` | `minSdk 24`, `targetSdk 36`, explicit `android:exported`, `android:allowBackup="false"`, `WRITE_EXTERNAL_STORAGE` capped at `maxSdkVersion="28"` |
| Security / TLS | Legacy `SSLDisabler` + unsigned HTTP `http://144.31.189.129/notPipe.json` instance updates | MITM vulnerability on HTTPS and unauthenticated instance injection | Removed `SSLDisabler`; system CA TLS via `network_security_config.xml`; HTTPS-only `InstancesUpdater` with detached ECDSA P-256 `.sig` verification, rollback check, URL validation, bundled fallback (`res/raw/default_instances.json`), and `LoginActivity` HTTP warning |
| Storage & Provider | Direct `/sdcard/notPipe` paths, `file://` URIs, fixed provider authority | `FileUriExposedException` on Android 7+, Scoped Storage failures on API 29+, cross-flavor authority conflict | App-specific cache/downloads dirs, `MediaStore.Downloads` (`Downloads/ORCA`) on API 29+, `${applicationId}.videos` (`com.malekhassan.orca.videos`) |
| Discovery & Shorts | Upstream popular/search lists only | No regional personalization or dedicated portrait Shorts experience | Added `RegionDetector` (HTTPS IP geolocation + manual override), SQLite cache/history/ranking (`OrcaDatabaseHelper` v2), `DiscoveryRepository`, and `ShortsActivity` |
| Docs & Attribution | Stale `notPipe` files (`AGENTS.md`, `README.ru.md`), `All Rights Reserved` beside GPL-3.0, mismatched IDs/test counts | Contradicted `app/build.gradle` and actual license terms | Aligned docs/headers to `com.malekhassan.orca`, `v1.1.0`, `GPL-3.0-only`, and actual tested counts |

---

## 2. Preserved & Added Component Inventory

| Feature | Implementation Class(es) | Status in Code |
|---|---|---|
| Multi-API Random Instance Failover | `api.Manager`, `Invidious`, `Yt2009`, `Piped`, `TypeType`, `YtApiLegacy` | Active (unit-tested in `ManagerFailoverTest`) |
| Signed Remote Instance Updater | `util.InstancesUpdater`, `util.InstancesVerifier`, `res/raw/default_instances.json` | Active (unit-tested in `InstancesVerifierTest`; owner must provision offline ECDSA keypair before hosting updates) |
| Regional Discovery & Ranking | `region.RegionDetector`, `discovery.DiscoveryRepository`, `discovery.RecommendationRanker`, `db.OrcaDatabaseManager` | Active (tested in `OrcaDatabaseTest`, `RegionalDiscoveryTest`, `ShortsAndRankingTest`) |
| ORCA Shorts | `ShortsActivity`, `discovery.ShortsDetector` | Implemented (logic unit-tested; device playback `NOT TESTED`) |
| Search, Channels & Video Playback | `MainActivity`, `VideoActivity`, `ChannelActivity` | Active (device runtime `NOT TESTED`) |
| Video Downloader & Sharing | `VideoStorage`, `VideoContentProvider` (`com.malekhassan.orca.videos`) | Active (filename/authority unit-tested; on-device `MediaStore` `NOT TESTED`) |
| Account Auth & Subscriptions Cache | `LoginActivity`, `auth.AuthManager` (`orca_auth`), `auth.SubscriptionCache` (`orca_subs`) | Active (`LoginActivity` warns before `http://` auth; backups disabled via `allowBackup="false"`) |
| Categorized Settings & Arabic RTL | `SettingsActivity`, `util.LocaleHelper`, `res/values-ar/strings.xml` | Active (`LocaleHelper` tested; device RTL QA `NOT TESTED`) |

---

## 3. Dependencies & Licenses Audit

| Component | Source / Coordinate | License | Compatibility Notes |
|---|---|---|---|
| **ORCA Modifications** | `io.github.gohoski.orca` additions & edits | **GNU GPL v3.0** (`GPL-3.0-only`) | Primary project license (`LICENSE`); per-file authorship preserved in source headers |
| **Android Framework SDK** | Platform API 36 | Apache 2.0 (system library) | System library exception under GPL-3.0; zero extra third-party runtime libraries |
| **notPipe Upstream Base** | Adapted upstream base | **WTFPL v2** | GPL-3.0-compatible permissive license; preserved in `LICENSE-NOTPIPE` and `NOTICE` |
| **NNJSON (`cc.nnproject.json`)** | Bundled unmodified source | **MIT License** | GPL-3.0-compatible permissive license; preserved in `LICENSE-NNJSON` and `NOTICE` |
| **JUnit 4** | `junit:junit:4.13.2` (`testImplementation`) | **EPL 1.0** | Build-time test runner only; not packaged into APK |
| **Robolectric** | `org.robolectric:robolectric:4.16.1` (`testImplementation`) | **MIT License** | Build-time local Android framework tests only; not packaged into APK |

---

## 4. Residual `notPipe` & Legacy Endpoint Audit

1. **`Config.LEGACY_INSTANCES_UPDATE_URL` (`http://144.31.189.129/notPipe.json`)**: No longer used as the default updater URL (`Config.DEFAULT_INSTANCES_UPDATE_URL` points to `https://raw.githubusercontent.com/malek-hassan-ashour/ORCA/main/instances.json`). Retained solely as a migration constant in `ConfigManager.loadConfig()` so upgrading users automatically switch away from the legacy endpoint without losing existing preferences.
2. **Upstream Attribution & Licenses**: `LICENSE-NOTPIPE`, `NOTICE`, `CHANGELOG.md`, `ORCA_REPORT.md`, and upstream source headers (`Gleb`, `Qwen`, `opencode`) remain intact to preserve proper attribution.
3. **Package Namespace**: `namespace "io.github.gohoski.orca"` remains the internal Java R/package namespace, while Android `applicationId` and `VideoContentProvider` authority are `com.malekhassan.orca` and `com.malekhassan.orca.videos`.

---

## 5. Known Limitations

- **Cleartext HTTP Community Instances**: `res/xml/network_security_config.xml` and `AndroidManifest.xml` still permit cleartext traffic globally because several community `yt2009` / `YtAPILegacy` servers operate over `http://` only. `LoginActivity` warns before authenticating to `http://` hosts, and `InstancesUpdater` rejects non-HTTPS updater URLs, but video/API traffic to `http://` backends is unencrypted.
- **Placeholder Instance-Signing Public Key**: `InstancesVerifier.DEFAULT_PUBLIC_KEY_BASE64` ships with a placeholder P-256 public key (no private key committed). Remote signed updates will fail signature verification until the owner generates an offline keypair via `tools/sign_instances.sh`, embeds their own public key, and hosts signed `instances.json` + `instances.json.sig`. Meanwhile, the bundled `res/raw/default_instances.json` fallback keeps first-run startup working.
- **Third-Party Backend Reliability & ToS**: Public Invidious, Piped, yt2009, TypeType, and YtAPILegacy instances frequently experience rate limits, IP blocks, or downtime, and interacting with unofficial YouTube frontends carries platform ToS considerations.
- **No Device / Emulator Execution**: This environment has no Android Emulator, physical hardware, or ADB connection. All UI, video playback, MediaStore downloads, and RTL rendering require manual verification using `docs/MANUAL_QA.md`.

---

## 6. Test & Verification Matrix

> **Truthfulness Commitment**: Only commands actually run in this environment are marked `PASS`. No Android Emulator, physical device, ADB daemon, or GitHub release secrets exist in this container; all device runtime checks are explicitly marked `NOT TESTED`.

| Check / Scenario | Environment | Status | Evidence / Notes |
|---|---|---|---|
| Gradle 9.3.1 + AGP 9.1.1 + SDK 36 Debug APK Build | Linux container, JDK 21 | **PASS** | `./gradlew :app:assembleDebug --no-daemon` succeeded (`BUILD SUCCESSFUL`) |
| JVM & Robolectric Unit Tests (37 `@Test` methods across 7 suites) | Linux container, JDK 21 | **PASS** | `./gradlew :app:testDebugUnitTest --no-daemon` passed 37/37 (`ExampleUnitTest`: 10, `InstancesVerifierTest`: 8, `OrcaDatabaseTest`: 6, `RegionalDiscoveryTest`: 2, `ShortsAndRankingTest`: 4, `ManagerFailoverTest`: 4, `ConfigMigrationTest`: 3; 0 skipped, 0 failed) |
| Android 7.0–9.0 Runtime Permissions & Playback | Physical device / Emulator (API 24–28) | **NOT TESTED** | No Android Emulator or ADB available in build container |
| Android 10–16 Scoped Storage, `MediaStore.Downloads` & `VideoContentProvider` | Physical device / Emulator (API 29–36) | **NOT TESTED** | No Android Emulator or ADB available in build container |
| Live Signed `instances.json` Update, Playback & Arabic RTL on Device | Physical device / Emulator | **NOT TESTED** | Requires owner signing keypair + real device testing (`docs/MANUAL_QA.md`) |
| GitHub Actions Signed Release APK & GitHub Release | GitHub Actions Runner with Repository Secrets | **NOT TESTED** | Executed only in GitHub Actions with `ORCA_KEYSTORE_BASE64` and signing secrets |
