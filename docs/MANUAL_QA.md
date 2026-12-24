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

## v1.1.1 Verification Checklist (NOT RUN on Physical Device)
- [ ] **Player Speed & Resume**: Switch playback speed across `0.25x`–`3.0x`, leave `VideoActivity` mid-video, reopen the same video, and confirm resume prompt/position matches saved timestamp (and resets near `>= 97%`).
- [ ] **Background Audio & MediaSession**: Tap Background Play, lock screen, verify notification `-10s` / Play-Pause / `+10s` / Stop controls, `AudioFocus` ducking/pause during incoming call or other audio, and pause when unplugging headphones (`ACTION_AUDIO_BECOMING_NOISY`).
- [ ] **Picture-in-Picture (API 26+)**: Tap PiP button or press Home during playback, verify window shrinks cleanly, audio continues, and returning expands without restarting playback.
- [ ] **Local Subscriptions (No Login)**: With no remote account signed in, subscribe/unsubscribe on `ChannelActivity`, `VideoActivity`, and `ShortsActivity`; verify persistence across app restart and recent uploads loading in the Subscriptions tab.
- [ ] **Continuous Home & Shorts Feeds**: Scroll to bottom of Home and Channel video lists to confirm loading footer, no duplicate videos, and honest end-of-feed message; verify Shorts swipes past 3 items and shows end-of-feed toast + Refresh option.
- [ ] **Background Download Engine & Downloads Manager**: Queue downloads via `VideoActivity`, verify notification progress (and `POST_NOTIFICATIONS` prompt on Android 13+), test Pause/Resume (including after killing the app and relaunching), Cancel, Retry on error, offline playback inside `VideoActivity`, Share (`content://`), and Delete confirmation text distinguishing ORCA internal storage vs shared `Downloads/ORCA`.
- [ ] **Arabic RTL Pass for New Screens**: Verify `DownloadsActivity`, `item_download`, `VideoActivity` quick bar, `ChannelActivity` subscribe/retry views, and Subscriptions local strip render cleanly in **العربية (RTL)** without clipped text or overlapping `48dp` controls.

