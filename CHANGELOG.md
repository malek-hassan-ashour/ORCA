# Changelog

All notable changes to **ORCA** are documented in this file.

## [1.3.6] - 2026-12-26

### Fixed
- **Endless spinner.** The bundled server list (`instances.json`, `res/raw/default_instances.json`, version `4`) now contains only the working TypeType backend, `https://watch.typetype.video`, and every Invidious, Piped, yt2009 and YtAPILegacy list is empty. The 21 hosts shipped in 1.3.5 were all dead or blocked, and the resolver walked them in order before reaching TypeType: 24.9s from a datacenter, 40-90s on a phone, on every resolution, with the video timeout retrying the whole sweep up to three times.
- **Upgrade path.** `ConfigManager.ensureInstancesConfigured()` strips the dead hosts that shipped up to 1.3.5 from saved configs and makes sure the TypeType server is in the list (instances version `4`). Servers the user added themselves are kept.
- **Connection wait.** `Utils.waitForConnection()` now gives up after 20s with an `IOException` instead of looping forever when a device reports no active network (some ROMs and VPN states make `getActiveNetworkInfo()` return null).
- **Metadata proxy.** `Manager.getMetadata()` caches its fallback proxy, reset in `initializeInstances()`, so Home, search, video details, related, comments and channel icons stop restarting the dead-host sweep on every call.
- **Download job deadline.** `TypeType.getVideoUrl()` bounds the job event stream with a hard deadline (45s, or the request timeout if longer) and sends `Accept-Encoding: identity` so progress events are not gzip-buffered.

## [1.3.5] - 2026-12-26

### Fixed
- **Working stream backend.** Rebuilt the bundled backend pools (`instances.json`, `res/raw/default_instances.json`, version `3`) around the verified TypeType endpoint `https://watch.typetype.video` (first in the TypeType list), plus the complete official public instance lists for Invidious (6 entries from `docs.invidious.io` / `api.invidious.io`) and Piped (15 entries from the TeamPiped public-instances list), ordered with the hosts that answered today first and API-disabled or challenge-protected hosts last. Every previously bundled Invidious, Piped and yt2009 host was dead, returned 403, or returned no streams.
- **Home feed without Invidious.** `TypeType.getPopularVideos()` now reads `GET /api/trending?service=0` and maps the items into the same `VideoInfo` shape as `search()`, instead of returning `null` and leaving Home empty.
- **Quality fallback.** `TypeType.getVideoUrl()` now picks the nearest available H.264 resolution from the bootstrap stream list before falling back to the hardcoded itag switch, so videos that lack the requested resolution (for example 240p-only) no longer request a stream that does not exist.
- **Upgrade path.** `ConfigManager.ensureInstancesConfigured()` seeds the bundled TypeType server into configs saved before it existed (instances version bump to `3`) without wiping servers the user added; `Config.DEFAULT_INSTANCES_VERSION` is now `3`.

### Changed
- Bumped version identity to `v1.3.5` (`versionCode 10`, `versionName "1.3.5"`).

## [1.2.0] - 2026-12-24

### Changed
- Bumped version identity to `v1.2.0` (`versionCode 5`, `versionName "1.2.0"`) across `app/build.gradle`, localized app strings (`values`, `values-ar`, `values-es`, `values-ru`, `values-zh-rCN`, `values-zh-rTW`), and project documentation.
- Updated bundled default backend server pools (`res/raw/default_instances.json`, `instances.json`) with verified Invidious and Piped HTTPS endpoints, v1-to-v2 upgrade migration, safer thread-safe failover with HQ-to-360p fallback, improved Invidious/Piped muxed stream selection, and in-app **Test Servers** / **Reset Defaults** controls in Settings.
- Added fallback feed URL handling in `Config` / `InstancesUpdater` (`FALLBACK_INSTANCES_UPDATE_URL`).

## [1.1.1] - 2026-12-24

### Added
- **Enhanced Video Player & Background Audio (`VideoActivity`, `PlaybackSpeed`, `OrcaPlaybackService`)**: playback speeds `0.25x`–`3.0x`, live elapsed/total time readout, SQLite persistent playback position resume (`watch_history.position_ms`, auto-reset at `>= 97%`), foreground `mediaPlayback` service with `MediaSession`, `-10s` / Play-Pause / `+10s` / Stop notification controls, `AudioFocus` and `ACTION_AUDIO_BECOMING_NOISY` handling, Picture-in-Picture (`supportsPictureInPicture="true"`, API 26+), and categorized playback error messages.
- **Offline Local Channels & Subscriptions (`OrcaDatabaseHelper` v3, `LocalSubscription`, `ChannelActivity`, `MainActivity`, `ShortsActivity`)**: local SQLite subscriptions (`local_subscriptions` table) usable without signing into any remote account, with Subscribe/Unsubscribe on Channel, Video, and Shorts screens, a Local Subscriptions strip and recent-feed loader in the Subscriptions tab, channel error/retry state, and channel video pagination.
- **Continuous Paginated Feeds (`FeedPaginator`, `PagedResult`, `DiscoveryRepository`, `Invidious`, `Piped`, `MainActivity`, `ShortsActivity`)**: deduplicated scroll-triggered Home pagination with Retry button and honest end-of-feed feedback; Shorts pagination query rotation for Piped (`#shorts`, `#youtubeshorts`, `trending shorts`, `viral shorts`) with end-of-feed toast and refresh option.
- **Background Download Engine & Downloads Manager (`DownloadService`, `DownloadsActivity`, `DownloadRecord`)**: foreground `dataSync` service with SQLite `downloads` queue, HTTP `Range` resume via `.part` files, automatic stream URL refresh on `403/404/410`, `StatFs` free-space validation, integrity checks before completion, `MediaStore.Downloads` export (`Downloads/ORCA`) on API 29+ with app-private fallback, startup reconciliation of interrupted `DOWNLOADING` rows, live `ACTION_DOWNLOAD_UPDATED` broadcasts, and a dedicated Downloads Manager screen (**In Progress**, **Waiting / Failed**, **Completed**) with Pause/Resume/Cancel/Retry, offline playback via `VideoActivity.EXTRA_LOCAL_URI`, Share, and storage-aware Delete confirmation.
- **Unit & Robolectric Tests (44 total, +7 new)**: added `OrcaDatabaseV3Test` (4 Robolectric tests for v2 → v3 migration, playback resume, local subscriptions, and downloads CRUD/reconciliation) and `V111LogicTest` (3 unit tests for `PlaybackSpeed`, `FeedPaginator`, and `DownloadRecord`).

### Changed
- Bumped version identity to `v1.1.1` (`versionCode 4`, `versionName "1.1.1"`) and synchronized English/Arabic strings, removing duplicate `downloads_title` definitions.
- Routed Library → Downloads and `VideoActivity` quick bar to `DownloadsActivity`, and replaced legacy `UserDownloadTask` invocation with `DownloadService.enqueue(...)`.
- Added `getChannelVideosPage` default pagination method to `Metadata` (matching `ChannelApi`) and resolved diamond inheritance in `TypeType`.
- Zero new runtime dependencies added; `cc.nnproject.json` remains unmodified.

## [1.1.0] - 2026-12-16

### Added
- **ORCA Regional Discovery** (`RegionDetector`, `DiscoveryRepository`, `RecommendationRanker`, `CountryUtils`, `CountryPickerDialog`): automatic country detection on first launch via HTTPS IP geolocation (no GPS permission), manual ISO 3166-1 Alpha-2 selector in Settings that preserves user choice across restarts, category exploration chips, and blended local/regional/global discovery feed.
- **ORCA Shorts** (`ShortsActivity`, `ShortsDetector`): dedicated vertical portrait Shorts pager (`SCALE_ASPECT_FIT`), strict candidate validation (explicit Shorts flags, `/shorts/` URLs, or targeted queries capped at `<= 180s`), autoplay, next-short preloading, data saver mode, and playback actions.
- **Local SQLite Persistence (`OrcaDatabaseHelper` v2, `OrcaDatabaseManager`)**: local tables for regional preferences, TTL-bounded video cache, watch history, user interactions (likes/dislikes/shares), and search history, with non-destructive v1 → v2 schema migration.
- **Signed Remote Instance Verification** (`InstancesVerifier`, `InstancesUpdater`, `res/raw/default_instances.json`, `tools/sign_instances.sh`, `docs/INSTANCE_SIGNING.md`): enforces HTTPS for remote instance-list updates, verifies detached ECDSA P-256 (`SHA256withECDSA`) `.sig` files over exact payload bytes before JSON parsing, enforces monotonic `version`/`timestamp` rollback protection, validates all backend URLs atomically, and bundles a fallback JSON snapshot.
- **Cleartext Login Warning** (`LoginActivity`): displays an explicit confirmation dialog before transmitting login/polling traffic to any `http://` instance URL.
- **Expanded Unit & Robolectric Tests (37 `@Test` methods)**: added `InstancesVerifierTest`, `ConfigMigrationTest`, `ManagerFailoverTest`, `OrcaDatabaseTest`, `RegionalDiscoveryTest`, and `ShortsAndRankingTest` alongside expanded `ExampleUnitTest` coverage, plus `docs/MANUAL_QA.md`.

### Changed
- **Default Remote Instance Feed**: replaced legacy upstream `http://144.31.189.129/notPipe.json` default with owner-hosted HTTPS `https://raw.githubusercontent.com/malek-hassan-ashour/ORCA/main/instances.json` (`Config.DEFAULT_INSTANCES_UPDATE_URL`) and added automatic one-way migration for stored configs pointing to the legacy URL (`ConfigManager`).
- **Backup & Provider Isolation**: disabled Android backups (`android:allowBackup="false"`) so `orca_auth` tokens and `orca_subs` caches are not backed up; standardized `VideoContentProvider` authority across manifest, code, and tests to `${applicationId}.videos` (`com.malekhassan.orca.videos`).
- **License & Documentation Alignment**: removed contradictory `"All Rights Reserved"` and `"Independent"` phrasing alongside `GPL-3.0-only`, synchronized `README.md`, `README.ru.md`, `NOTICE`, `AGENTS.md`, `ORCA_REPORT.md`, `.github/workflows/build.yml`, and localized strings with `applicationId "com.malekhassan.orca"` and `v1.1.0` (`versionCode 3`).

## [1.0.1] - 2026-12-14

### Changed
- Updated Android `applicationId` to `com.malekhassan.orca` (`versionName = "1.0.1"`, `versionCode = 2`) while preserving Java package `namespace "io.github.gohoski.orca"`.
- Added in-app Arabic / English / System language switching (`LocaleHelper`) and Search bar/autocomplete fixes.

## [1.0.0] - 2026-12-14

### Added
- **ORCA** branding and codebase adapted from upstream `notPipe` (WTFPL v2) with ORCA modifications licensed under `GPL-3.0-only` (`LICENSE`, `LICENSE-NOTPIPE`, `LICENSE-NNJSON`, `NOTICE`).
- Custom adaptive launcher icon (`ic_launcher_foreground.xml`, `ic_launcher_background.xml`, `ic_launcher_monochrome.xml`, legacy density PNGs).
- **Monochrome Dark Cinematic UI** (`colors.xml`, `styles.xml`, Featured Hero banner, dark Player/Channel/Login screens) and 7-section categorized Settings Hub (`SettingsActivity`).
- **Arabic localization & RTL support** (`res/values-ar/strings.xml`, `res/xml/locales_config.xml`, `android:supportsRtl="true"`).
- **Scoped Storage & MediaStore.Downloads** support (`VideoStorage`, `VideoActivity`) and `network_security_config.xml` restoring system CA TLS validation for HTTPS.
- Modern GitHub Actions CI workflow (`.github/workflows/build.yml`) and initial JVM unit tests (`ExampleUnitTest`).

### Changed
- Upgraded build toolchain from Gradle 3.3 / AGP 2.3.2 to **Gradle 9.3.1 / AGP 9.1.1 / JDK 21 / SDK 36** (`minSdk = 24`, `compileSdk = 36`, `targetSdk = 36`).
- Relocated Java source/test packages from `io.github.gohoski.notpipe` to `io.github.gohoski.orca` (keeping `cc.nnproject.json` untouched).

### Removed
- Removed insecure trust-all `SSLDisabler`.
- Removed obsolete `AndResGuard` plugin and legacy pre-Android-7 resource directories (`layout-v3`, `layout-v4`, `values-v11`, `values-v14`, `layout-land`).
- Capped `WRITE_EXTERNAL_STORAGE` at `maxSdkVersion="28"`.
