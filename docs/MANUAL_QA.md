# ORCA — Manual QA Checklist

Run these checks on real hardware or an Android emulator before cutting a signed release.
Automated JVM/Robolectric tests do **not** verify real playback, network calls, media codecs, or visual RTL alignment.

## Matrix Targets
- [ ] **Android 7.0–9.0 (API 24–28)**: Verify install, legacy `WRITE_EXTERNAL_STORAGE` prompt on download, and playback.
- [ ] **Android 10–12 (API 29–32)**: Verify `MediaStore.Downloads` save into `Downloads/ORCA` with **zero** storage permissions requested.
- [ ] **Android 13–16+ (API 33–36+)**: Verify per-app language selector in OS settings (`locales_config.xml`), monochrome launcher icon theming, and `VideoContentProvider` sharing.

## Localization & RTL (Arabic)
- [ ] Switch language to **العربية** via **Library → Settings → General → Language**.
- [ ] Confirm Home, Explore chips, Search bar, Video details, Shorts, and Settings screens mirror layout direction cleanly (`RTL`), without clipped text or overlapping buttons.
- [ ] Switch back to **English** and **System default** and confirm layout returns to `LTR` cleanly.

## Instance List Security & Fallback
- [ ] First run (offline / airplane mode): confirm app falls back to bundled `res/raw/default_instances.json` without crashing.
- [ ] Trigger **Settings → Network & Services → Update instances now** against a validly signed HTTPS `instances.json` + `.sig` pair and confirm success toast and updated instance count.
- [ ] Point the updater URL to an HTTP URL (`http://...`) or an HTTPS URL with a missing/invalid `.sig` or tampered body, trigger update, and confirm the update is **rejected**, an error toast appears, **no** false success toast appears, and previous working instances remain intact.

## Login & Privacy
- [ ] Attempt login in `LoginActivity` with an `http://` instance URL and confirm the explicit cleartext HTTP warning dialog appears before sending credentials/polling tokens.
- [ ] Test normal login flow against an HTTPS instance, confirm subscriptions and history populate, then test logout and verify `orca_auth` and cached subscriptions are cleared.
- [ ] Confirm `android:allowBackup="false"` prevents cloud/ADB backup of `orca_auth` and `orca_subs`.

## Playback, Shorts & External Handoff
- [ ] Play a standard video internally (`360p` and `720p` if supported by backend); test fullscreen rotation and pause/resume.
- [ ] Open **ORCA Shorts**, verify portrait playback (`SCALE_ASPECT_FIT` / `fit_center`), vertical swipe paging, tap-to-pause, and like/share controls.
- [ ] Test **External player** handoff (e.g., VLC / MX Player) for both remote streams and locally cached/downloaded MP4 files (`content://com.malekhassan.orca.videos/...`), confirming no `FileUriExposedException`.

## Offline Downloads
- [ ] Download a video to `Downloads/ORCA`, verify it appears in the Library Downloads tab and system Files app, and plays cleanly offline.
