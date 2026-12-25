<div align="center">

<img src="public/assets/aistudio/ic_launcher_round_c1bef4d7.png" width="128" height="128" alt="ORCA App Icon" />

# ORCA

**Monochrome Dark Cinematic Android Video Client (based on notPipe)**

[![Platform](https://img.shields.io/badge/Platform-Android%207.0%E2%80%9316+-0A0A0A?style=for-the-badge&logo=android&logoColor=white)](app/build.gradle)
[![API](https://img.shields.io/badge/API-24%E2%80%9336%20(Target%20Android%2016)-151515?style=for-the-badge)](app/build.gradle)
[![Gradle](https://img.shields.io/badge/Gradle-9.3.1%20%7C%20AGP%209.1.1-202020?style=for-the-badge&logo=gradle&logoColor=white)](build.gradle)
[![Java](https://img.shields.io/badge/Java-17%20(JDK%2021)-202020?style=for-the-badge)](app/build.gradle)
[![Localization](https://img.shields.io/badge/Languages-EN%20%7C%20%D8%A7%D9%84%D8%B9%D8%B1%D8%A8%D9%8A%D8%A9%20RTL-101B15?style=for-the-badge)](app/src/main/res/values-ar/strings.xml)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-FFFFFF?style=for-the-badge&labelColor=0A0A0A)](LICENSE)
[![Version](https://img.shields.io/badge/Version-v1.2.0-FFFFFF?style=for-the-badge&labelColor=0A0A0A)](CHANGELOG.md)

[Overview](#overview) • [Capabilities](#core-capabilities) • [Settings Architecture](#settings-architecture) • [Architecture](#system-architecture) • [Arabic & RTL](#localization--arabic-rtl-support) • [Security](#security--storage) • [Known Limitations](#known-limitations) • [Build & CI](#build--development) • [Licensing](#ownership--licensing)

</div>

---

[English](README.md) / [Русский](README.ru.md)

---

## Overview

**ORCA** (`applicationId: com.malekhassan.orca`, `namespace: io.github.gohoski.orca`, `v1.2.0` / `versionCode 5`) is a distraction-free, monochrome dark cinematic Android video client based on [**notPipe**](LICENSE-NOTPIPE) (WTFPL v2), with ORCA modifications licensed under [**GNU GPL v3.0**](LICENSE) (`GPL-3.0-only`).

Targeting **Android 7.0 (`minSdk 24`) through `compileSdk / targetSdk 36`**, ORCA queries multiple community YouTube frontends (**Invidious**, **yt2009**, **Piped**, **TypeType**, and **YtAPILegacy**) with randomized instance failover, **ORCA Regional Discovery**, **ORCA Shorts**, **Arabic & Right-to-Left (RTL)** support, Scoped Storage compliance, and signed HTTPS remote instance-list updates.

---

## Core Capabilities

| Pillar | Capabilities |
|---|---|
| **Multi-Backend Failover Engine** | Randomized instance selection, quality-pool routing (`360p` vs `480p+`), and dead-instance pruning across **Invidious**, **yt2009**, **Piped**, **TypeType**, and **YtAPILegacy** (`Manager`), paired with signed HTTPS instance list synchronization (`InstancesUpdater` + `InstancesVerifier`) and a bundled local fallback (`res/raw/default_instances.json`). |
| **ORCA Regional Discovery** | Automatic country detection on first launch via HTTPS IP geolocation (`RegionDetector`, zero GPS permission), manual ISO 3166-1 Alpha-2 selector (`CountryPickerDialog`), category exploration chips, blended local/regional/global feed (`DiscoveryRepository`), and deterministic SQLite behavioral ranking (`RecommendationRanker`). |
| **ORCA Shorts** | Dedicated vertical portrait Shorts pager (`ShortsActivity`), strict candidate classification (`ShortsDetector`: explicit Shorts flags, `/shorts/` URLs, or targeted Shorts queries capped at `<= 180s`), autoplay, preloading, and Data Saver controls. |
| **Monochrome Cinema Design** | Obsidian canvas (`#0A0A0A`), layered dark surfaces (`#151515` / `#202020`), crisp `#FFFFFF` primary calls-to-action, Featured Hero card, floating pill bottom navigation, and distraction-free fullscreen playback. |
| **Categorized Settings** | 7-category Settings Hub (**General**, **Playback**, **Downloads**, **Network & Services**, **Privacy & Security**, **Storage**, **About ORCA**) with dedicated detail sub-screens and instant persistence. |
| **Playback & Scoped Storage** | Adaptive `360p`–`1080p` playback, speeds `0.25x`–`3.0x`, SQLite position resume, background audio service (`MediaSession`, `AudioFocus`, becoming-noisy), PiP (API 26+), offline playback, external player handoff, and `VideoContentProvider` (`content://com.malekhassan.orca.videos/...`) safe sharing. |
| **Background Downloads Manager** | Foreground `dataSync` download engine (`DownloadService`) with SQLite queue, HTTP `Range` resume via `.part` files, `StatFs` free-space checks, `MediaStore.Downloads` export (`Downloads/ORCA`) on API 29+, and dedicated `DownloadsActivity` (**In Progress**, **Waiting / Failed**, **Completed**). |
| **Accounts, Local Subscriptions & SQLite** | Offline no-login local channel subscriptions (`local_subscriptions`), optional `yt2009` / `YtFixer` login (`LoginActivity`) with explicit warning before `http://` authentication, and local SQLite (`OrcaDatabaseHelper` v3) watch history, resume positions, downloads queue, and TTL-pruned video cache. |
| **Arabic & RTL Support** | Full `values-ar` translation with 6-form Arabic pluralization, in-app **Language** selector (*System default / English / العربية*), Android 13+ `locales_config.xml`, window RTL mirroring (`LocaleHelper`), and auto-mirrored navigation vectors. |

---

## Settings Architecture

`SettingsActivity` organizes configuration into a Hub with seven detail screens:

1. **General** — In-app Language (`System default`, `English`, `العربية`), regional country picker, appearance info, fullscreen landscape orientation lock, and Shorts preferences.
2. **Playback** — Internal / External player toggle, stream playback mode, asynchronous URI preparation, preferred quality (`360p`–`1080p`), and optional legacy video conversion & codec selection.
3. **Downloads** — Download folder path setting, Scoped Storage saving summary, and Library Downloads access.
4. **Network & Services** — Signed HTTPS instance auto-update toggle/URL/schedule, manual update trigger, and editable backend registries (**Invidious**, **yt2009**, **Piped**, **TypeType**, **YtAPILegacy**).
5. **Privacy & Security** — Honest disclosure of Android system CA TLS for HTTPS vs. cleartext HTTP community instances, `allowBackup="false"` notice, active account indicator, and `VideoContentProvider` isolation summary.
6. **Storage** — Video Cache & App Downloads size readouts, 24-hour auto-cleanup toggle, and manual cache clearing.
7. **About ORCA** — Application identity (`ORCA`, `v1.2.0`, `com.malekhassan.orca`), attribution (`Malek Hassan Ashour`), license (`GPL-3.0-only`), and open-source notices dialog.

---

## System Architecture

ORCA uses the Android Framework SDK, local SQLite (`SQLiteOpenHelper`), and the bundled unmodified MIT-licensed `NNJSON` parser (zero third-party runtime libraries):

```text
io.github.gohoski.orca (applicationId: com.malekhassan.orca)
├── OrcaApp                      # Application bootstrap, locale wrapping, ConfigManager, AuthManager, DB, Manager
├── MainActivity                 # Home/Explore feed, Regional Discovery, Search, Subscriptions, Library
├── VideoActivity                # Adaptive player, quality/stream failover, ratings, comments, downloader
├── ShortsActivity               # Vertical portrait Shorts pager & player
├── ChannelActivity              # Channel banner, metadata, "For You" & sortable "Videos" tabs
├── SettingsActivity             # 7-category Settings Hub & detail sub-screens
├── LoginActivity                # Instance authentication with explicit http:// cleartext warning
├── VideoStorage & VideoCache    # Scoped Storage, MediaStore.Downloads, disk cache lifecycle
├── VideoContentProvider         # Isolated content:// URI sharing (com.malekhassan.orca.videos)
│
├── api/                         # Manager failover + Invidious, Yt2009, Piped, TypeType, YtApiLegacy, YtFixer
├── auth/                        # AuthManager (orca_auth), SubscriptionCache (orca_subs)
├── config/                      # Config, ConfigManager (orca_config, legacy HTTP->HTTPS updater migration)
├── data/                        # Video, VideoInfo, ShortVideoItem, Comment, Account, RegionalPreferences
├── db/                          # OrcaDatabaseHelper, OrcaDatabaseManager (SQLite schema v2)
├── discovery/                   # DiscoveryRepository, RecommendationRanker, ShortsDetector
├── http/                        # HttpClient, HttpRequest, typed exceptions
├── region/                      # RegionDetector (HTTPS IP geolocation, manual ISO2 override)
├── ui/                          # VideoAdapter, CommentAdapter, AutoCompleteAdapter, CountryPickerDialog, views
└── util/                        # InstancesVerifier (ECDSA P-256), InstancesUpdater, LocaleHelper, ImageLoader
```

### Technology Stack

| Component | Specification | Purpose |
|---|---|---|
| **Language & Bytecode** | Java 17 (`JDK 21` toolchain) | Android 7–16+ compatibility with small APK size |
| **Build System** | Gradle `9.3.1` / AGP `9.1.1` | Android build toolchain with R8/ProGuard & resource shrinking |
| **Target Matrix** | `minSdk 24` · `compileSdk 36` · `targetSdk 36` | Android 7.0 Nougat through Android 16+ (`targetSdk 36`) |
| **JSON Engine** | `cc.nnproject.json` (NNJSON) | Unmodified MIT-licensed lightweight JSON parser |
| **Testing** | JUnit `4.13.2` + Robolectric `4.16.1` (`testImplementation`) | 44 local JVM/Robolectric unit tests (excluded from APK) |

---

## Localization & Arabic RTL Support

- **In-App Language Switcher**: **Library → Settings → General → Language** (**المكتبة ← الإعدادات ← عام ← لغة التطبيق**) switches between **System default**, **English**, and **العربية**.
- **Android 13+ Per-App Language**: Declared via `res/xml/locales_config.xml`.
- **RTL Layout Mirroring**: `LocaleHelper` applies `Configuration.setLocale`, `Configuration.setLayoutDirection`, and `DecorView.setLayoutDirection(...)`, paired with `values-ar` 6-form plural rules (`zero`..`other`) and `autoMirrored="true"` directional vectors.

Additional resource qualifiers included: `values-es`, `values-ru`, `values-zh-rCN`, and `values-zh-rTW`.

---

## Security & Storage

What **is** protected:
- **HTTPS System CAs**: Trust-all `SSLDisabler` is removed; HTTPS connections verify certificates against Android system CAs via `res/xml/network_security_config.xml`.
- **Signed Remote Instance Updates**: `InstancesUpdater` requires an `https://` updater URL (default: `https://raw.githubusercontent.com/malek-hassan-ashour/ORCA/main/instances.json`), verifies a detached ECDSA P-256 (`SHA256withECDSA`) `.sig` file over exact response bytes (`InstancesVerifier`) **before** JSON parsing, rejects older `version`/`timestamp` payloads (rollback protection), validates every URL atomically, and falls back to `res/raw/default_instances.json`.
- **Account Backup Exclusion**: `android:allowBackup="false"` in `AndroidManifest.xml` prevents cloud/ADB backup extraction of `orca_auth` tokens and `orca_subs`.
- **Cleartext Login Warning**: `LoginActivity` prompts the user explicitly before sending authentication traffic over `http://`.
- **Scoped Storage & Provider Isolation**: `WRITE_EXTERNAL_STORAGE` is capped at `maxSdkVersion="28"`; API 29+ saves via `MediaStore.Downloads` into `Downloads/ORCA`. `VideoContentProvider` (`com.malekhassan.orca.videos`) is `exported="false"` with path traversal validation.

See [`docs/INSTANCE_SIGNING.md`](docs/INSTANCE_SIGNING.md) and [`tools/sign_instances.sh`](tools/sign_instances.sh) for generating an offline ECDSA P-256 keypair and signing `instances.json`.

---

## Known Limitations

- **Cleartext HTTP Remains Permitted Globally**: `network_security_config.xml` keeps `cleartextTrafficPermitted="true"` because several legacy/community backends (`yt2009`, `YtAPILegacy`) run over plain `http://`. Traffic to `http://` instances is **not** encrypted in transit.
- **Owner Must Provision Signing Keys**: The app ships with a placeholder ECDSA P-256 public key in `InstancesVerifier.DEFAULT_PUBLIC_KEY_BASE64` (no private key is committed). Until the repository owner replaces that constant with their offline public key and publishes signed `instances.json` + `instances.json.sig`, remote updates will fail verification and fall back safely to `res/raw/default_instances.json`.
- **Third-Party Instance Availability & YouTube ToS**: Public community instances can go offline, throttle requests, or block traffic; distributing a third-party YouTube client also carries platform Terms of Service risk that the project owner must evaluate before Play Store or public release.
- **No On-Device Testing in Build Container**: Automated verification consists solely of Gradle compilation and 37 JVM/Robolectric unit tests. Video playback, MediaStore downloads, RTL layout visuals, and live backend requests have **not** been executed on a real device/emulator here — see [`docs/MANUAL_QA.md`](docs/MANUAL_QA.md).

---

## Build & Development

### Prerequisites

- **JDK 21** (Eclipse Temurin recommended)
- **Android SDK Platform 36** & **Build Tools `36.0.0`** (`ANDROID_SDK_ROOT` configured; no `local.properties` required)
- **Gradle 9.3.1** (via `./gradlew`)

### Local Verification Commands

```bash
# Run all 37 JVM and Robolectric unit tests across 7 test suites
./gradlew :app:testDebugUnitTest --no-daemon

# Build Debug APK (app/build/outputs/apk/debug/app-debug.apk)
./gradlew :app:assembleDebug --no-daemon
```

---

## CI/CD & Release Signing

[`.github/workflows/build.yml`](.github/workflows/build.yml) runs `testDebugUnitTest` and `assembleDebug` on pushes and pull requests, and builds signed Release APKs on `v*` tags or manual `workflow_dispatch` (`build_release=true`) when repository signing secrets (`ORCA_KEYSTORE_BASE64`, `ORCA_STORE_PASSWORD`, `ORCA_KEY_ALIAS`, `ORCA_KEY_PASSWORD`, optional `ORCA_CERT_SHA256`) are configured. Release builds never fall back to a debug keystore; `apksigner` checks certificate digests before release artifact upload.

---

## Engineering & QA Documentation

- [`ORCA_REPORT.md`](ORCA_REPORT.md) — Engineering, migration & verification matrix
- [`CHANGELOG.md`](CHANGELOG.md) — Release history (`1.0.0`, `1.0.1`, `1.1.0`)
- [`FIXES_REPORT.md`](FIXES_REPORT.md) — Status report for Findings F1–F10
- [`docs/INSTANCE_SIGNING.md`](docs/INSTANCE_SIGNING.md) — ECDSA P-256 signing workflow for `instances.json`
- [`docs/MANUAL_QA.md`](docs/MANUAL_QA.md) — Device QA checklist (API 24–36+, Arabic RTL, playback, downloads)

---

## Landing page, discovery & SEO

The project ships a static landing page from this repository's `docs/` folder, published with GitHub Pages from `main`:

- Landing page: <https://malek-hassan-ashour.github.io/ORCA/>
- Sitemap: <https://malek-hassan-ashour.github.io/ORCA/sitemap.xml>
- `robots.txt`: <https://malek-hassan-ashour.github.io/ORCA/robots.txt>

`docs/index.html` is the only page to edit. It carries a canonical URL, Open Graph and Twitter card tags, and schema.org `SoftwareApplication` structured data, and its download button resolves to the newest release APK through the GitHub API (falling back to the releases page). `docs/og.png` is the 1200x630 social preview.

Search terms the page and the repository description target: *Android YouTube client*, *ad-free YouTube*, *YouTube without ads*, *no recommendation feed*, *Invidious client*, *Piped client*, *YouTube frontend*, *background playback*, *offline video downloads*, *Arabic RTL app*, plus the Arabic terms *تطبيق يوتيوب للأندرويد*, *يوتيوب بدون إعلانات*, *يوتيوب بدون توصيات*, *تطبيق يوتيوب عربي*. The repository topics mirror the same set.

A Google Search Console verification file, when the property is set up, goes in `docs/` under the exact name Search Console provides.

---

## Ownership & Licensing

```text
Application: ORCA
Developer: Malek Hassan Ashour
Version: v1.2.0 (versionCode 5)
Application ID: com.malekhassan.orca
License: GNU General Public License v3.0 (GPL-3.0-only)
Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
```

| Component | Scope | License | Compatibility | Source / File |
|---|---|---|---|---|
| **ORCA Modifications** | Additions, UI, RTL, Regional Discovery, Shorts, SQLite & instance verifier | **GNU GPL v3.0** (`GPL-3.0-only`) | Primary project license | [`LICENSE`](LICENSE) |
| **notPipe** | Adapted upstream multi-API architecture & core playback/network base (`Gleb`, `Qwen`, `opencode`) | **WTFPL v2** | Compatible with GPL-3.0 | [`LICENSE-NOTPIPE`](LICENSE-NOTPIPE) |
| **NNJSON** (`cc.nnproject.json.*`) | Unmodified bundled JSON parser (`Arman Jussupgaliyev`, Nokia `BufferedReader`) | **MIT License** | Compatible with GPL-3.0 | [`LICENSE-NNJSON`](LICENSE-NNJSON) |
| **JUnit 4** (`junit:junit:4.13.2`) | Local JVM unit test runner (`testImplementation`) | **EPL-1.0** | Excluded from APK | `app/build.gradle` |
| **Robolectric** (`org.robolectric:robolectric:4.16.1`) | Local Android framework test runner (`testImplementation`) | **MIT License** | Excluded from APK | `app/build.gradle` |

See [`NOTICE`](NOTICE) for combined copyright statements and per-file attribution notes.