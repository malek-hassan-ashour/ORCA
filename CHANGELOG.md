# Changelog

All notable changes to **ORCA** are documented in this file.

## [1.0.0] - 2026-12-14

### Added
- Independent **ORCA** app identity (`io.github.gohoski.orca`, `versionName = "1.0.0"`, `versionCode = 1`).
- GNU General Public License v3.0 (`LICENSE`, `GPL-3.0-only`) with preserved upstream `notPipe` WTFPL v2 license (`LICENSE-NOTPIPE`), bundled `NNJSON` MIT license (`LICENSE-NNJSON`), and combined attribution notice (`NOTICE`).
- Copyright & ownership documentation (`Copyright © 2026 Malek Hassan Ashour. All Rights Reserved.`) across `NOTICE`, `ORCA_REPORT.md`, `CHANGELOG.md`, `README.md`, ORCA-authored Java headers, and the About ORCA experience.
- Custom **Adaptive Launcher Icon** (`ic_launcher_foreground.xml`, `ic_launcher_background.xml`, `ic_launcher_monochrome.xml`, `ic_launcher_orca.png`, `mipmap-anydpi-v26/*`, 5 legacy density PNG sets `mdpi`–`xxxhdpi`, and updated `main_icon.png` / `ic_actionbar.png` / `img/logo.png`).
- **ORCA Monochrome Dark Cinematic UI** (`colors.xml`, `styles.xml`, custom drawables/vector icons, Featured Hero banner, Explore category chips, floating pill bottom navigation bar, Library Downloads browser, and dark Player/Channel/Login screens).
- **Categorized 7-Section Settings Hub & Detail Pages** (`SettingsActivity`, `activity_settings.xml`): General, Playback, Downloads, Network & Services, Privacy & Security, Storage, and About ORCA.
- Complete **Arabic localization & RTL support** (`res/values-ar/strings.xml`, `res/xml/locales_config.xml`, `android:supportsRtl="true"`, auto-mirrored navigation vectors).
- Android 7–16+ **Scoped Storage & MediaStore.Downloads** support in `VideoStorage` and `VideoActivity`, plus runtime `WRITE_EXTERNAL_STORAGE` request on Android 7–9.
- Network Security Configuration (`res/xml/network_security_config.xml`) using standard Android system TLS verification.
- Modern GitHub Actions CI & Signed Release pipeline (`.github/workflows/build.yml`) with JDK 21, SDK 36, JUnit tests, `apksigner` SHA-256 verification, and tag-based GitHub Releases.
- 9 JVM JUnit 4 unit tests in `io.github.gohoski.orca.ExampleUnitTest`.

### Changed
- Upgraded build system from Gradle 3.3 / AGP 2.3.2 / SDK 29 to **Gradle 9.3.1 / AGP 9.1.1 / JDK 21 / SDK 36** (`minSdk = 24`, `compileSdk = 36`, `targetSdk = 36`).
- Relocated Java source and test packages from `io.github.gohoski.notpipe` to `io.github.gohoski.orca` while keeping `cc.nnproject.json` untouched and preserving `http://144.31.189.129/notPipe.json`.
- Replaced `NotPipe` application class with `OrcaApp` and updated SharedPreferences namespaces (`orca_config`, `orca_auth`, `orca_subs`), `VideoContentProvider` authority (`io.github.gohoski.orca.videos`), and HTTP `User-Agent` (`ORCA/1.0.0 (Android)`).

### Removed
- Removed insecure `SSLDisabler` (trust-all X509TrustManager / HostnameVerifier).
- Removed obsolete `AndResGuard` plugin and legacy pre-Android-7 resource qualifiers (`layout-v3`, `layout-v4`, `values-v11`, `values-v14`, `layout-land`).
- Removed legacy non-existent `android.permission.STORAGE` manifest permission and capped `WRITE_EXTERNAL_STORAGE` at `maxSdkVersion="28"`.
