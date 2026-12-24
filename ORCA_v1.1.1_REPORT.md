# ORCA v1.1.1 — Engineering & Verification Report

**Project**: ORCA (based on `notPipe`, WTFPL v2)  
**Developer**: Malek Hassan Ashour  
**Copyright**: Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.  
**Application ID**: `com.malekhassan.orca`  
**Java Namespace**: `io.github.gohoski.orca`  
**Version**: `v1.1.1` (`versionCode = 4`)  
**Target Android**: Android 7.0 – Android 16+ (`minSdk = 24`, `compileSdk = 36`, `targetSdk = 36`)  
**New Runtime Dependencies**: **0** (pure Android Framework SDK + unmodified `cc.nnproject.json`)

---

## 1. Implemented Features (v1.1.1)

| Feature | Key Files | Status |
|---|---|---|
| **Release Identity & Strings** | `app/build.gradle`, `res/values/strings.xml`, `res/values-ar/strings.xml` | `versionCode 4`, `versionName "1.1.1"`, duplicate `downloads_title` removed, full EN/AR RTL parity |
| **Database Schema v3** | `db/OrcaDatabaseHelper.java`, `db/OrcaDatabaseManager.java`, `data/LocalSubscription.java`, `data/DownloadRecord.java`, `OrcaApp.java` | Non-destructive v2 → v3 migration adding `watch_history.position_ms`/`duration_ms`, `local_subscriptions`, and `downloads` tables + indexes + startup interrupted-download reconciliation |
| **Professional Video Player & Background Audio** | `VideoActivity.java`, `player/PlaybackSpeed.java`, `player/OrcaPlaybackService.java`, `res/layout/activity_video.xml` | `0.25x`–`3.0x` playback speeds, elapsed/total readout, SQLite resume (auto-reset at `>= 97%`), foreground `mediaPlayback` service with `MediaSession` (`-10s`/Play-Pause/`+10s`/Stop), `AudioFocus`, becoming-noisy handling, PiP (API 26+), offline playback via `EXTRA_LOCAL_URI`, categorized errors |
| **Local Channels & Subscriptions** | `ChannelActivity.java`, `res/layout/activity_channel.xml`, `MainActivity.java`, `res/layout/activity_main.xml`, `ShortsActivity.java` | Offline no-login SQLite subscriptions across Channel, Video, and Shorts screens (syncing remotely when signed in), Subscriptions tab Local Subscriptions strip + recent-uploads loader, channel error/retry state & pagination |
| **Continuous Home & Shorts Feeds** | `discovery/FeedPaginator.java`, `data/PagedResult.java`, `api/Metadata.java`, `api/ChannelApi.java`, `api/Invidious.java`, `api/Piped.java`, `api/TypeType.java`, `api/Manager.java`, `discovery/DiscoveryRepository.java`, `MainActivity.java`, `ShortsActivity.java` | Deduplicating pagination accumulator, scroll-triggered footer, Retry button in `no_popular`, Piped Shorts query rotation (`#shorts`, `#youtubeshorts`, `trending shorts`, `viral shorts`), end-of-feed toast + Refresh Shorts option |
| **Background Download Engine** | `download/DownloadService.java`, `AndroidManifest.xml` | Foreground `dataSync` service, SQLite queue, HTTP `Range` resume via `.part` file, `403/404/410` fresh stream re-resolution, `StatFs` space checks, integrity check before `COMPLETED`, `MediaStore.Downloads` export (`Downloads/ORCA`) on API 29+ with app-private fallback, Pause/Cancel notifications, `ACTION_DOWNLOAD_UPDATED` local broadcast |
| **Downloads Manager Screen** | `DownloadsActivity.java`, `res/layout/activity_downloads.xml`, `res/layout/item_download.xml` | Monochrome dark UI with **In Progress**, **Waiting / Failed**, and **Completed** sections; Pause/Resume/Cancel/Retry, tap Completed to play offline inside `VideoActivity`, Share (`content://`), Delete confirmation distinguishing internal ORCA storage vs shared `Downloads/ORCA`, `48dp` touch targets |

---

## 2. Actual Build & Test Results

> **Strict Truthfulness**: Only commands executed in this container are marked **PASS**. There is no Android Emulator, physical device, or ADB daemon available here; all runtime device checks remain **NOT RUN**.

| Check | Command | Result | Output Summary |
|---|---|---|---|
| **Compile Check** | `compile_applet` | **PASS** | `Build succeeded - the applet is compiled` |
| **Unit & Robolectric Tests** | `./gradlew :app:testDebugUnitTest --no-daemon --console=plain` | **PASS** | **44 / 44 passed** (`0` failed, `0` errors, `0` skipped) — `ExampleUnitTest`: 10, `InstancesVerifierTest`: 8, `OrcaDatabaseTest`: 6, `OrcaDatabaseV3Test`: 4, `RegionalDiscoveryTest`: 2, `ShortsAndRankingTest`: 4, `V111LogicTest`: 3, `ManagerFailoverTest`: 4, `ConfigMigrationTest`: 3 |
| **Debug APK Build** | `./gradlew :app:assembleDebug --no-daemon --console=plain` | **PASS** | `app/build/outputs/apk/debug/app-debug.apk` (**1.5 MB**) |
| **Release APK Build (R8 + LintVital)** | `./gradlew :app:assembleRelease --no-daemon --console=plain` | **PASS** | `app/build/outputs/apk/release/app-release-unsigned.apk` (**461 KB**) — unsigned because release keystore secrets are not present in this container |
| **Device / Emulator Runtime QA** | See `docs/MANUAL_QA.md` | **NOT RUN** | No Android Emulator or physical hardware available |

---

## 3. Preserved Constraints & Integrity
- **Unmodified**: `app/src/main/java/cc/nnproject/json/**` untouched.
- **Preserved**: `applicationId "com.malekhassan.orca"`, `com.malekhassan.orca.videos` authority, `android:allowBackup="false"`, `WRITE_EXTERNAL_STORAGE maxSdkVersion="28"`, signed HTTPS instance updater, `LICENSE`, `LICENSE-NOTPIPE`, `LICENSE-NNJSON`, upstream author headers, and signing configurations.
- **Design**: ORCA monochrome palette (`#0A0A0A` / `#151515` / `#202020` / `#FFFFFF`), zero gold accents, zero emoji icons, no `notPipe` UI branding.

---

## 4. Known Provider Limitations (Disclosed Honestly)
- **Subtitles & Alternate Audio Tracks**: Not exposed by the current backend adapters (`Invidious`, `Piped`, `Yt2009`, `TypeType`, `YtApiLegacy`). No fake subtitle/audio selectors were added.
- **Piped Shorts Pagination**: Piped's `/search` endpoint does not accept `page=N`; query rotation mitigates early duplicates, and end-of-feed is reported honestly when no new unique video IDs are returned.
- **TypeType & YtAPILegacy Pagination**: `TypeType.getChannelVideosPage` delegates to the default single-page implementation until its continuation response schema is verified; `YtAPILegacy` does not expose continuation tokens.
- **Release Signing**: `app-release-unsigned.apk` was built and R8-minified cleanly; signing happens in GitHub Actions / local environment with the owner's keystore.

---

## 5. Remaining Manual QA Checks
Refer to the `v1.1.1 Verification Checklist` in `docs/MANUAL_QA.md` covering playback speed/resume, background audio notification & `AudioFocus`, PiP (API 26+), offline local subscriptions, continuous Home/Shorts scrolling, background download pause/resume/crash-recovery/MediaStore export/delete, and full Arabic RTL inspection on real Android 7–16+ devices.
