# ORCA — Fixes Master Prompt (v1.0)

Paste everything below into your coding agent (Claude Code, Codex, GLM, etc.) with the repository `malek-hassan-ashour/ORCA` checked out.

---

## ROLE

You are a senior Android engineer and security reviewer working on **ORCA** (`app/build.gradle` → `applicationId "com.malekhassan.orca"`, `namespace "io.github.gohoski.orca"`), an Android client for YouTube frontends (Invidious, Piped, yt2009, TypeType, YtAPILegacy), adapted from the upstream project **notPipe** (WTFPL v2).

Your job: fix the verified problems listed below, one phase at a time, with small reviewable commits. Do not add features. Do not rewrite things that work.

## HARD RULES

1. **Never modify `app/src/main/java/cc/nnproject/json/**`** (bundled MIT library).
2. **Truthfulness over polish.** Every claim you write in docs, README, NOTICE, CHANGELOG or ORCA_REPORT.md must match the code or a command you actually ran. If you could not run something (no emulator, no device, no network), write `NOT RUN` and why. Never write "PASS", "zero issues" or "verified" for something you did not execute.
3. **Code is the source of truth** for versions, IDs and counts. Update docs to match code, not the other way round, unless a phase below says otherwise.
4. **Zero new runtime dependencies.** Keep the Android-Framework-only architecture. Test-only dependencies are fine.
5. **Keep compatibility:** `minSdk 24`, `compileSdk/targetSdk 36`, Java 17. Anything you use must exist on API 24 (e.g. do NOT use Ed25519 from `java.security`; it is API 33+).
6. **Do not break existing preference keys** (`orca_config`, `orca_auth`, `orca_subs`) or user data without a migration.
7. **Ask before deciding** only when a phase says "DECISION". Otherwise act, then report.
8. After each phase: build + run unit tests if the environment allows (`./gradlew :app:testDebugUnitTest :app:assembleDebug --no-daemon`). If it does not, say so.

## VERIFIED FINDINGS (what is wrong today)

| # | Finding | Evidence |
|---|---|---|
| F1 | The remote instance list is fetched over **cleartext HTTP** from a hardcoded IP, parsed and saved with **no signature or validation**. Whoever controls the network path or that server controls which backends the app talks to. | `config/Config.java` (default `http://144.31.189.129/notPipe.json`), `util/InstancesUpdater.java` |
| F2 | The README claims TLS hardening, but cleartext is enabled globally. | `res/xml/network_security_config.xml` (`cleartextTrafficPermitted="true"`), `AndroidManifest.xml` (`usesCleartextTraffic="true"`) |
| F3 | The default feed depends on a server operated by a third party (upstream). If it dies, defaults break. | same as F1 |
| F4 | Docs contradict code: `applicationId` is `com.malekhassan.orca` but README/ORCA_REPORT/CHANGELOG say `io.github.gohoski.orca`; `app/build.gradle` is `1.0.1` / `versionCode 2` but README, NOTICE, ORCA_REPORT say `v1.0.0`; the test file has 10 `@Test` methods but docs say 9. | `app/build.gradle`, `README.md`, `NOTICE`, `ORCA_REPORT.md`, `ExampleUnitTest.java` |
| F5 | Attribution is misleading: README says "Independent" and NOTICE says "Original ORCA contributions", but most source headers credit other authors (Gleb, Qwen, opencode); only `LocaleHelper` has a Malek Hassan Ashour header. "All Rights Reserved" sits next to GPL-3.0, which is contradictory. | headers in `app/src/main/java/**`, `NOTICE`, `README.md` |
| F6 | `AGENTS.md` and `README.ru.md` still describe notPipe (Java 1.5, `io.github.gohoski.notpipe`, "SSL disabled", "do not build"). They mislead agents and readers. | `AGENTS.md`, `README.ru.md` |
| F7 | Tests cover helpers only; nothing for `Manager` failover or instance-list handling. `ORCA_REPORT.md` itself marks all on-device checks `NOT TESTED`. | `app/src/test/**`, `ORCA_REPORT.md` |
| F8 | God classes: `VideoActivity.java` ≈ 3600 lines, `MainActivity.java` ≈ 2270 lines. | line counts |
| F9 | `android:allowBackup="true"` — unclear whether `orca_auth` (account/session data) is included in backups. UNVERIFIED. | `AndroidManifest.xml`, `auth/AuthManager.java` |
| F10 | `VideoContentProvider` authority is hardcoded to `io.github.gohoski.orca.videos`, independent of `applicationId`; two installs with the same authority would conflict. | `AndroidManifest.xml` |

## PHASES

### Phase 1 — Secure the instance list (F1, F2, F3)  ← highest priority

Goal: a tampered or spoofed instance list must never be accepted.

1. Design: **detached ECDSA P-256 signature** (`SHA256withECDSA`, available on API 24) over the exact bytes of the JSON response.
   - Embed the **public key** in the app (resource or constant).
   - The server publishes `notPipe.json` plus a signature (`notPipe.json.sig`, base64). If the repo owner cannot control that server, provide the same mechanism for a URL the owner does control (e.g. a file in this GitHub repo served via raw HTTPS) and make that the new default.
   - Verify the signature **before** parsing/applying anything. On failure: keep the previous list, show a clear error, never partially apply.
2. Add a **bundled fallback snapshot** of instances (asset/resource) so first run and signature failure still work.
3. Validate every instance string: scheme `http`/`https` only, has a host, sane length, no whitespace/control chars. Reject the whole update if any entry is invalid.
4. Add a **monotonic `version`/`timestamp` field** in the signed payload and reject older lists (rollback protection).
5. Tell the user honestly in the About/Network settings text what is and is not protected. Do not claim "all traffic is TLS".
6. **DECISION (ask the owner):** whether to keep global cleartext. Recommended default: keep cleartext only because many legacy/community instances (yt2009 etc.) are HTTP, but (a) warn before sending **login/auth** data to an `http://` instance and (b) never allow the updater URL itself to be unsigned.
7. Provide a small script/doc (`tools/` or `docs/`) showing how the owner generates the key pair and signs the JSON. **Never commit a private key.** Add `*.pem`/`*.key` to `.gitignore`.

Acceptance: unit tests for valid signature accepted, bad signature rejected, tampered body rejected, old version rejected, invalid instance entry rejected, fallback used on failure.

### Phase 2 — Make docs match code (F4)

1. **DECISION (ask the owner):** is `com.malekhassan.orca` the intended published `applicationId`? Default assumption: yes (code is source of truth). Changing an `applicationId` after release breaks upgrades, so do **not** change it.
2. Update README, ORCA_REPORT.md, CHANGELOG.md, NOTICE and the About screen strings to: correct `applicationId`, correct version (`1.0.1`, versionCode 2), correct test count (count actual `@Test` methods with a command, don't guess).
3. Add a `CHANGELOG.md` entry for `1.0.1` describing what actually changed (use `git log`/diff, don't invent).
4. Remove marketing claims you cannot back ("Enterprise", "Zero incompatibilities exist", "cryptographically verified" unless true after Phase 1). Keep the "Honesty Commitment" idea but make it literally true: a matrix with only what was run.
5. Add a short "Known limitations" section (cleartext instances, third-party backends can break, YouTube ToS risk, not tested on devices unless you did).

Acceptance: `grep` shows no stale `1.0.0` where `1.0.1` is meant, and no `io.github.gohoski.orca` presented as the applicationId.

### Phase 3 — Attribution and license wording (F5)

1. Replace "Independent" with accurate wording, e.g. "An Android client based on notPipe (WTFPL v2), with ORCA modifications under GPL-3.0".
2. Remove "All Rights Reserved" wherever it sits beside GPL. Use: `Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.` for the owner's own contributions.
3. In NOTICE, list original ORCA contributions **only if they are visible in the repo/diff**. Use `git log`/`git diff` against upstream if available; otherwise word it as "modifications" and say authorship per file is preserved in headers.
4. **Do not rewrite or remove other authors' headers.** Do not add the owner's name to files they did not change.
5. Keep `LICENSE`, `LICENSE-NOTPIPE`, `LICENSE-NNJSON` intact.

### Phase 4 — Stale files (F6)

1. Rewrite `AGENTS.md` for ORCA as it is now: Java 17, `minSdk 24`, package `io.github.gohoski.orca`, Gradle 9.3.1/AGP 9.1.1/JDK 21, build and test commands that actually work, the "never touch `cc.nnproject.json`" rule, and the truthfulness rule from this prompt. Remove "do not try to use build commands", "Java 1.5 only" and "SSL verification is disabled".
2. `README.ru.md`: either update it to mirror the corrected English README, or add a top banner stating it is legacy upstream notPipe text and may be outdated. **DECISION:** ask the owner which; default = update.

### Phase 5 — Tests (F7)

1. Fix test count in docs after this phase (count from code).
2. Add JVM unit tests for: `Manager` instance selection and failover order (refactor minimally to make it testable, with no behavior change), `InstancesUpdater` verification logic (from Phase 1), `Config` defaults and migration, URL/auth normalisation edge cases.
3. Make CI run tests and fail on test failure (it already runs `testDebugUnitTest`; confirm and keep).
4. Do **not** claim on-device testing. Add a manual QA checklist `docs/MANUAL_QA.md` (API 24, 28, 29+, 34+; RTL Arabic; download to `Downloads/ORCA`; login flow; instance update; external player handoff) for the owner to run.

### Phase 6 — Storage and provider hygiene (F9, F10)

1. Inspect what `orca_auth` stores. If it contains tokens/session data, set `android:allowBackup="false"` or add `android:fullBackupContent`/`dataExtractionRules` excluding `orca_auth` and `orca_subs`. Report what you found.
2. Change the provider authority to `${applicationId}.videos` via manifest placeholder, update every Java reference and the unit test, and keep existing `content://` sharing working. If any shipped version already used the old authority, note the compatibility impact.

### Phase 7 — Reduce god classes (F8) — OPTIONAL, only after Phases 1–6 are green

Behavior-preserving extraction only, in small commits: move the download task, comment loading, and quality/stream-selection logic out of `VideoActivity`; move feed/hero/chips and library/downloads logic out of `MainActivity`. No UI changes, no renamed resource IDs, no new features. Stop after two extractions per class and report.

## WORKFLOW

- One branch per phase (`fix/phase-1-signed-instances`, …). Small commits with clear messages.
- Before each phase: re-read the files you will touch. After each phase: build, test, and summarise.
- Final report (`FIXES_REPORT.md`) must contain: per finding F1–F10 → status (`FIXED` / `PARTIAL` / `NOT DONE` / `NEEDS OWNER DECISION`), files changed, and the exact commands you ran with their real results. Anything not run is marked `NOT RUN`.

## OUT OF SCOPE

New features, UI redesign, changing the `applicationId`, adding third-party libraries, removing upstream attributions, publishing a release, touching GitHub Secrets.

## WHAT THE OWNER MUST DO MANUALLY

- Generate and safeguard the signing key pair (Phase 1) and sign the instance list.
- Decide the DECISION items.
- Run `docs/MANUAL_QA.md` on real devices.
- Review the legal/ToS risk of distributing a YouTube-frontend client (especially on Google Play).
