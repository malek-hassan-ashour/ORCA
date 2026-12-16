Coding agent instructions for the **ORCA** Android project.

## Project Overview

ORCA (`applicationId "com.malekhassan.orca"`, `namespace "io.github.gohoski.orca"`) is an Android video client based on `notPipe` (WTFPL v2) with ORCA modifications licensed under `GPL-3.0-only`. It queries multiple YouTube frontend backends (**Invidious**, **yt2009**, **Piped**, **TypeType**, **YtAPILegacy**) with randomized selection and failover (`Manager`), plus local **Regional Discovery** and **ORCA Shorts**.

## Build & Test Environment

- **Language & Bytecode**: Java 17 (`JDK 21` toolchain in CI/container)
- **Gradle / AGP**: Gradle `9.3.1`, Android Gradle Plugin `9.1.1`
- **SDK Targets**: `minSdk 24` (Android 7.0), `compileSdk 36`, `targetSdk 36`
- **Runtime Dependencies**: Android Framework SDK only + bundled `cc.nnproject.json` (zero 3P runtime dependencies)
- **Test Dependencies**: `junit:junit:4.13.2`, `org.robolectric:robolectric:4.16.1` (`testImplementation` only)

### Verification Commands

```bash
# Run all JVM and Robolectric unit tests
./gradlew :app:testDebugUnitTest --no-daemon

# Build Debug APK
./gradlew :app:assembleDebug --no-daemon
```

There is no Android Emulator or ADB daemon in automated build containers unless explicitly provisioned. Never claim on-device checks passed unless actually executed; mark unrun checks `NOT RUN` or `NOT TESTED`.

## Truthfulness & Attribution Rules

1. **Code is the source of truth** for `applicationId`, `versionName`, `versionCode`, `minSdk`, and test counts. Keep docs synchronized with code.
2. **Truthfulness over polish**: Only report commands and checks actually executed with their observed results.
3. **Never modify `app/src/main/java/cc/nnproject/json/**`** (bundled MIT library).
4. **Preserve upstream headers & licenses**: Keep `LICENSE`, `LICENSE-NOTPIPE`, `LICENSE-NNJSON`, and existing author headers (`Gleb`, `Qwen`, `opencode`, `Malek Hassan Ashour`) intact; never use `"All Rights Reserved"` alongside `GPL-3.0`.
5. **Never commit private keys**: Keep `*.pem`, `*.key`, `*.p8`, `*.jks`, and `*.keystore` untracked.

## Architecture & Conventions

```text
app/src/main/java/io/github/gohoski/orca/
├── OrcaApp.java                 # Application init (OrcaApp.SDK), ConfigManager, AuthManager, DB, Manager
├── MainActivity.java            # Home/Explore feed, Regional Discovery, Search, Subscriptions, Library
├── VideoActivity.java           # Playback, quality failover, ratings, comments, downloads
├── ShortsActivity.java          # Vertical portrait Shorts pager & player
├── ChannelActivity.java         # Channel metadata, For You & sortable Videos tabs
├── SettingsActivity.java        # 7-category Settings Hub & detail pages
├── LoginActivity.java           # yt2009 / YtFixer auth with explicit http:// cleartext warning
├── VideoStorage.java            # App cache dirs, MediaStore.Downloads (API 29+), content:// helpers
├── VideoContentProvider.java    # Isolated content:// sharing (${applicationId}.videos)
├── api/                         # Manager failover + Invidious, Yt2009, Piped, TypeType, YtApiLegacy, YtFixer
├── auth/                        # AuthManager (orca_auth), SubscriptionCache (orca_subs)
├── config/                      # Config, ConfigManager (orca_config)
├── data/                        # Video, VideoInfo, ShortVideoItem, Comment, Account, RegionalPreferences
├── db/                          # OrcaDatabaseHelper, OrcaDatabaseManager (SQLite v2)
├── discovery/                   # DiscoveryRepository, RecommendationRanker, ShortsDetector
├── http/                        # HttpClient, HttpRequest, typed exceptions (system CA TLS for HTTPS)
├── region/                      # RegionDetector (IP geolocation via HTTPS, manual ISO2 override)
├── ui/                          # Adapters, CountryPickerDialog, custom views
└── util/                        # InstancesUpdater, InstancesVerifier (ECDSA P-256), LocaleHelper, ImageLoader
```

### Network, Security & Persistence Guidelines

- **HTTP Client**: Use `HttpClient` and `HttpRequest.Builder` on background threads (`LegacyTask` / executors). HTTPS uses standard system CAs via `res/xml/network_security_config.xml`. Never disable SSL/TLS certificate or hostname verification.
- **Instance Updates**: Remote updates require HTTPS + detached ECDSA P-256 (`SHA256withECDSA`) verification (`InstancesVerifier`) before parsing or mutating `Config`; bundled `res/raw/default_instances.json` acts as fallback.
- **Backups & Privacy**: `android:allowBackup="false"` protects `orca_auth` and `orca_subs`. Do not rename existing SharedPreferences keys without migration.
- **JSON**: Use bundled `cc.nnproject.json` (`JSON.getObject`, `JSON.getArray`).
- **SDK Checks**: `OrcaApp.SDK` wraps `Build.VERSION.SDK_INT`. Use `4-space` indentation and explicit `findViewById` / standard Java 17 compatible Android APIs (`minSdk 24`).
