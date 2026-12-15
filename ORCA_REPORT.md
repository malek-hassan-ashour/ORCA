# ORCA v1.0.0 — Engineering, Migration & Verification Report

**Project**: ORCA  
**Developer**: Malek Hassan Ashour  
**Copyright**: Copyright © 2026 Malek Hassan Ashour. All Rights Reserved.  
**License**: GNU General Public License v3.0 (`GPL-3.0-only`)  
**Application ID / Namespace**: `io.github.gohoski.orca`  
**Version**: `v1.0.0` (`versionCode = 1`)  
**Target Android**: Android 7.0 – Android 17 (`minSdk = 24`, `compileSdk = 36`, `targetSdk = 36`)

> **Note on Android 17 (API 37)**: The build environment currently ships Android SDK Platform `36` (`android-36`, `android-36.1`) and Build Tools `36.0.0`. API 37 is not installed in the container or GA SDK distribution yet; therefore `compileSdk` and `targetSdk` are pinned to the highest installed stable SDK (`36`). Once API 37 is released and installed, updating `compileSdk` and `targetSdk` to `37` in `app/build.gradle` requires no structural rewrite.

---

## 1. Pre-Change Audit (Upstream `notPipe`)

| Area | Original State (`notPipe`) | Risk / Limitation | ORCA Remediation |
|---|---|---|---|
| Build System | Gradle 3.3, AGP 2.3.2, `AndResGuard`, `jcenter` mirror | Incompatible with JDK 17/21 and modern Android SDKs | Upgraded to Gradle 9.3.1, AGP 9.1.1, JDK 21, `google()` + `mavenCentral()` |
| SDK & Manifest | `minSdk 1`, `targetSdk 25`, `compileSdk 29`, missing `android:exported`, legacy `STORAGE` permission | Fails install on Android 12+ (`exported`) and Play/Android 14+ target requirements | `minSdk 24`, `targetSdk 36`, `compileSdk 36`, explicit `android:exported`, `WRITE_EXTERNAL_STORAGE` capped at `maxSdkVersion="28"` |
| Security / TLS | `SSLDisabler` disabled all SSL certificate & hostname verification | Severe MITM vulnerability; rejected on modern Android security reviews | Deleted `SSLDisabler`; added `network_security_config.xml` trusting system CAs while permitting cleartext HTTP for community instances |
| Storage & Sharing | Direct `/sdcard/notPipe` paths & `file://` URIs | Triggers `FileUriExposedException` on Android 7+ and EACCES on Android 10+ Scoped Storage | App-specific cache/downloads dirs, `MediaStore.Downloads` on API 29+, runtime permission request on API 24–28, `content://io.github.gohoski.orca.videos/` URIs |
| Visual Design & Settings | Android 1.5–4.0 Holo XML chrome, single compressed scrolling settings layout | Outdated UX, crowded settings hierarchy, no Arabic RTL layout | Monochrome luxury dark cinematic UI (`#0A0A0A` / `#151515` / `#202020` / `#FFFFFF`), 7-category Settings Hub (`SettingsActivity`), vector icons, full `values-ar` RTL support |
| Launcher Icon | Legacy single `main_icon.png` | No adaptive icon or Android 13+ monochrome layer | Adaptive icon (`ic_launcher_orca_fg.png` centered over `#FCFCF7` → `#ECEFE5` radial gradient), deep forest-black Orca (`#101B15`), Android 13+ monochrome layer (`ic_launcher_monochrome_fg.png`), 5 legacy densities + updated `main_icon.png` / `ic_actionbar.png` / `img/logo.png` |
| CI / Release | Debug-only workflow targeting JDK 8 & SDK 25 | No tests, no signed release build, no signature verification | Modern JDK 21 / SDK 36 workflow with JUnit tests, secret-backed Release signing, `apksigner` SHA-256 verification, and `v*` GitHub Releases |

---

## 2. Preserved Features & Engine Inventory

| Feature | Implementation Class(es) | Status |
|---|---|---|
| Multi-API Random Instance Failover | `api.Manager`, `Invidious`, `Yt2009`, `Piped`, `TypeType`, `YtApiLegacy` | Preserved & intact |
| Remote Instance Auto-Updater | `util.InstancesUpdater`, `config.Config` (`notPipe.json` URL preserved) | Preserved & intact |
| Search & Autocomplete Suggestions | `MainActivity`, `ui.AutoCompleteAdapter`, `util.SearchKeyboard` | Preserved + Explore category chips added |
| Popular & Recommendations Feed | `MainActivity.PopularTask`, `ui.VideoAdapter` | Preserved + Featured Hero Card added |
| Video Playback (360p–1080p, Internal/External, Conversion) | `VideoActivity`, `VideoCache`, `VideoContentProvider`, `ui.AspectRatioVideoView` | Preserved + Dark Player Top Bar & Action Tiles |
| Related Videos ("Up Next") & Comments | `VideoActivity`, `ui.CommentAdapter` | Preserved & restyled |
| Video Downloader | `VideoActivity.UserDownloadTask`, `VideoStorage` | Preserved + Modernized for Scoped Storage (`MediaStore.Downloads`) & Library Downloads viewer |
| Channels (For You & Videos + Sorting) | `ChannelActivity` | Preserved & restyled |
| yt2009 Login, Subscriptions, History, Likes/Dislikes | `LoginActivity`, `auth.AuthManager`, `auth.SubscriptionCache`, `MainActivity`, `VideoActivity` | Preserved & restyled |
| Settings & Cache Management | `SettingsActivity`, `config.ConfigManager`, `ui.InstanceSection` | Reorganized into 7-category Hub & sub-pages; all preference keys preserved |

---

## 3. Dependencies & Licenses Compatibility Audit

| Component | Source / Coordinate | License | GPL-3.0 Compatibility & Attribution |
|---|---|---|---|
| **ORCA Original Contributions** | `io.github.gohoski.orca` additions, UI, RTL, `LocaleHelper`, `VideoStorage`, `SettingsActivity` | **GNU GPL v3.0** (`GPL-3.0-only`) | Primary distribution license (`LICENSE`), `Copyright © 2026 Malek Hassan Ashour. All Rights Reserved.` |
| **Android Framework SDK** | Platform API 36 | Apache 2.0 (platform system library) | System library exception under GPL-3.0; zero bloated runtime dependencies |
| **notPipe Upstream Base** | Upstream codebase | **WTFPL v2** | **Compatible** with GPL-3.0; original license preserved verbatim in `LICENSE-NOTPIPE` and attributed in `NOTICE` & About screen |
| **NNJSON (`cc.nnproject.json`)** | Bundled source | **MIT License** | **Compatible** with GPL-3.0; unmodified; notice preserved in `LICENSE-NNJSON`, `NOTICE`, and About dialog |
| **JUnit 4** | `junit:junit:4.13.2` (`testImplementation`) | **EPL 1.0** | Local JVM unit tests only (`testImplementation`); NOT compiled or distributed in the Android APK, avoiding any binary distribution conflict |

**Audit Conclusion**: Zero license incompatibilities exist for distributing the ORCA Android application under `GPL-3.0-only` while preserving `LICENSE-NOTPIPE` (WTFPL v2) and `LICENSE-NNJSON` (MIT).

---

## 4. Residual `notPipe` Reference Audit

Every remaining occurrence of `notPipe` in the repository was audited and verified to be intentional:
1. **`http://144.31.189.129/notPipe.json`** (`Config.java`, `ConfigManager.java`, `do_not_translate.xml`, `ExampleUnitTest.java`): Preserved intentionally as the live remote server endpoint for automatic community instance updates.
2. **Upstream Attribution & Licenses** (`LICENSE-NOTPIPE`, `NOTICE`, `README.md`, `CHANGELOG.md`, `ORCA_REPORT.md`, `OrcaApp.java` / `VideoStorage.java` / `SettingsActivity.java` headers, `strings.xml` `about_` and `about_notices_body`): Preserved intentionally to honor upstream open-source attribution.
3. **Legacy Documentation / Upstream Files** (`AGENTS.md`, `README.ru.md`, `img/*`): Retained untouched from original repository unless modified by project owner.

Zero package names, Application IDs, SharedPreferences keys, `ContentProvider` authorities, `User-Agent` headers, or user-facing brand titles reference `notPipe`.

---

## 5. Test & Compatibility Matrix

> **Honesty Commitment**: Only checks actually executed in this build environment are marked `PASS`. No Android Emulator, physical device, ADB daemon, or live GitHub Secrets exist in this build container; therefore all runtime device tests and GitHub Release publication steps are explicitly recorded as `NOT TESTED`.

| Check / Scenario | Environment | Status | Evidence / Notes |
|---|---|---|---|
| Gradle 9.3.1 + AGP 9.1.1 + SDK 36 Debug APK Build | Linux container, JDK 21 | **PASS** | `compile_applet` (`assembleDebug`) succeeded cleanly with 0 errors |
| JVM Unit Tests (`io.github.gohoski.orca.ExampleUnitTest`) | Linux container, JDK 21 | **PASS** | `./gradlew :app:testDebugUnitTest --no-daemon` passed all 9 unit tests (identity, URL preservation, `VideoStorage`, `Utils`, `NNJSON`, `Config`) |
| Adaptive Icon + Monochrome + 5 Legacy Mipmap Densities | Resource compilation & ImageMagick generation | **PASS** | `mergeDebugResources` & `processDebugResources` linked all drawables and `mipmap-*` assets cleanly |
| Android 7.0–9.0 Runtime Permissions & Playback | Physical device / Emulator (API 24–28) | **NOT TESTED** | No Android Emulator or ADB available in build container |
| Android 10–16 Scoped Storage & `MediaStore.Downloads` | Physical device / Emulator (API 29–36) | **NOT TESTED** | No Android Emulator or ADB available in build container |
| Android 17 (API 37) Compatibility | Physical device / Emulator (API 37) | **NOT APPLICABLE** | Android SDK API 37 is not installed/released in this build environment (`targetSdk = 36`) |
| Dark UI Visual & Arabic RTL Verification on Device | Physical device / Emulator | **NOT TESTED** | Verified via XML compilation & resource linking; on-device visual QA requires streaming emulator or hardware device |
| GitHub Actions Signed Release APK & GitHub Release | GitHub Actions Runner with Repository Secrets | **NOT TESTED** | Workflow updated & validated syntactically; execution requires user's GitHub Secrets (`ORCA_KEYSTORE_BASE64`, `ORCA_STORE_PASSWORD`, `ORCA_KEY_ALIAS`, `ORCA_KEY_PASSWORD`) |
