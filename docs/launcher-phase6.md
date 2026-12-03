# Nava TV Phase 6 — Final production release preparation

Branch `development/launcher-stability`. Base commit `2ac4f1b` (Phase 5 completion).
Preparation commit at the time of this record: `bdcaf5c`.
Target release: **v1.3.0**, package `tv.nava.home`, minimum API 26, target API 34.

This document is the Phase 6 scope, acceptance criteria, implementation record and
verification report. It is updated as the work completes.

## 1. Scope and non-goals

### Goals

1. Prepare and verify a v1.3.0 release candidate without publishing anything.
2. Replace the hard-coded release certificate check with an explicit, auditable
   authorization mechanism the repository owner controls.
3. Remove private device identifiers from public documentation and report what
   remains in Git history.
4. Ship a complete public documentation set: README, CHANGELOG, SECURITY,
   release notes, signing-key recovery guide and manual publication commands.
5. Re-run every existing regression suite plus new signing-policy, version
   consistency and release-artifact checks.

### Non-goals and hard boundaries

- No `git push`, merge to `main`, tag, remote branch, pull request, GitHub
  release, APK upload or GitHub API/CLI publication. The owner publishes.
- No production APK is produced here: the production signing key does not exist
  in this workspace and may only be created by the owner. Preparation stops at
  the signing-authorization boundary.
- No change to layouts, colors, wallpaper, typography, focus indicators,
  animations, artwork, screens, navigation behavior or rendering code. The only
  permitted source-visible change is the displayed version number.
- No new features, no architecture changes, no dependency additions.
- The owner's production `tv.nava.home` v1.2.1 installation, its preferences, the
  default Home assignment, the CleanYourTV fallback and the 1920x1080 display
  override are never modified.

## 2. Accepted decisions

| Decision | Choice | Rationale |
| --- | --- | --- |
| Certificate authorization | Repository-tracked `release-signers.txt` allowlist | The owner's authorization becomes a reviewable commit; verification persists for every future release without environment variables |
| Legacy certificate | The v1.2.1 fingerprint is recorded as `legacy` | Preserves audit history; it is never accepted for a new release |
| Active certificate | Added by the owner after generating the key | The agent cannot create or authorize a production key |
| Migration override | `NAVA_RELEASE_KEY_MIGRATION=1` + `NAVA_RELEASE_EXPECTED_SHA256` | Retained only as an explicit emergency path; both variables required, strictly validated, loudly logged, and never a silent bypass |
| Development key | Never accepted for production | Enforced by fingerprint comparison against the repository's development keystore and by a keystore-path check |
| Version metadata | `versionName 1.3.0`, `versionCode 3` | Published history is v1.2.0/code 1 and v1.2.1/code 2 |
| Plan location | This document | The requested Phase 6 file list is the public documentation set; no extra process directories are added to the repository |

## 3. File map

| File | Responsibility |
| --- | --- |
| `release-signers.txt` | Authorized production certificates. `legacy` is recorded; `active` is added by the owner |
| `build.sh` | Build modes, version metadata gate, release certificate policy, artifact verification |
| `tests/signing-policy.sh` | Positive and negative regression matrix for certificate authorization and migration mode |
| `tests/release-artifact-check.sh` | Owner-facing final APK verifier (identity, version, SDK levels, debuggable, signature, permissions) |
| `tests/version-consistency.sh` | Manifest, UI, documentation and published-tag version consistency |
| `tests/build-isolation.sh` | Build identity and package separation gates (existing) |
| `docs/launcher-phase6.md` | This scope, record and verification report |
| `docs/releases/v1.3.0/release-notes.md` | Public release notes |
| `docs/signing-key-backup.md` | Key generation, storage, backup, recovery and rotation |
| `docs/publication.md` | Exact owner-only publication commands |
| `CHANGELOG.md`, `SECURITY.md`, `README.md` | Public project documentation |

## 4. Acceptance criteria

1. `./build.sh --dev`, `--release-dev` and `--release` all remain available.
   `--release` fails closed until the owner authorizes an active certificate.
2. A signed release APK is rejected when its certificate is missing from the
   allowlist, when the allowlist is absent or malformed, when it contains more
   than one active signer, when the fingerprint is shortened or not lowercase
   hex, and when it is the development certificate — in both normal and
   migration mode.
3. Migration mode requires both variables, validates the fingerprint strictly,
   logs that it is active, and still refuses the development certificate.
4. The built APK's package, version name, version code, minimum SDK, target SDK
   and debuggable flag match the manifest for all three build modes.
5. All ten visual regression pairs still pass, and the only pixel difference
   against the Phase 4 baseline is the displayed version number.
6. LauncherRules, architecture rules, preferences, API compatibility lint,
   build isolation, visual harness self-test, tool fingerprints, dependency
   checksum, signing policy, version consistency and release artifact checks
   pass.
7. Physical StarSat validation uses the isolated `tv.nava.home.dev`
   release-dev package; production `tv.nava.home` stays at v1.2.1.
8. A correctly configured production-package candidate is smoke-tested in a
   disposable emulator using a disposable key.
9. No private key, password, keystore, private LAN address, ADB serial or
   generated evidence file is tracked.
10. The working tree is clean, commits are small and local, and no publication
    action is performed.

## 5. Review focus

- **A shortened certificate fingerprint** must not be accepted as a match
  (`tests/signing-policy.sh`).
- **Two `active` lines** in the authorization file must fail closed rather than
  pick one (`tests/signing-policy.sh`).
- **The development keystore passed to `--release`** must be refused even with
  migration mode enabled (`tests/signing-policy.sh`).
- **`NAVA_RELEASE_EXPECTED_SHA256` set without `NAVA_RELEASE_KEY_MIGRATION=1`**
  must not change which certificate is accepted (`tests/signing-policy.sh`).
- **A malformed or missing authorization file** must stop the release build
  before any APK is written (`tests/signing-policy.sh`).
- **The production package installed on the owner's TV** must remain v1.2.1
  with unchanged preferences and default Home after every device run.
- **The version string visible in Quick Settings and the settings footer** must
  be the only visual difference from the Phase 4 baseline.
- **A missing active signer** must produce an actionable owner instruction
  rather than a generic failure.

## 6. Implementation record

### 6.1 Version metadata

`versionName 1.3.0` and `versionCode 3` replace `1.2.1` / `2`. The package name
`tv.nava.home` is unchanged. The visible version strings in
`src/tv/nava/home/RenderEngine.java` (the Quick Settings **About** row, the About
dialog and the settings footer) are the only source-visible change; the manifest
version attributes are the other. `tests/version-consistency.sh` gates all of it
(11 checks) and `build.sh` re-reads package, version name, version code and the
debuggable flag from the built APK's badging instead of trusting the manifest.

### 6.2 Signing policy

`release-signers.txt` is tracked. It currently contains one `legacy` line
recording the retired v1.2.1 certificate and **no** `active` line.

Parsing rules: `status sha256 label`; exactly one `active` line is accepted; the
digest must be 64 lowercase hex characters; `legacy` and `retired` entries are
record-only. A missing, malformed or ambiguous file fails closed.

Authorization runs **before** any environment variable, password prompt or
compilation, so the stop reason is deterministic: `./build.sh --release` fails in
about 5 ms with *"No active production signer is authorized in
release-signers.txt…"* and writes no APK — identical behaviour with and without
`NAVA_RELEASE_KEYSTORE` and `NAVA_RELEASE_STORE_PASS` set.

The development certificate is refused without a hard-coded digest: the SHA-256 of
`build/dev/nava-dev.keystore` is computed at check time (so the rejection survives
regeneration of the development key) and combined with a keystore-path check.
Migration mode requires **both** `NAVA_RELEASE_KEY_MIGRATION=1` and
`NAVA_RELEASE_EXPECTED_SHA256`, validates the fingerprint strictly, prints a loud
warning naming the override, and still refuses the development certificate. There
is no environment variable that relocates the allowlist path — that would be a
bypass vector — so the tests exercise the real path through a temporary fixture
copy of the repository.

The password prompt uses `read -rsp` so no secret reaches the command line or the
shell history. Three latent `set -e` bugs in `build.sh` were fixed while
restructuring it.

### 6.3 Test surface added or updated

| File | Change |
| --- | --- |
| `tests/signing-policy.sh` | New. 24 positive and negative authorization and migration cases, including one asserting that a missing keystore variable is diagnosed once a signer is authorized |
| `tests/release-artifact-check.sh` | New. Owner-run verifier for the signed APK: identity, version name/code, SDK levels, debuggable flag, permission set, signature against the active signer, v2 scheme, and version code above every published tag. Prints size, SHA-256 and certificate fingerprint |
| `tests/version-consistency.sh` | New. 11 checks across manifest, UI, README, CHANGELOG, release notes, this report, published-tag version codes and the recorded legacy fingerprint |
| `tests/disposable-production-build.sh` | New. Builds the **production package** with a disposable key inside a fixture repository copy; keystore and output live outside the repository |
| `tests/build-isolation.sh` | Updated to accept the four documented release-gate stop reasons, including the missing-keystore and no-active-signer messages |
| `tests/emulator-matrix.sh` | Rewritten — see 6.6 |
| `tests/hardware-regression.sh`, `tests/soak.sh` | Version assertion relaxed from a pinned `versionName=1.2.1` to `versionCode >= 2`; the before/after production-install metadata `cmp` is the proof that production is untouched. `mkdir -p` for re-runs |
| `tests/device-edge.sh` | `mkdir -p` for re-runs |

### 6.4 Privacy and history audit

Private identifiers were removed from the current tree: the TV's wireless ADB
endpoint from `docs/launcher-phase4.md` and `docs/launcher-phase5.md`, and the
local emulator serial from `docs/android-compatibility.md`.

The **complete ancestry** of `development/launcher-stability` was then audited.
Findings, all verified directly against the object database:

| Finding | Evidence |
| --- | --- |
| The TV's wireless ADB endpoint is present in the committed tree of **10 of the 30** commits not on `main` | introduced in `2c74023`, removed in `8e639bf`; it therefore survives in the ancestry |
| Two further commits contain the local emulator serial `[REDACTED]` | reported separately from the endpoint |
| `main`, `v1.2.0` and `v1.2.1` trees never contained either value | `git grep` on each tree |
| The remote has only `refs/heads/main`, `refs/tags/v1.2.0` and `refs/tags/v1.2.1` | `git ls-remote`; the development branch was never published |
| No keystore, private key, password, credential, APK, log, trace or evidence directory was ever tracked in any commit | full-history scan |
| Commits 22–34 use the placeholder identity `YOUR_GITHUB_NAME <YOUR_GITHUB_EMAIL>` | `git log` author fields; not a leak, but not release-quality |

Because the endpoint exists only in an *unpublished* branch, pushing that branch
would be the first time it became public. Rewriting history was rejected as
riskier than leaving an unpublished branch behind. `docs/publication.md` was
rewritten so that publication uses a **new forward-only lineage branched from
`origin/main`** carrying the verified tree as a single commit; the development
branch stays local. The publication guide also discloses the history endpoint
above and gives the TV's wireless-debugging rotation steps, the
screenshot-metadata disclosure (the three public screenshots in `docs/images/`
show the installed app inventory, region and capture timestamp — no credentials,
addresses or keys) and the placeholder commit identity.

### 6.5 CI and ignore rules

`.github/workflows/verify.yml` was rewritten with actions pinned by commit SHA,
`permissions: contents: read`, the signing-policy and version-consistency jobs
added, and no publish, tag or release job and no secret. `.gitignore` now covers
signing material and local secrets.

### 6.6 Emulator harness correction

The Phase 5 and first Phase 6 emulator runs reported a **passing** navigation
smoke. The result was not trustworthy, and the root causes are worth recording:

1. **The launcher has no touch handling at all.** It is a custom `Canvas` view
   whose only input path is `dispatchHoverEvent` (accessibility hover) and D-pad
   key events. `adb shell input tap` is therefore a no-op, so any tap-based
   navigation cannot work — including the harness's taps on the tab bar.
2. **The selected tab index persists across screens.** `state.nav` changes only in
   `FocusController.moveHome` while `zone == 0`, so a fixed blind key sequence
   drifts after the first screen. The API 29 run never opened Search and left the
   system Wi-Fi settings panel in the foreground; that run's screenshot shows the
   system settings panel, not the launcher.
3. **Screen transitions are animated**, so a fixed sleep of 0.6 s captured the
   previous screen where 0.9 s worked.
4. **`am start -W` is unreliable** on a freshly booted software-rendered emulator:
   it reports `Status: timeout` when the activity is up but has not yet reported a
   fully-drawn frame.
5. **The system Home resolution settles about two seconds after
   `sys.boot_completed`.** A baseline captured immediately records the AOSP
   `FallbackHome` → system TV launcher provisioning transition, not a change made
   by Nava TV. This is what produced the Phase 6 default-Home mismatch; the same
   transition is present in the preserved earlier run.
6. **`grep … | head -1` sends `SIGPIPE` to `grep`** when `head` closes the pipe
   early, which under `set -e` with `pipefail` aborted the harness with status 141
   on a large tree.

The key model was re-derived from source rather than guessed: `LauncherState`
defaults to `zone=2, nav=0, row=2, key=0, caps=false, keyboardMode=0`;
`LauncherRules.clamp(value, max) = max(0, min(value, max))`; opening tab *N* is
UP×2, LEFT×3, RIGHT×N, CENTER; the on-screen keyboard rows are
`{"1234567890", "qwertyuiop", "asdfghjkl@", "zxcvbnm-_."}` indexed by `row-1`, so
row 2 plus key 5 types `y`, whose accessibility label is `Search query, y`
(`LauncherSemantics.java:100`).

The corrected harness sends key events one at a time with a settle interval,
restarts the process before each section so the tab index cannot drift, polls the
accessibility tree for the expected screen (60 × 0.25 s) instead of sleeping,
asserts that the dumped tree belongs to the launcher package with an `awk`
first-match extraction and no pipe, confirms launch through the
`Nava TV launcher` content description instead of trusting `am start -W`, and
waits for two consecutive identical Home resolutions before taking the baseline.
The production-package candidate path (`NAVA_TEST_PACKAGE` /
`NAVA_TEST_COMPONENT`) uses the same helpers.

## 7. Verification report

### 7.1 Automated suites

| Suite | Result |
| --- | --- |
| `tests/ci-toolchain.sh` | PASS — pinned Zulu JDK 21.0.6 verified |
| `tests/unit.sh` | PASS — 34 `LauncherRules` assertions, architecture rules |
| `tests/preferences-store.sh` | PASS |
| `tests/version-consistency.sh` | PASS — 11/11 |
| `tests/api-lint.sh` | PASS — 0 findings |
| `tests/ci-visual-fixtures.sh` | PASS |
| `tests/signing-policy.sh` | PASS — 24 passed, 0 failed |
| `tests/build-isolation.sh` | PASS |
| `tests/visual-parity.sh` (Phase 6 capture A vs B) | PASS — all ten pairs `0 (0)` |
| `tests/visual-parity.sh` (Phase 4 baseline vs Phase 6) | 8 pairs `0 (0)`; 2 settings pairs differ — fully attributed in 7.4 |

Release boundary, re-verified after the `build.sh` restructure:

| Command | Result |
| --- | --- |
| `./build.sh --release` | Fails closed in ~5 ms with *"No active production signer is authorized in release-signers.txt…"*, with and without the keystore environment variables set; no `build/nava-tv.apk` is produced |
| `./build.sh --dev` | Succeeds; debuggable, `tv.nava.home.dev` |
| `./build.sh --release-dev` | Succeeds; not debuggable, `tv.nava.home.dev` (asserted in `tests/build-isolation.sh`) |

### 7.2 Physical device (StarSat 4K TV, API 34)

The isolated `tv.nava.home.dev` release-dev candidate 1.3.0/code 3 was installed
(APK SHA-256 `21ddef5d5bab3172ff7465d49be734be1d1c30bdfcdc71f191c500910355f559`).
Production `tv.nava.home` stayed at v1.2.1/code 2, stayed the default Home, and its
before/after metadata compared identical.

| Run | Result |
| --- | --- |
| `tests/hardware-regression.sh` | PASS — no Nava TV crash or ANR; production Home and the CleanYourTV fallback verified |
| `tests/android-instrumentation.sh` | PASS — 9 instrumented cases |
| `tests/soak.sh 300 180` | PASS — *"no Nava TV crash/ANR, default Home and production metadata unchanged"* |
| `tests/device-edge.sh` | PASS — requires the debuggable dev APK for `run-as`; it was installed for the run, the release-dev candidate reinstalled afterwards, and production re-verified untouched |
| `tests/architecture-benchmark.sh` | Measured — see 7.3 |
| Visual capture (two independent sets) | Ten pairs, `0 (0)` between the two sets |

### 7.3 Performance against the Phase 5 gates

Gates are regression-only against Phase 5; Home frame-time and sub-1% jank were
treated as goals, not blockers.

| Metric | Phase 5 reference | Phase 6 result | Verdict |
| --- | --- | --- | --- |
| Cold first display (median) | 324 ms (320, 324, 343) | 328 ms (322, 327, 328, 331, 362) | Inside the 324–332 ms band |
| Fully drawn (median) | 489 ms (467, 489, 556) | 483 ms (474, 476, 483, 495, 564) | Comparable; one 564 ms outlier against Phase 5's 556 ms |
| Home frame-time P95 | 23 ms | 31 / 23 / 27 ms | Comparable |
| Search frame-time P95 | 23 ms | 24 / 23 / 23 ms | Comparable |
| Quick Settings frame-time P95 | 26 ms | 26 / 26 / 26 ms | Comparable |
| Input-to-present P95, Home | ~49 ms | 49.05 / 48.85 / 49.03 ms | At the gate edge, unchanged from Phase 5 |
| Input-to-present P95, Search | ~48 ms (46.2–48.7) | 48.73 / 48.72 / 48.70 ms | Comparable |
| Input-to-present P95, Quick Settings | ~48 ms (48.0–48.3) | 48.30 / 47.83 / 48.14 ms | Comparable |
| Home `dumpsys meminfo` PSS | 37.2–42.6 MiB | 46.2–47.2 MiB (46,602–47,214 KB) | Not an application regression — see 7.3.1 |

A repeat benchmark run reproduced the memory figures (PSS 46,243 / 46,603 /
46,908 KB), so the samples are stable rather than noisy.

#### 7.3.1 Memory attribution

The Phase 6 Home PSS is 5,200 KB above the Phase 5 matched sample while its RSS is
2,936 KB **below** it. Per-category PSS (KiB), Phase 5 matched Home (accessibility
disabled) versus Phase 6 Home run 3:

| Category | Phase 5 PSS | Phase 6 PSS | Δ PSS | Phase 5 RSS | Phase 6 RSS |
| --- | --- | --- | --- | --- | --- |
| Java heap | 1,376 | 1,368 | −8 | 15,068 | 12,996 |
| Dalvik heap | 908 | 946 | +38 | — | — |
| Native heap | 19,565 | 19,619 | +54 | 20,408 | 20,296 |
| `.so mmap` | 5,584 | 8,314 | +2,730 | 45,476 | 45,112 |
| `.apk mmap` | 11,939 | 13,010 | +1,071 | 24,296 | 24,620 |
| `.jar mmap` | 659 | 1,075 | +416 | 22,804 | 22,416 |
| `.dex mmap` | 129 | 151 | +22 | 832 | 828 |
| `.ttf mmap` | 455 | 659 | +204 | 896 | 884 |
| **TOTAL PSS** | **42,014** | **47,214** | **+5,200** | **143,960** | **141,024** |

`Graphics` is 0 in both. Everything the application owns — Java heap, native heap,
private dirty and private clean — is flat or lower; private dirty plus private
clean grew by only 848 KB. The whole increase is shared file-backed attribution,
and the decisive number is `.so mmap`: its **RSS fell** by 364 KB while its PSS
rose by 2,730 KB. The same resident native pages are divided among fewer sharers,
which raises this process's proportional share without the process touching more
memory.

Two further facts rule out an application regression:

- A fresh process measured after the benchmark session reported PSS 40,737 KB
  (39.8 MiB) — inside the Phase 5 band of 37.2–42.6 MiB.
- The source is otherwise byte-identical to the Phase 5 base:
  `git diff 2ac4f1b HEAD -- src/ res/ res-dev/ assets/` touches one file,
  `RenderEngine.java`, with 3 insertions and 3 deletions, all three being the
  version string. The only manifest difference is the version attribute.

Recorded as an attribution artifact of shared file-backed pages, not gated.

### 7.4 Visual results

| Comparison | Result |
| --- | --- |
| Phase 6 capture A vs capture B (ten pairs) | `0 (0)` on all ten |
| Phase 4 baseline vs Phase 6 (ten pairs) | `0 (0)` on eight pairs |

The two remaining pairs are `original-settings` (AE 654.526, 0.000316 of pixels)
and `alternate-settings` (AE 574.297, 0.000277). Their residual was localized with
ImageMagick connected components on the masked images, so it is exactly what the
gate counts:

- **The version string.** `65x15 px` at `+1425+835`, area 921 px — the settings
  footer `1.2.1` → `1.3.0`. This is the intended change.
- **The Sound readout.** `22x15 px` at `+1792+836`, area 214 px, plus the
  anti-aliased fill edge of the volume bar — the TV's volume level was 0 at the
  Phase 4 capture and 20 at the Phase 6 capture. This is a device state
  difference at capture time, not a rendering change.
- **Four 9x14 px fragments** (80–96 px each) at the panel seams, where background
  content behind the translucent panel differs slightly between the two capture
  sessions.

The version row inside the masked region (`rectangle 1335,40 1880,181`) is
excluded by the mask, and the clock, which also changed between captures, is
inside that same mask. No geometry, spacing, opacity or colour channel outside
the version text moved: the remaining bounding box is confined to the version
line, the sound row and the seam fragments listed above.

### 7.5 Compatibility matrix

| Android version | Evidence | Status |
| --- | --- | --- |
| Android 8.0, API 26 | Official Android TV x86 image revision 14, `tv_1080p` | PASS — 11 Home nodes, 16 Quick Settings nodes, Store, typed Search query, Quick Settings, force-stop/relaunch; no Nava TV crash or ANR; screenshots inspected |
| Android 8.1–9, API 27–28 | Source review of the `Canvas` fallback and Java API floor | Runtime untested |
| Android 10, API 29 | Official Android TV x86 image revision 3, `tv_1080p` | PASS — 15 Home nodes, 16 Quick Settings nodes, same screens; default Home unchanged; screenshots inspected |
| Android 11–12L, API 30–32 | Source review of package visibility and legacy receiver registration | Runtime untested |
| Android 13, API 33 | AOSP TV x86 image revision 5, `tv_1080p` | PASS — 15 Home nodes, 16 Quick Settings nodes, same screens; the production-package candidate (`tv.nava.home`, disposable key, not debuggable) passed the same smoke |
| Android 14, API 34 | Phase 3–6 release-dev on the reference StarSat 4K TV | PASS — instrumented accessibility, focus, action dispatch, recreation and reduced-motion tests; soak, stress and matched benchmarks |
| Android 15 and later | No device run or target-SDK migration | Runtime untested |

Universal compatibility is **not** claimed. API 27–28, API 30–32, every Android 15+
runtime and every physical TV model other than the reference StarSat remain
unverified.

### 7.6 Release readiness

Completed preparation:

- Version metadata, documentation set, CI and ignore rules.
- Signing policy, its 24-case regression matrix, the artifact verifier and the
  version-consistency gate.
- Offline suites, the physical device chain, the emulator matrix (API 26/29/33)
  and the production-package candidate smoke.
- Privacy redaction, the full history audit and the publication guide rewritten
  for a clean forward-only lineage.

Release blockers and owner-only tasks, in order:

1. Generate a production signing key outside the repository
   (`docs/signing-key-backup.md`) and back it up. No production key exists in this
   workspace.
2. Record its fingerprint as the single `active` line in `release-signers.txt` and
   commit it.
3. `./build.sh --release`, then `./tests/release-artifact-check.sh build/nava-tv.apk`
   and `sha256sum`.
4. Create the clean publication branch from `origin/main` carrying the verified
   tree, push it, merge to `main`, tag `v1.3.0` and publish the GitHub release —
   exactly as written in `docs/publication.md`.
5. Rotate the TV's wireless debugging access, per `docs/publication.md` section 9.

The 1.3.0 release uses a new production certificate, so a user upgrading from 1.2.1
must `adb uninstall tv.nava.home` before installing; that erases local preferences
and favorites, and the default Home assignment must be reapplied.

### 7.7 Known limitations

- The production manifest declares no app icon and no banner, so Android TV
  presentation is not claimed to be ready; the development build has an icon only.
- On Android 8.x the focused hero icon may not show its drop shadow.
- Human TalkBack speech and gesture interaction is **not** verified. Only the
  accessibility tree, the semantics and the focus behaviour are.
- Mobile compatibility is out of scope: the interface is designed for a D-pad
  remote and is unusable on a phone.
- API 27–28, 30–32 and 15+ runtimes and non-reference physical TVs are untested.
- The unpublished development branch's history contains one private ADB endpoint;
  publication must use the clean lineage described in `docs/publication.md`.
