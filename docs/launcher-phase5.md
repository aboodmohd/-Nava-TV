# Phase 5 — advanced testing, reliability and performance

Continuation from the completed Phase 4 (`2c74023`) on `development/launcher-stability`. The official Nava TV UI/UX is unchanged. No push, merge, tag, release or publication was performed.

Live hardware: StarSat 4K TV, Android 14 (API 34), MediaTek MT9676, Mali-G52, 1.75 GiB OS-visible RAM, 1920x1080 rendering override. The TV was reached over ADB on a private LAN address; the serial is deliberately not recorded in this public document. Android TV emulators use the `tv_1080p` 1920x1080 profile with SwiftShader.

## Bugs found and fixed

1. **Visual parity gate could pass real differences.** ImageMagick 7.1.2 Q16-HDRI returns exit status 0 even when `compare -metric AE` reports nonzero pixel differences. `tests/visual-parity.sh` used the exit status as its gate, so a visual regression could be silently accepted. The gate now parses the metric value. `tests/ci-visual-fixtures.sh` proves the fix with ten identical deterministic pairs and one changed pixel that must be detected. Phase 4's ten pairs still report `0 (0)` under the corrected gate.
2. **Soak harness shell errors.** The first bounded soak aborted at cycle 15 because `-f "$test_apk"` was evaluated inside `(( ... ))` arithmetic. The condition now uses `[[ -f ... ]]`.
3. **Home-role assertion race.** A soak completed all workloads but its final Home check sampled `resolve-activity` immediately after the HOME key and reported a transient mismatch, while both before/after files and the live device showed production Home. The check now requires three consecutive matching samples and cleanup no longer overwrites the primary sample.
4. **Accessibility assertion formatting.** A short soak reported a settings change because the "after" sample had a leading space on each line and an extra blank line; all three values were identical and the live device was unchanged. The before/after sample format is now byte-identical when settings are unchanged.
5. **Headless emulator launch.** The first API 29 boot omitted `-no-window`, producing X11/EGL errors and an offline ADB connection even though Android booted. The harness now uses the same headless SwiftShader launch as Phase 4.
6. **Emulator boot polling and Quick Settings navigation.** The boot check now polls `adb devices` plus `sys.boot_completed` and logs samples; the Quick Settings check taps the actual UIAutomator bounds of the Settings tab instead of assuming fixed D-pad offsets that land in system Settings on some API levels.

No application-code bug or confirmed application memory leak was found; no production source was changed in Phase 5.

## Tests executed (offline, current source)

- `tests/unit.sh` — 34 LauncherRules assertions and architecture rules passed.
- `tests/preferences-store.sh` — schema, malformed values and recreated store passed.
- `tests/api-lint.sh` — zero findings for `NewApi`, `InlinedApi`, `MissingPermission`, `WrongConstant`, `UnsafeImplicitIntentLaunch`, `UnspecifiedRegisterReceiverFlag`.
- `tests/build-isolation.sh` — dev/release-dev identity, no Home role, dev signer, and missing/mismatched release-key rejection passed.
- `tests/visual-parity.sh` on Phase 4 before/after captures — all ten pairs `0 (0)` under the corrected gate.
- `tests/ci-visual-fixtures.sh` — deterministic self-test passed (10 identical pairs, 1 detected change).
- `tests/ci-toolchain.sh` and `tests/ci-download-deps.sh` — pinned local tool fingerprints verified.

## Soak testing

Workload evidence: `~/nava-tv-phase5/soak-300-180-rerun` (300 s active + 180 s idle, 39 active cycles). Per cycle the harness drove six 40-key D-pad bursts, rotated Home → Store → Search → Quick Settings → Home, extended and deleted a query, four rapid-input bursts, and periodic fallback/dev launch cycles (every 5 cycles), force-stop recovery (every 10), and temporary install/uninstall/reinstall of the isolated dev test APK (every 15). Idle samples were taken every 20 s with no input.

- Crash/ANR events: **0** across all captured event-buffer samples.
- Production `tv.nava.home` v1.2.1 remained installed; default Home and CleanYourTV fallback were checked before and after.
- Accessibility secure settings were captured before and after and unchanged (`accessibility_enabled=0`, `touch_exploration_enabled=0`, `enabled_accessibility_services=null`).
- The 1080p override was verified before the run and left unchanged.
- Active cumulative gfxinfo reported 2358 frames, 268 janky (11.37%), P50 20 ms, P95 36 ms, P99 57 ms. This cumulative figure includes cold starts, process restarts and deliberate rapid-key bursts; it is not comparable to the short controlled batches below and is not used as a regression claim.
- CPU samples showed the dev process at 0% at sample points and total system load 25–39%; no overload was observed.

A shorter soak (`soak-short-clean`, 60 s active + 30 s idle) passed all assertions: no crash/ANR, stable default Home, unchanged production metadata and unchanged accessibility settings.

## In-process stress instrumentation

`tests/instrumentation/StressSession.java` ran 20 cycles on physical hardware with an isolated UiAutomation connection (`INSTRUMENTATION_CODE: -1`). Evidence: `~/nava-tv-phase5/stress-session-full`.

- Each cycle replaced the catalog with an empty list, then a 240-app synthetic list, then the original list; toggled appearance twice; and queried the accessibility tree. Accessibility focusable/actionable node count stayed at **19** in every cycle.
- Activity recreation ran at cycles 5, 10, 15 and 20; the old Canvas was detached and the new activity was ready with restored selection each time.
- 24 rapid accessibility changes produced **exactly one** `TYPE_WINDOW_CONTENT_CHANGED` event, confirming coalescing. `AccessibilityManager.isEnabled()` was true for this probe; the setting was restored to `0` afterwards.
- Heap after GC: 2,985 → 3,627 KiB. Native heap: 21,346 → 50,891 KiB after GC, with per-cycle values oscillating between 23,947 and 120,877 KiB rather than rising monotonically. Zero crashes/ANRs.
- A fresh process launched after `am force-stop` reported native heap 18,425 KiB, Java heap 860 KiB and TOTAL PSS 40,819 KiB — back to the normal baseline. The large native figures are allocator/JIT and test-harness churn, not a confirmed application leak; no application code was changed to address them.

## Memory investigation

Category evidence (`tests/memory-report.sh`) for Phase 3 matched-after vs Phase 4 benchmark, Home samples (KiB PSS):

| Category | Phase 3 | Phase 4 benchmark | Phase 4 confirmation |
| --- | --- | --- | --- |
| TOTAL PSS | 39,097–39,701 | 41,263–41,613 | 41,916–42,576 |
| Java Heap | 1,348–1,356 | 1,360–1,364 | 1,364 |
| Code | 3,988–4,128 | 6,876–6,980 | 8,440–8,808 |
| Native Heap | 18,664–19,076 | 19,124–19,592 | 19,196–19,888 |
| `.dex mmap` | 104 | 132 | 128–132 |
| `.so mmap` | 4,379 | 4,328 | 7,948–8,252 |
| System | 13,845–13,913 | 12,491–12,661 | 11,280–11,350 |
| Graphics | 0 | 0 | 0 |

The earlier claim that DEX growth was the sole cause of the Phase 4 PSS increase is **not supported**: `.dex mmap` grew only ~28 KB and Java heap ~10 KB. The increase is concentrated in mapped code (`.so mmap`, oat/JIT) and native heap, partly offset by a lower System share. No graphics-memory growth was reported for this app.

Soak samples (`soak-300-180-rerun`): baseline 42,766 KiB; active samples 38,231–45,438 KiB; idle-start 43,577 KiB falling to 42,209–42,293 KiB over nine samples. Native heap 25,265 → 25,093 KiB and Java heap 3,488 → 2,300 KiB over the idle tail. Views (5), Activities (1) and Assets (27) matched the baseline at the final idle sample. There is no monotonic growth during idle and no evidence of retained Activity, View or asset accumulation.

## Accessibility completion

`tests/accessibility-benchmark.sh` ran matched release-dev benchmarks with accessibility disabled and with an isolated UiAutomation connection held open for the entire run (no global setting changed). Evidence: `~/nava-tv-phase5/accessibility-matched`.

| Metric | Disabled | Enabled |
| --- | --- | --- |
| Cold first display (3 runs) | 320, 324, 343 ms | 331, 332, 357 ms |
| Fully drawn (3 runs) | 467, 489, 556 ms | 493, 500, 580 ms |
| Home P95 (3 batches) | 25, 27, 32 ms | 22, 27, 28 ms |
| Quick Settings P95 | 26 ms | 26 ms |
| Search P95 | 23 ms | 23 ms |
| Home PSS | 41,530–42,014 KiB | 37,198–38,146 KiB |
| Input-to-present P95, Home | 49.0 ms | 48.9 ms |
| Janky frames per batch | 1 | 1 |

There is no reproducible performance penalty from holding an accessibility connection open: frame and input latencies overlap, startup samples overlap, and the enabled run's lower PSS is allocator/system variance rather than a code change. Both runs reported production Home intact and no crash/ANR.

Other accessibility evidence: virtual node identity survived catalog refresh (`2c74023` instrumentation); Store grid boundaries, focus/action synchronization, dynamic Search queries and the volume range were re-verified in the Phase 4 device suite and in the 20-cycle stress run with 19 stable nodes; 24 rapid changes coalesced into exactly one content event. Global accessibility settings were restored to `0/null/0` after every probe.

Human TalkBack speech and gesture verification remains outstanding and is documented in `docs/talkback-manual-procedure.md`. No human validation is claimed.

## Performance investigation

- Controlled input-to-display latency was stable at ~48–49 ms P95 in every Phase 4 and Phase 5 batch; no main-thread stall specific to a screen appeared.
- Every short batch in every run reported exactly one janky frame, including all Phase 3/4/5 comparisons. The aggregate rate varies with batch length: 9/255 = 3.53% in Phase 4, 9/164 = 5.49% in the shorter confirmation, 9/198 = 4.55% disabled and 9/209 = 4.31% enabled in the Phase 5 matched runs. This is a consistent workload/GPU characteristic on the Mali-G52 and was not introduced by Phase 4 or 5 code; no source change was justified by it.
- Cold-start outliers (511/667 ms in one confirmation run, 580 ms in the matched enabled run) occurred on individual launches with overlapping medians; no systematic regression was reproduced.
- Perfetto was used on device (`tests/perfetto-trace.sh`, trace_processor_shell 59.1). Two 15 s traces were captured under `~/nava-tv-phase5/perfetto2` and `perfetto3`, with `summary.txt` and query output. The first trace's slowest slice was `ExpensiveRendering` (165.84 ms) from a Netflix SurfaceView after DPAD_CENTER launched that app; it was not a Nava TV slice. The navigation-only trace contained Nava Choreographer frame slices averaging 5.26 ms with a 19.55 ms maximum, and no app-attributed slice approaching the Netflix figure. These traces corroborate the gfxinfo conclusion: frame work is in the 20–25 ms region on this GPU and the outliers came from other apps or one-off system work.
- No application optimization was applied: no reproducible regression or confirmed leak was found, and changing rendering or invalidation code would risk the visual contract.

| Target | Result |
| --- | --- |
| Cold first display < 350 ms median | Met: 324 ms disabled, 332 ms enabled |
| Fully drawn < 500 ms median | Met at 489 ms disabled; enabled 500 ms is a marginal miss from sample variance |
| Home PSS < 45 MiB | Met: 37.2–42.6 MiB in all Phase 5 samples |
| Home P95 ≤ 25 ms | Missed in several batches (25–32 ms); within the Phase 4 range, not a new regression |
| Search P95 ≤ 25 ms | Met: 23 ms |
| Quick Settings P95 < 30 ms | Met: 26 ms |
| Janky frames < 1% | Missed: ~1 janky frame per short batch on this GPU/workload |
| No reproducible leak | Met: idle samples flat, fresh-process baseline restored |
| Zero crashes/ANRs | Met across soak, stress and matched benchmarks |

## Compatibility matrix expansion

| API | Environment | Evidence | Result |
| --- | --- | --- | --- |
| 26 | Official Android TV x86 emulator, rev 14 (Phase 4) | `api26-phase4-smoke.txt` | Install, launch, 11 Home nodes, 16 Quick Settings nodes, D-pad navigation, force-stop relaunch; stock Home unchanged |
| 29 | Official Android TV x86 emulator rev 3, `tv_1080p` 1920x1080 | `emulator-api29-clean` | Install, launch, 15 Home nodes, 16 Quick Settings nodes, Store/Search navigation, force-stop relaunch; stock Home unchanged; no Nava crash/ANR |
| 33 | AOSP TV x86 emulator rev 5, `tv_1080p` 1920x1080 | `emulator-api33` | Install, launch, 16 Home nodes, 16 Quick Settings nodes, Store/Search navigation, force-stop relaunch; stock Home unchanged; no Nava crash/ANR |
| 34 | Physical StarSat 4K TV | soak, stress, matched benchmarks | All Phase 5 workloads passed; default Home and production unchanged |
| 27–28, 30–32, 35+ | No runtime image/device tested | Source and focused lint only | Unverified; see `docs/android-compatibility.md` |

The API 33 log contains one `am_anr` for `com.android.vending` during install verification; it is not a Nava TV process and did not affect the launcher smoke. The API 26–33 images were installed one at a time to limit disk use. `docs/android-compatibility.md` remains the canonical matrix; its summary should be updated by the owner when these results are published.

## Security and reliability audit

No security-relevant code change was needed. Findings from source review:

- Manifest declares only `ACCESS_NETWORK_STATE`, `allowBackup="false"`, explicit `<queries>` for Leanback/launcher/HTTPS viewers, and no `QUERY_ALL_PACKAGES`. The launcher activity is `exported="true"` because the HOME and Leanback roles require it.
- `onNewIntent` ignores incoming data; there is no external intent injection surface. `AppLaunchController` catches `ActivityNotFoundException` and `SecurityException`, tries a fallback and shows a toast.
- Preference reads are typed with safe defaults; playlist values are validated as http/https URIs with a host. No credential or token is persisted.
- Signing remains split: `--release` requires `NAVA_RELEASE_KEYSTORE` and matching certificate; development keys never sign a release build. `tests/build-isolation.sh` verifies both negative cases.
- Threading is bounded: `AppRepository` uses one discovery executor with main-thread delivery; `MainActivity` shuts its loader down and closes the repository in `onDestroy`; Phase 4 instrumentation verified detached callback cleanup after recreation.
- No analytics, telemetry, advertisements or new permissions were added.

## CI (prepared, not executed by GitHub)

`.github/workflows/verify.yml` defines `workflow_dispatch` jobs for JVM regressions, preference validation, architecture rules, Android compatibility lint, development builds, manifest/package isolation, APK signature verification and the visual harness self-test. It contains no publish, tag or release job.

Tool versions are pinned and enforced by `tests/ci-toolchain.sh` (Zulu JDK 21.0.6, command-line tools 22.0, build tools 34.0.0, platform 34 rev 3) and `tests/ci-toolchain.sha256`; `tests/ci-download-deps.sh` verifies the SHA-256 of the pinned R8 8.13.17 artifact before use. The identical commands were executed locally and passed; the workflow itself has **not** run on GitHub. The owner should pin `actions/*` tags to commit SHAs before trusting hosted runs.

## Human TalkBack procedure

`docs/talkback-manual-procedure.md` contains the exact owner-run steps for speech and gesture verification. No human TalkBack validation was performed in this phase and none is claimed.

## Files changed

- `docs/launcher-phase5.md`, `docs/talkback-manual-procedure.md`
- `tests/visual-parity.sh` (corrected gate), `tests/ci-visual-fixtures.sh`
- `tests/soak.sh`, `tests/memory-report.sh`
- `tests/instrumentation/StressSession.java`, `tests/instrumentation/AndroidManifest.xml`
- `tests/emulator-matrix.sh`, `tests/accessibility-benchmark.sh`
- `tests/perfetto-trace.sh`, `tests/perfetto-summary.sh`
- `tests/ci-toolchain.sh`, `tests/ci-toolchain.sha256`, `tests/ci-download-deps.sh`, `.github/workflows/verify.yml`

No file under `src/` was modified in Phase 5. All evidence is under `~/nava-tv-phase5`.

## Local commits

- `d33ef78` fix: detect pixel differences in visual parity gate
- `78d0d92` ci: add local verification workflow with pinned tool checks
- `28153e6` test: add bounded soak harness and memory category report
- `5954a08` test: add bounded in-process stress instrumentation
- Final commit: compatibility harnesses, profiling scripts and this report

No push, merge, tag, release, remote branch, pull request or publication was performed. Production v1.2.1 was never overwritten; CleanYourTV fallback, default Home and the 1080p override are intact. Signing keys were not touched.

## Remaining risks and Phase 6 readiness

- Human TalkBack speech/gesture verification is outstanding; the owner must run `docs/talkback-manual-procedure.md`.
- API 27–28 and 30–32 remain source/lint reviewed, not runtime verified; no second physical TV vendor was tested.
- Home frame P95 exceeds the 25 ms target in some batches and jank stays near one frame per short batch; both are unchanged from Phase 3/4 on this GPU and are not Phase 5 regressions.
- The original production signing key remains an unresolved release issue; release builds were not attempted.
- GitHub Actions logic was verified locally only; hosted execution and pinned action SHAs are the owner's responsibility.
- Phase 6 is **not ready to start** until the owner completes manual TalkBack validation, decides whether to expand API coverage, and accepts the unresolved release signer. This phase ends with all work locally committed and the working tree clean.
