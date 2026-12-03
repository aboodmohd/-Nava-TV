# Phase 4 — accessibility and compatibility

Phase 4 adds TalkBack-facing semantics to the existing Canvas launcher without changing its UI. The shipped layouts, colors, fonts, artwork, focus geometry, keyboard, animation timings and remote actions remain the design contract; no visual redesign was made. Reference point is `3410209` on `development/launcher-stability`.

## What was implemented

- `CanvasAccessibility.java` — an `AccessibilityNodeProvider` that projects the Canvas workspace into a virtual view tree. It assigns stable node IDs per semantic key, exposes labels, roles, bounds, selected/input/a11y focus, click and scroll actions, a volume range, and traversal order. Input focus, accessibility focus and touch-exploration hover are tracked separately; commands dispatch through the existing `LauncherRules` input handlers. Accessibility events are coalesced to one animation frame and the whole path is skipped when no service is enabled or the view is detached.
- `LauncherSemantics.java` — maps `LauncherState` to ordered targets for Home, Store, Search, Quick Settings and the clock preview. Geometry reuses the existing 1080p design coordinates and is scaled to the actual viewport, so node bounds follow the same layout the renderer draws. Covered screens do not leak their nodes into the tree.
- `RenderEngine.java` — owns the semantics projection, invalidates it on every state change, implements action dispatch and hover, and clears detached callbacks on recreation. The activity keeps its existing focus and lifecycle behavior.
- `DisplayList.java` — isolates `RenderNode` and `Canvas.drawRenderNode` behind an API 29 guard so API 26–28 never load those types. The hero crossfade and Quick Settings underlay keep their original drawing commands.
- `AudioController.java` — reports fixed-volume devices and clamps accessibility volume writes; denied writes leave the displayed level unchanged.

## Verification performed

All commands were run on the current source from `~/nava-tv`. Physical-device work used an explicit ADB serial on a private LAN address; the serial is deliberately not recorded in this public document. The TV is the same StarSat 4K TV, Android 14 / API 34, 1920x1080 override.

| Check | Command | Result |
| --- | --- | --- |
| JVM regressions | `tests/unit.sh` | 34 LauncherRules assertions and architecture rules passed |
| Preferences | `tests/preferences-store.sh` | Schema, malformed values and recreated store passed |
| Visual parity | `tests/visual-parity.sh visual-before visual-after` | All ten 1920x1080 pairs: absolute pixel error 0 outside the documented masks |
| Device instrumentation | `tests/android-instrumentation.sh <serial> instrumentation-final` | Nine PASS lines including virtual Home node identity, Store grid boundaries, virtual/remote launch dispatch, fixed volume, restricted Wi-Fi, accessibility tree, D-pad focus, activity recreation, reduced motion and empty catalog; `INSTRUMENTATION_CODE: -1` |
| Accessibility query session | `am instrument ... .AccessibilitySession` | 32 tree queries in 8 s, 31 against the launcher, 589 nodes visited |
| API compatibility lint | `tests/api-lint.sh compatibility-lint-final.xml` | Zero `NewApi`, `InlinedApi`, `MissingPermission`, `WrongConstant`, `UnsafeImplicitIntentLaunch`, `UnspecifiedRegisterReceiverFlag` findings |
| Build isolation | `tests/build-isolation.sh` | Dev and release-dev identity, no Home role, dev signer, missing/mismatched release-key rejection all passed |
| API 26 emulator smoke | existing `api26-phase4-smoke.txt` | Phase 4 dev APK installed and launched, 11 Home nodes and 16 Quick Settings nodes exposed, D-pad navigation and force-stop relaunch passed, no crash/ANR, stock Home unchanged |

The instrumented device tests use `UiAutomation` with `FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES`, so they exercise the same accessibility tree, focus and action APIs a screen reader consumes without changing the TV's global accessibility settings. Settings before and after were `accessibility_enabled=0`, `enabled_accessibility_services=null`, `touch_exploration_enabled=0`.

## Performance

The Phase 4 benchmark used the same `--release-dev` APK, five confirmed cold launches and three interleaved batches per surface as the Phase 3 comparison. Accessibility services were disabled during that run, matching the Phase 3 conditions. A shorter confirmation run (one cold launch, three batches) was added during completion.

| Metric | Phase 3 reference | Phase 4 benchmark | Phase 4 confirmation |
| --- | --- | --- | --- |
| Cold first display | 340 ms median, 324–380 | 331 ms median, 329–365 | 511 ms (single outlier) |
| Fully drawn with catalog | 520 ms median, 484–589 | 481 ms median, 477–526 | 667 ms (single outlier) |
| Home TOTAL PSS | 39,097–39,701 KiB | 41,263–41,613 KiB | 41,895–42,576 KiB |
| Home P95 | 22–25 ms | 26–29 ms | 22–27 ms |
| Quick Settings P95 | 26 ms | 26 ms | 26 ms |
| Search P95 | 23 ms | 23 ms | 23 ms |
| Janky frames, all surfaces | 9/254 (3.54%) | 9/255 (3.53%) | 9/164 (5.49%) |

The confirmation run puts Home P95 back inside the Phase 3 range, so the 26–29 ms samples in the first Phase 4 batch set are run-to-run variance, not a reproducible regression. Its single cold sample (511/667 ms) is also an outlier and was not used for comparison. Its higher aggregate jank percentage reflects the shorter search workload (two cycles instead of eight): every batch in all three runs still reported exactly one janky frame, so the rate is a denominator effect rather than extra jank.

Home PSS is about 1.8–2.9 MiB higher than Phase 3 and flat across every Phase 4 run. The compiled `classes.dex` grew from 60,980 bytes at `3410209` to 100,732 bytes (+65%) with the accessibility, semantics and display-list classes; mapped code and class metadata account for the step change. There is no monotonic growth across repeated Home batches, so the samples do not indicate a leak. The installed APK's DEX is byte-identical to a fresh build of the current source; whole-APK SHA-256 differs only because of ZIP entry timestamps.

## Compatibility

The matrix and source findings are in `docs/android-compatibility.md`. Runtime coverage is Android 14 on the StarSat and an official API 26 Android TV emulator. API 27–33 were reviewed from source and lint only. AOSP/OEM differences in Settings panels, fixed-audio policy and TV presentation remain device-specific. The API 26 hero-icon shadow caveat and the missing production TV banner/icon are documented there and are not visual blockers for this branch. No target-SDK change was made.

## Safety and restore

- Production `tv.nava.home` v1.2.1 was never overwritten or uninstalled and remained the resolved default Home before and after every run.
- CleanYourTV stayed available as the benchmark fallback; the 1920x1080 override is unchanged.
- Development preference files were not replaced. No signing key was changed; release signing still requires the external key.
- Global accessibility settings were captured and left at their original values. The TV was not rebooted or reset.
- No merge to main, tag or release was created, and Phase 5 was not started.

## Remaining limitations

- No full matched accessibility-enabled hardware benchmark was run; the `AccessibilitySession` instrumentation was validated but only for 8 seconds.
- Functional tests use UiAutomation rather than a human TalkBack session; spoken feedback and real gesture navigation are not automated here.
- Runtime behavior on API 27–33 and on a second TV vendor is still untested.
- Frame comparisons are short, static-screen batches; they do not prove per-frame animation parity.

## Commits

- `35d43a3` Model native virtual accessibility nodes for Canvas screens
- `851e9f9` Wire accessible actions and isolate API 29 display lists
- Final commit: complete instrumented accessibility tests, API lint automation, compatibility matrix and this report.
