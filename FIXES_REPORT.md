# ORCA — Fixes Report (F1–F10)

Generated against `app/build.gradle` (`applicationId "com.malekhassan.orca"`, `namespace "io.github.gohoski.orca"`, `versionCode 3`, `versionName "1.1.0"`, `minSdk 24`, `compileSdk/targetSdk 36`, Java 17).

## Finding Status Summary

| # | Finding | Status | Summary of Resolution |
|---|---|---|---|
| **F1** | Unauthenticated cleartext HTTP remote instance updates (`http://144.31.189.129/notPipe.json`) | **FIXED (needs owner key provisioning for live updates)** | Replaced default URL with `https://raw.githubusercontent.com/malek-hassan-ashour/ORCA/main/instances.json`; implemented `InstancesVerifier` (HTTPS-only updater URL, detached ECDSA P-256 `SHA256withECDSA` verification over raw bytes before JSON parsing, monotonic `version`/`timestamp` rollback protection, strict entry validation, atomic failure rejection); added `tools/sign_instances.sh`, `docs/INSTANCE_SIGNING.md`, and `*.pem`/`*.key`/`*.p8` in `.gitignore`. Embedded public key is a placeholder until the owner runs offline `genkey` and publishes signed `instances.json` + `.sig`. |
| **F2** | README claimed TLS hardening while cleartext traffic was globally enabled | **FIXED / NEEDS OWNER DECISION** | Updated Settings/About/README/ORCA_REPORT to disclose honestly that HTTPS uses Android system CAs while `cleartextTrafficPermitted="true"` remains enabled for legacy HTTP community backends (`yt2009`, `YtAPILegacy`). Added explicit `AlertDialog` warning in `LoginActivity` before sending credentials/auth requests to any `http://` host. |
| **F3** | Default feed depended on an upstream third-party server | **FIXED** | Added bundled local snapshot `app/src/main/res/raw/default_instances.json` + root `instances.json`, loaded via `ConfigManager.ensureInstancesConfigured()`, and switched `Config.DEFAULT_INSTANCES_UPDATE_URL` to owner's GitHub raw HTTPS URL with automatic one-way migration from `http://144.31.189.129/notPipe.json`. |
| **F4** | Docs contradicted `app/build.gradle` (`applicationId`, version, `@Test` count, unverified claims) | **FIXED** | Synchronized `README.md`, `README.ru.md`, `NOTICE`, `CHANGELOG.md`, `ORCA_REPORT.md`, and localized strings with `applicationId = "com.malekhassan.orca"`, `versionName = "1.1.0"`, `versionCode = 3`, and exact verified test count (**37 `@Test` methods** across 7 suites); removed unverified hype ("Enterprise", "Zero incompatibilities exist") and added "Known Limitations". |
| **F5** | Misleading "Independent" / "Original ORCA contributions" / contradictory "All Rights Reserved" beside GPL-3.0 | **FIXED** | Replaced "Independent" with `"based on notPipe (WTFPL v2)"`; removed `"All Rights Reserved"` beside GPL in source headers, XML strings, `.github/workflows/build.yml`, `NOTICE`, `README.md`, `CHANGELOG.md`, and `ORCA_REPORT.md`, using `Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.`; preserved all upstream author headers (`Gleb`, `Qwen`, `opencode`), `LICENSE`, `LICENSE-NOTPIPE`, and `LICENSE-NNJSON`. |
| **F6** | Stale `AGENTS.md` and `README.ru.md` describing legacy `notPipe` (Java 1.5, API 1, SSL disabled) | **FIXED** | Rewrote `AGENTS.md` for ORCA (Java 17, `minSdk 24`, Gradle 9.3.1, working `./gradlew` commands, truthfulness rule, `cc.nnproject.json` immutability) and updated `README.ru.md` to mirror the corrected English README (recommended default). |
| **F7** | No unit tests for `Manager` failover, `InstancesUpdater`/`InstancesVerifier`, or `Config` migration; no manual QA guide | **FIXED** | Added `InstancesVerifierTest` (8 tests), `ManagerFailoverTest` (4 tests), `ConfigMigrationTest` (3 Robolectric tests), and expanded `AuthManager` URL validation/config tests in `ExampleUnitTest` (total **37 passing tests**). Confirmed CI runs `:app:testDebugUnitTest`. Created `docs/MANUAL_QA.md`. On-device checks remain `NOT RUN`. |
| **F8** | God classes (`VideoActivity.java`, `MainActivity.java`) | **NOT DONE (OPTIONAL)** | Master prompt marks Phase 7 optional after Phases 1–6; left untouched to preserve stability without risking playback/UI regressions. |
| **F9** | `android:allowBackup="true"` with `orca_auth` / `orca_subs` | **FIXED** | Audited `AuthManager` (`orca_auth` stores `auth_type`, `auth_instance`, `auth_token`) and `SubscriptionCache` (`orca_subs` stores `subs_account` with token + cached IDs); set `android:allowBackup="false"` in `app/src/main/AndroidManifest.xml`. |
| **F10** | `VideoContentProvider` authority hardcoded independently of `applicationId` | **FIXED** | Confirmed `${applicationId}.videos` in `app/src/main/AndroidManifest.xml`, `BuildConfig.APPLICATION_ID + ".videos"` in `VideoContentProvider.java`, `VideoStorage.java` compatibility, and `ExampleUnitTest` (`com.malekhassan.orca.videos`). Note: any previously installed package using the old `io.github.gohoski.orca.videos` authority differs from `com.malekhassan.orca.videos`, which is already the active authority for `applicationId "com.malekhassan.orca"`. |

---

## Modified & Added Files

### Added
- `/app/src/main/java/io/github/gohoski/orca/util/InstancesVerifier.java`
- `/app/src/main/res/raw/default_instances.json`
- `/instances.json`
- `/tools/sign_instances.sh`
- `/docs/INSTANCE_SIGNING.md`
- `/docs/MANUAL_QA.md`
- `/app/src/test/java/io/github/gohoski/orca/InstancesVerifierTest.java`
- `/app/src/test/java/io/github/gohoski/orca/api/ManagerFailoverTest.java`
- `/app/src/test/java/io/github/gohoski/orca/config/ConfigMigrationTest.java`
- `/FIXES_REPORT.md`

### Modified
- `/.gitignore`
- `/.github/workflows/build.yml`
- `/app/src/main/AndroidManifest.xml`
- `/app/src/main/java/io/github/gohoski/orca/MainActivity.java`
- `/app/src/main/java/io/github/gohoski/orca/SettingsActivity.java`
- `/app/src/main/java/io/github/gohoski/orca/LoginActivity.java`
- `/app/src/main/java/io/github/gohoski/orca/OrcaApp.java`
- `/app/src/main/java/io/github/gohoski/orca/VideoStorage.java`
- `/app/src/main/java/io/github/gohoski/orca/api/Manager.java`
- `/app/src/main/java/io/github/gohoski/orca/auth/AuthManager.java`
- `/app/src/main/java/io/github/gohoski/orca/config/Config.java`
- `/app/src/main/java/io/github/gohoski/orca/config/ConfigManager.java`
- `/app/src/main/java/io/github/gohoski/orca/api/RegionalMetadata.java` and ORCA-authored headers in `data/RegionalPreferences.java`, `data/ShortVideoItem.java`, `db/OrcaDatabaseHelper.java`, `db/OrcaDatabaseManager.java`, `discovery/DiscoveryRepository.java`, `discovery/RecommendationRanker.java`, `discovery/ShortsDetector.java`, `region/RegionDetector.java`, `ui/CountryPickerDialog.java`, `util/CountryUtils.java`, `util/LocaleHelper.java`, `ExploreActivity.java`, `ShortsActivity.java`
- `/app/src/main/java/io/github/gohoski/orca/http/HttpClient.java`
- `/app/src/main/java/io/github/gohoski/orca/util/InstancesUpdater.java`
- `/app/src/main/res/values/do_not_translate.xml`
- `/app/src/main/res/values/strings.xml`
- `/app/src/main/res/values-ar/strings.xml`
- `/app/src/main/res/values-es/strings.xml`
- `/app/src/main/res/values-ru/strings.xml`
- `/app/src/main/res/values-zh-rCN/strings.xml`
- `/app/src/main/res/values-zh-rTW/strings.xml`
- `/app/src/test/java/io/github/gohoski/orca/ExampleUnitTest.java`
- `/app/src/test/java/io/github/gohoski/orca/OrcaDatabaseTest.java`
- `/app/src/test/java/io/github/gohoski/orca/RegionalDiscoveryTest.java`
- `/app/src/test/java/io/github/gohoski/orca/ShortsAndRankingTest.java`
- `/NOTICE`, `/README.md`, `/README.ru.md`, `/AGENTS.md`, `/CHANGELOG.md`, `/ORCA_REPORT.md`

---

## Commands Executed & Observed Results

| Command | Result | Details |
|---|---|---|
| `grep -rn '@Test' app/src/test/java/ \| wc -l` | **PASS** | Output: `37` |
| `./gradlew :app:testDebugUnitTest :app:assembleDebug --no-daemon --console=plain` | **PASS** | `BUILD SUCCESSFUL`; 37/37 unit/Robolectric tests passed (`ExampleUnitTest` 10, `InstancesVerifierTest` 8, `OrcaDatabaseTest` 6, `RegionalDiscoveryTest` 2, `ShortsAndRankingTest` 4, `ManagerFailoverTest` 4, `ConfigMigrationTest` 3; `0 skipped, 0 failures, 0 errors`) and `app-debug.apk` built cleanly |
| `docs/MANUAL_QA.md` (Real device / Android Emulator API 24–36+) | **NOT RUN** | No Android Emulator or ADB daemon available in container |
| Signed Release APK build (`assembleRelease` / `apksigner`) | **NOT RUN** | Requires offline owner release keystore / GitHub Secrets |
| Live `instances.json` + `.sig` download on device | **NOT RUN** | Requires owner to generate offline ECDSA P-256 keys (`tools/sign_instances.sh`) and push signed `instances.json` + `.sig` |

---

## Owner Action Items Remaining

1. **Generate offline ECDSA P-256 keys & sign `instances.json`**: Run `./tools/sign_instances.sh genkey`, paste the generated public key SPKI Base64 into `InstancesVerifier.DEFAULT_PUBLIC_KEY_BASE64`, then run `./tools/sign_instances.sh sign instances.json <private_key.pem> instances.json.sig` (never commit the `.pem` private key).
2. **Confirm `DECISION` items**:
   - Confirm keeping `cleartextTrafficPermitted="true"` for HTTP community instances (with `LoginActivity` warning + HTTPS-only signed updater).
   - Confirm keeping `applicationId "com.malekhassan.orca"` and updating `README.ru.md` to match ORCA.
3. **Run manual device QA**: Execute [`docs/MANUAL_QA.md`](docs/MANUAL_QA.md) across target Android API levels before publishing a release.
4. **Review legal / ToS risk**: Evaluate YouTube Terms of Service compliance before distributing APKs publicly or on app stores.
