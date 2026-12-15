<div align="center">

<img src="public/assets/aistudio/ic_launcher_round_c1bef4d7.png" width="128" height="128" alt="ORCA App Icon" />

# ORCA

**Independent Monochrome Dark Cinematic Video Client for Android**

[![Platform](https://img.shields.io/badge/Platform-Android%207.0%E2%80%9317-0A0A0A?style=for-the-badge&logo=android&logoColor=white)](app/build.gradle)
[![API](https://img.shields.io/badge/API-24%E2%80%9336%20(Target%20Android%2017)-151515?style=for-the-badge)](app/build.gradle)
[![Gradle](https://img.shields.io/badge/Gradle-9.3.1%20%7C%20AGP%209.1.1-202020?style=for-the-badge&logo=gradle&logoColor=white)](build.gradle)
[![Java](https://img.shields.io/badge/Java-17%20(JDK%2021)-202020?style=for-the-badge)](app/build.gradle)
[![Localization](https://img.shields.io/badge/Languages-EN%20%7C%20%D8%A7%D9%84%D8%B9%D8%B1%D8%A8%D9%8A%D8%A9%20RTL-101B15?style=for-the-badge)](app/src/main/res/values-ar/strings.xml)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-FFFFFF?style=for-the-badge&labelColor=0A0A0A)](LICENSE)
[![Version](https://img.shields.io/badge/Version-v1.0.0-FFFFFF?style=for-the-badge&labelColor=0A0A0A)](CHANGELOG.md)

[Overview](#executive-overview) • [Capabilities](#core-capabilities) • [Settings Architecture](#settings-architecture) • [Architecture](#system-architecture) • [Arabic & RTL](#localization--arabic-rtl-support) • [Security](#security--storage-compliance) • [Build & CI](#build--development) • [Licensing](#ownership--licensing)

</div>

---

## Executive Overview

**ORCA** (`io.github.gohoski.orca`) is an independent, distraction-free, monochrome dark cinematic video client engineered for **Android 7.0 through Android 17** (`minSdk 24`, `compileSdk 36`, `targetSdk 36`).

Built on a resilient multi-backend instance engine—supporting **Invidious**, **yt2009**, **Piped**, **TypeType**, and **YtAPILegacy** with automated failover—ORCA pairs a zero-bloat Android Framework SDK architecture with modern Scoped Storage compliance, system-verified TLS networking, full **Arabic & Right-to-Left (RTL)** localization, a structured 7-category Settings suite, and a refined obsidian dark cinema interface.

---

## Core Capabilities

| Pillar | Capabilities |
|---|---|
| **Multi-Backend Failover Engine** | Randomized instance selection and automatic failover across **Invidious**, **yt2009**, **Piped**, **TypeType**, and **YtAPILegacy**, backed by scheduled remote instance list synchronization (`InstancesUpdater`). |
| **Monochrome Cinema Design** | High-contrast obsidian canvas (`#0A0A0A`), layered dark surfaces (`#151515` / `#202020`), crisp `#FFFFFF` primary calls-to-action, Featured Hero showcase, Explore category chips, floating pill bottom navigation, and distraction-free fullscreen playback. |
| **Categorized Settings Experience** | Clean 7-category Settings Hub (**General**, **Playback**, **Downloads**, **Network & Services**, **Privacy & Security**, **Storage**, **About ORCA**) with dedicated detail pages, instant persistence, and RTL parity. |
| **Playback & Format Flexibility** | Adaptive `360p`–`1080p` quality selection, internal `VideoView` or external player handoff, optional legacy transcoding/conversion on compatible backends, and asynchronous player initialization controls. |
| **Scoped Storage & Offline Library** | Android 10+ `MediaStore.Downloads` publishing (`Downloads/ORCA`), app-specific cache management with optional 24-hour auto-cleanup, `VideoContentProvider` (`content://io.github.gohoski.orca.videos/...`) safe sharing, and an integrated Library Downloads browser. |
| **Account, Channels & History** | `yt2009` device-code authentication (`LoginActivity`), subscriptions feed & horizontal channel strip, watch history strip, video ratings (like/dislike), channel tabs (*For You* / *Videos* with sorting), and search autocomplete. |
| **Full Arabic & RTL Experience** | Complete `values-ar` translation with 6-form Arabic pluralization, in-app **Language** selector (*System Default / English / العربية*), Android 13+ `localeConfig`, explicit window RTL direction mirroring, and auto-mirrored navigation vectors. |

---

## Settings Architecture

ORCA organizes all configuration into a clean monochrome Hub with seven focused sub-screens in `SettingsActivity`:

1. **General** — In-app Language (`System default`, `English`, `العربية`), Monochrome Dark Cinema appearance info, fullscreen landscape orientation lock, and Shorts length/feed filtering.
2. **Playback** — Player mode (Internal / External), direct stream playback toggle, asynchronous URI preparation, preferred video quality (`360p`–`1080p`), and optional legacy video conversion & codec selection.
3. **Downloads** — Configurable download folder path, Scoped Storage saving behavior summary, and direct access to saved offline videos.
4. **Network & Services** — Remote instance auto-update toggle/URL/schedule, on-demand update trigger, and editable backend instance registries (**Invidious**, **yt2009**, **Piped**, **TypeType**, **YtAPILegacy**).
5. **Privacy & Security** — System CA TLS status, active `yt2009` account session indicator with login/logout action, and permission/`VideoContentProvider` isolation summary.
6. **Storage** — Real-time Video Cache and App Downloads storage usage readouts, 24-hour automatic cache cleanup toggle, and manual cache clearing with confirmation.
7. **About ORCA** — Application identity (`ORCA`, `v1.0.0`), developer attribution (`Malek Hassan Ashour`), license (`GNU GPL v3.0`), target Android range (`Android 7.0 – Android 17`), copyright notice, and full open-source attributions viewer.

---

## System Architecture

ORCA uses a lightweight, zero-third-party-runtime-dependency architecture layered directly over the Android Framework SDK and the bundled MIT-licensed `NNJSON` parser:

```text
io.github.gohoski.orca
├── OrcaApp                      # Application bootstrap, locale context wrapping, global managers
├── MainActivity                 # Home/Explore hero & chips, Subscriptions strip, Library & Downloads
├── VideoActivity                # Adaptive player, quality/stream failover, ratings, comments, downloader
├── ChannelActivity              # Channel banner, metadata, "For You" & sortable "Videos" tabs
├── SettingsActivity             # 7-category Settings Hub & detail sub-screens (EN/AR, Storage, About)
├── LoginActivity                # Device-code authentication workflow (yt2009)
├── VideoStorage & VideoCache    # Scoped Storage, MediaStore.Downloads, disk cache lifecycle
├── VideoContentProvider         # Isolated content:// URI sharing (exported=false, path-validated)
│
├── api/                         # Capability interfaces (Metadata, VideoStream, ChannelApi, Auth)
│   ├── Manager                  # Randomized multi-backend router & instance registry
│   └── Invidious | Yt2009 | Piped | TypeType | YtApiLegacy | YtFixer
├── auth/                        # AuthManager, SubscriptionCache
├── config/                      # Config, ConfigManager (SharedPreferences "orca_config")
├── data/                        # Account, AuthPrompt, Channel, ChannelInfo, Comment, Video, VideoInfo
├── http/                        # HttpClient, HttpRequest, ConnectionInputStream, typed exceptions
├── ui/                          # VideoAdapter, CommentAdapter, AutoCompleteAdapter, InstanceSection, custom views
└── util/                        # LocaleHelper, ImageLoader, InstancesUpdater, ChannelIconResolver, LegacyTask
```

### Technology Stack

| Component | Specification | Purpose |
|---|---|---|
| **Language & Bytecode** | Java 17 (`JDK 21` toolchain) | Broad compatibility with minimal APK footprint |
| **Build System** | Gradle `9.3.1` / AGP `9.1.1` | Modern Android build toolchain with resource shrinking & R8/ProGuard |
| **Target Matrix** | `minSdk 24` · `compileSdk 36` · `targetSdk 36` | Android 7.0 Nougat through Android 17 compatibility |
| **JSON Engine** | `cc.nnproject.json` (NNJSON) | Allocation-conscious streaming/object JSON parsing (MIT) |
| **Testing** | JUnit `4.13.2` (`testImplementation`) | Fast local JVM unit tests (excluded from release APK) |

---

## Localization & Arabic RTL Support

ORCA provides first-class **Arabic (`ar`)** and **English (`en`)** support across phones and tablets:

- **In-App Language Switcher**: Navigate to **Library → Settings → General → Language** (**المكتبة ← الإعدادات ← عام ← لغة التطبيق**) to switch instantaneously between **System default**, **English**, and **العربية**, without needing to change the device OS language.
- **Android 13+ System Per-App Language**: Declared via `res/xml/locales_config.xml` (`android:localeConfig="@xml/locales_config"`), enabling native language selection in Android system settings on API 33+.
- **Full RTL Mirroring**: `LocaleHelper` applies `Configuration.setLocale`, `Configuration.setLayoutDirection`, and `DecorView.setLayoutDirection(View.LAYOUT_DIRECTION_RTL)` across all activities, paired with `start`/`end` layout constraints and `android:autoMirrored="true"` directional vector icons.
- **Complete Arabic Grammar**: `res/values-ar/strings.xml` implements all six Arabic plural quantity rules (`zero`, `one`, `two`, `few`, `many`, `other`) for relative timestamps, localized file sizes (`ك.ب` / `م.ب`), and localized UI copy.

Additional community resource qualifiers included in `app/src/main/res/`: `values-es`, `values-ru`, `values-zh-rCN`, and `values-zh-rTW`.

---

## Security & Storage Compliance

- **System TLS Verification**: Removed legacy trust-all SSL bypasses; all HTTPS traffic uses Android's standard system Certificate Authorities configured via `res/xml/network_security_config.xml` (cleartext HTTP remains permitted only where required by user-configured community instances).
- **Scoped Storage Enforcement**: `WRITE_EXTERNAL_STORAGE` is strictly capped at `maxSdkVersion="28"`. On Android 10+ (API 29+), downloads are written through `MediaStore.Downloads` into `Downloads/ORCA` with zero storage permissions.
- **Hardened Content Sharing**: `VideoContentProvider` (`io.github.gohoski.orca.videos`) is marked `android:exported="false"` with `android:grantUriPermissions="true"` and validates path segments against directory traversal (`..`, `/`, `\`) before serving `content://` URIs.
- **Adaptive Launcher Iconography**: Deep forest-black leaping Orca silhouette (`#101B15`) on a warm ivory radial background (`#FCFCF7` → `#ECEFE5`), Android 13+ monochrome themed layer (`ic_launcher_monochrome.xml`), in-app brand icon (`ic_launcher_orca.png`), and 5 legacy density PNG sets (`mdpi`–`xxxhdpi`).

---

## Build & Development

### Prerequisites

- **JDK 21** (Eclipse Temurin recommended)
- **Android SDK Platform 36** & **Build Tools `36.0.0`** (`ANDROID_SDK_ROOT` configured; no `local.properties` required)
- **Gradle 9.3.1** (provided via `./gradlew`)

### Local Verification Commands

```bash
# Run JVM unit tests (io.github.gohoski.orca.ExampleUnitTest)
./gradlew :app:testDebugUnitTest --no-daemon

# Build Debug APK (output: app/build/outputs/apk/debug/app-debug.apk)
./gradlew :app:assembleDebug --no-daemon
```

---

## Enterprise CI/CD & Release Signing

The GitHub Actions workflow (`.github/workflows/build.yml`) enforces automated quality gates on every push and pull request (`testDebugUnitTest` + `assembleDebug`) and builds cryptographically verified releases on `v*` tags or manual `workflow_dispatch` (`build_release=true`).

> **Security Policy**: Release builds **never** fall back to `debug.keystore` and **never** generate ephemeral signing keys. Provision one offline Release Keystore and store its credentials exclusively in encrypted GitHub Repository Secrets.

### 1. Generate a Release Keystore (Once, Offline)

```bash
keytool -genkeypair -v \
  -keystore orca-release.jks \
  -alias orca_release \
  -keyalg RSA -keysize 4096 -validity 10000
```

> Back up `orca-release.jks` and its credentials in an offline encrypted vault. Never commit `.jks` or `.keystore` artifacts to version control.

### 2. Encode Keystore & Extract SHA-256 Certificate Fingerprint

```bash
base64 -w 0 orca-release.jks > orca-release.jks.b64
keytool -list -v -keystore orca-release.jks -alias orca_release | grep SHA256
```

### 3. Configure GitHub Repository Secrets

Navigate to **Settings → Secrets and variables → Actions → New repository secret**:

| Secret | Required | Purpose |
|---|---|---|
| `ORCA_KEYSTORE_BASE64` | **Yes** | Base64-encoded contents of `orca-release.jks` |
| `ORCA_STORE_PASSWORD` | **Yes** | Keystore store password |
| `ORCA_KEY_ALIAS` | **Yes** | Signing key alias (e.g., `orca_release`) |
| `ORCA_KEY_PASSWORD` | **Yes** | Private key password |
| `ORCA_CERT_SHA256` | **Recommended** | Expected SHA-256 certificate digest verified automatically via `apksigner` |

### 4. Cut & Publish a Signed Release

```bash
git tag v1.0.0
git push origin v1.0.0
```

CI automatically executes unit tests, compiles the minified & resource-shrunk Release APK, validates the APK signature with `apksigner`, generates a `.sha256` checksum, and publishes `ORCA-v1.0.0-release.apk` to GitHub Releases.

---

## Quality Assurance & Engineering Reports

Detailed migration audits, residual identifier verification, and the full compatibility matrix are documented in:

- [`ORCA_REPORT.md`](ORCA_REPORT.md) — Engineering, migration & compatibility verification report
- [`CHANGELOG.md`](CHANGELOG.md) — Release history and architectural changes

---

## Ownership & Licensing

```text
Application: ORCA
Developer: Malek Hassan Ashour
Version: v1.0.0
License: GNU General Public License v3.0 (GPL-3.0)
Copyright © 2026 Malek Hassan Ashour. All Rights Reserved.
```

### Licensing Structure & Compatibility

ORCA is distributed under the **GNU General Public License v3.0 (`GPL-3.0-only`)** while strictly preserving the copyright notices and licenses of upstream and third-party components:

| Component | Scope | License | Compatibility with GPL-3.0 | License File |
|---|---|---|---|---|
| **ORCA** (`io.github.gohoski.orca` additions, UI, localization, storage & configuration updates) | Original ORCA contributions (`Copyright © 2026 Malek Hassan Ashour`) | **GNU GPL v3.0** (`GPL-3.0-only`) | Primary project license | [`LICENSE`](LICENSE) |
| **notPipe** (upstream multi-API architecture & core playback/network base) | Adapted upstream source code (`gohoski` / notPipe contributors) | **WTFPL v2** | **Compatible** (FSF-recognized GPL-compatible permissive license) | [`LICENSE-NOTPIPE`](LICENSE-NOTPIPE) |
| **NNJSON** (`cc.nnproject.json.*`) | Bundled third-party library (`Copyright (c) 2022 Arman Jussupgaliyev`) | **MIT License** | **Compatible** (permissive license compatible with GPL-3.0) | [`LICENSE-NNJSON`](LICENSE-NNJSON) |
| **JUnit 4** (`junit:junit:4.13.2`) | Local JVM unit test dependency (`testImplementation` only; excluded from APK) | **EPL-1.0** | **Not distributed in APK** (build-time test runner only) | `app/build.gradle` |

See [`NOTICE`](NOTICE) for combined copyright statements and attribution details.