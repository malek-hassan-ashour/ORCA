# ORCA

**ORCA** is an independent, monochrome dark cinematic YouTube client for Android 7.0 – Android 16+ (`minSdk 24`, `compileSdk 36`, `targetSdk 36`).

Built upon the resilient multi-instance engine of `notPipe` (Invidious, yt2009, Piped, TypeType, YtAPILegacy), ORCA modernizes the build toolchain, Android Scoped Storage & TLS security, adaptive launcher iconography, Arabic RTL localization, and delivers a minimalist monochrome dark cinema interface.

---

## Copyright & Ownership

```text
Copyright © 2026 Malek Hassan Ashour.
All Rights Reserved.
Developer: Malek Hassan Ashour
Project: ORCA
```

Upstream open-source attributions (`notPipe` under WTFPL v2 and `NNJSON` under MIT License) are preserved in `LICENSE`, `LICENSE-NNJSON`, and `NOTICE`.

---

## Key Features

- **Multi-Instance Engine**: Automatic random instance selection and failover across Invidious, yt2009, Piped, TypeType, and YtAPILegacy, plus automatic instance list updates.
- **Luxury Monochrome Dark UI**: Deep obsidian `#0A0A0A` canvas, `#151515` / `#202020` cards, crisp white `#FFFFFF` primary actions, Featured Hero Banner, Explore category chips, floating pill bottom navigation, and zero-distraction fullscreen video playback.
- **Full Arabic & RTL Support**: Complete `values-ar` localization with auto-mirrored directional icons and RTL layouts.
- **Playback & Downloads**: 360p–1080p quality selection, internal or external player support, video conversion options, Android 10+ Scoped Storage `MediaStore.Downloads` saving, and safe `VideoContentProvider` (`content://io.github.gohoski.orca.videos/...`) sharing.
- **Account & Library**: yt2009 account login, subscriptions feed & channel strip, watch history, likes/dislikes, channel pages, and a Library Downloads browser.
- **Adaptive Launcher Icon**: Leaping white Orca silhouette on a pine radial gradient (`#1B3125` → `#0E1B15`), Android 13+ monochrome themed icon layer, and 5 legacy mipmap densities.

---

## Build Requirements

- **JDK**: 21 (Eclipse Temurin recommended)
- **Gradle**: 9.3.1 (via `./gradlew`)
- **Android Gradle Plugin**: 9.1.1
- **Android SDK**: Platform 36 (`compileSdk = 36`, `targetSdk = 36`, `minSdk = 24`) & Build Tools `36.0.0`

### Local Commands

```bash
# Run JVM unit tests
./gradlew :app:testDebugUnitTest --no-daemon

# Build Debug APK
./gradlew :app:assembleDebug --no-daemon
```

---

## GitHub Actions & Release Signing Setup

The workflow `.github/workflows/build.yml` runs unit tests and builds Debug APKs on pushes/PRs, and builds, verifies (`apksigner`), and publishes signed Release APKs on `v*` tags or manual `workflow_dispatch` with `build_release=true`.

> **Security Policy**: Release builds NEVER fall back to `debug.keystore` and NEVER auto-generate ephemeral keystores. You must generate one permanent Release Keystore offline and store it securely in GitHub Secrets.

### 1. Generate a Release Keystore (Once, Locally)

```bash
keytool -genkeypair -v \
  -keystore orca-release.jks \
  -alias orca_release \
  -keyalg RSA -keysize 4096 -validity 10000
```

Back up `orca-release.jks` and its passwords in a secure offline password manager / encrypted vault. Never commit `.jks` or `.keystore` files to Git.

### 2. Encode Keystore to Base64 & Extract SHA-256 Fingerprint

```bash
base64 -w 0 orca-release.jks > orca-release.jks.b64
keytool -list -v -keystore orca-release.jks -alias orca_release | grep SHA256
```

### 3. Add Required GitHub Repository Secrets

Go to **Settings → Secrets and variables → Actions → New repository secret** and add:

| Secret Name | Required | Description |
|---|---|---|
| `ORCA_KEYSTORE_BASE64` | Yes | Base64-encoded contents of `orca-release.jks` |
| `ORCA_STORE_PASSWORD` | Yes | Keystore password |
| `ORCA_KEY_ALIAS` | Yes | Key alias (e.g., `orca_release`) |
| `ORCA_KEY_PASSWORD` | Yes | Private key password |
| `ORCA_CERT_SHA256` | Recommended | Expected signing certificate SHA-256 hex digest for automated `apksigner` verification |

### 4. Publish a Release

```bash
git tag v1.0.0
git push origin v1.0.0
```

GitHub Actions will run tests, build the signed Release APK, verify its signature with `apksigner`, attach `ORCA-v1.0.0-release.apk` and its `.sha256` checksum, and publish the GitHub Release automatically.