# Phase 3 architecture

The shipped Nava TV design is the visual contract. The work in this branch preserves layouts, colors, fonts, artwork, focus geometry, keyboard, animation timings and existing remote actions.

Before Phase 3, MainActivity owns package broadcasts and discovery, preferences, navigation, input dispatch, wallpaper generation, drawing, animations, cache lifetimes and Android services. Most responsibilities live in a single nested View.

## Extraction sequence

1. Preserve and verify the staged Phase 2.5 build mode. Record identical screen paths on the installed Dev build before changing it.
2. Isolate app discovery, preference schema and Android integrations. Keep callbacks on the main thread and retain stable package identity when rebuilding snapshots.
3. Move screen and focus state out of the rendering implementation. Keep existing input commands and timing. Run JVM and activity regressions.
4. Separate Canvas drawing, caches, theme and animation ownership. Reuse existing coordinates and rendering commands. Verify screenshots and repeat hardware measurements.

## Dependency map

```text
Android lifecycle → MainActivity
MainActivity → AppRepository, PreferencesStore, AppLaunchController
MainActivity → RenderEngine
RenderEngine → LauncherState, FocusController, SearchEngine
RenderEngine → ThemeManager, AnimationEngine, BitmapCache
RenderEngine → screen renderers
RenderEngine → AudioController, NetworkMonitor
SearchEngine / FocusController / PreferencesStore → LauncherRules
```

The activity owns publication of app snapshots and lifecycle coordination. The view keeps Android input and rendering on its UI thread. Android service lookups remain outside drawing. No production launcher assignment, signing key, or display override is changed.

## Implemented boundaries and directory layout

```text
src/tv/nava/home/
  MainActivity.java                  Android lifecycle, catalog publication and saved selection
  AppRepository.java                 worker-owned discovery, package observation and immutable deliveries
  LauncherState.java                typed screens, focus positions, stable identity restoration
  FocusController.java              Android-free D-pad transitions
  SearchEngine.java                 cached result snapshot and result identity restoration
  PreferencesStore.java             original keys, typed reads and safe defaults
  RenderEngine.java                  Canvas host, input actions and screen-specific rendering
  ThemeManager.java                  current palette and background decoding/creation
  AnimationEngine.java              focus easing, scroll animation and reduced-motion policy
  BitmapCache.java                   bounded tile and transient wallpaper/backdrop ownership
  DesignTokens.java                  shared existing dimensions, typography and focus/motion constants
  AppLaunchController.java           primary/fallback Android intent dispatch
  AudioController.java               guarded media-volume operations
  NetworkMonitor.java                guarded connectivity queries
tests/
  ArchitectureRulesTest.java        state, focus, search and identity regressions
  PreferencesStoreTest.java         persisted schema and malformed-store regressions
  architecture-benchmark.sh         release-dev physical-TV timing
  visual-parity.sh                   repeatable screenshot comparison
  instrumentation/                  Android integration regressions
```

MainActivity went from 1,489 to 140 lines. HomeScreen, AppsScreen, SearchScreen and QuickSettingsScreen are private components inside RenderEngine so they share one Canvas and its drawing primitives without a public bidirectional dependency. They are still in one file. The state and stable app identities provide an accessibility integration boundary; virtual nodes and TalkBack traversal were not implemented or tested in this preservation phase. Selection restoration continues to save the Home package identity without changing the existing screen reopening behavior.

## Visual verification

Captured ten before/after pairs on StarSat at the existing 1920 × 1080 override. For each appearance the same app, Store position, Search query, settings focus and clock preview were captured after a fresh start and settled input. The original theme was restored after the capture sequence. ImageMagick's absolute pixel-error count was **zero for all ten pairs** outside the clock rectangles masked by `tests/visual-parity.sh`. These are static-screen comparisons. Input and reduced-motion tests supplement them without asserting that every animation frame was pixel-identical.

An initial capture sequence entered Android’s Wi-Fi UI and was discarded. The retained sequence used a fresh launcher process for each screen. The screenshots, comparison output and local capture recipe are under `~/nava-tv-phase3`.

## Release-dev performance

The supplied Phase 2.5 reference was 329 ms cold, 48,051 KiB Home PSS, 1/268 janky frames, and frame P50/P95/P99 21/21/23 ms. No Phase 2.5 report was found in this checkout. The available build changes were staged, so they were preserved separately as `b42dd55`. The installed APK was archived before replacement.

The table below compares freshly reinstalled copies of that archived APK and the Phase 3 APK, with the same development signer and package, non-debuggable DEX release builds, the Android ART `verify` status with reason `install`, the same Light appearance, bundled wallpaper and unchanged 1080p override. The first pre-reinstall comparison used `run-from-apk` and was excluded. Tests used five confirmed cold launches and three interleaved batches per surface. Each Search batch delivered 199 synthetic key interactions. Percentile ranges are from separate package gfxinfo reports, not pooled percentiles.

| Metric | Phase 2.5 build replay | Phase 3 |
| --- | --- | --- |
| First displayed frame | 317 ms median, 308–363 ms | 340 ms median, 324–380 ms |
| Fully drawn with populated catalog | 537 ms median, 511–582 ms | 520 ms median, 484–589 ms |
| Home TOTAL PSS | 39,595–40,060 KiB | 39,097–39,701 KiB |
| Home jank and P50/P95/P99 | 3/68; 21–22 / 22–31 / 28–32 ms | 3/59; 21–22 / 22–25 / 22–28 ms |
| Quick Settings jank and P95 | 3/44; 26–28 ms | 3/41; 26 ms |
| Search jank and P50/P95/P99 | 8/235; 23–27 / 23–38 / 23–77 ms | 3/154; 23 / 23 / 23–24 ms |
| Aggregate jank across measured surfaces | 14/347 (4.03%) | 9/254 (3.54%) |

Cold first display moved 23 ms later at the median, with overlapping samples, while fully drawn moved 17 ms earlier. Home PSS and P95 met the Phase 3 budgets on this device. Quick Settings P95 reached 26 ms; no surface met the sub-1% jank target in this replay. Every short Home and Settings batch had exactly one Android-reported janky frame on both builds. The first batch on each surface attributed its single frame to slow draw-command issue on both binaries, with zero slow UI-thread or bitmap-upload frames in those batches. The supplied 268-frame reference is from a different workload, so it is not a substitute for the matched replay. The baseline's third Search batch had higher frame counts, input latency and P95 than its other two batches; it was retained. The sampled event logs contained no Nava TV crashes or ANRs.

## Tests executed

- Java regression suite: all 34 previous assertions and the new typed state, stable identity, grid, held navigation, and Search cases passed.
- Preferences suite: existing types, malformed values and store recreation passed.
- Build isolation: both development variants have their expected debug status, same dev signer and no Home role. The missing and mismatched release signing cases correctly rejected the build.
- Device instrumentation on release-dev: unavailable activity, injected reduced-motion policy, empty catalog, and rapid or held D-pad input passed.
- Physical TV package fixture: malformed debug-only preferences recovered on cold launch. The fixture appeared and disappeared from Search in a single process. Original development preference files were restored.
- Hardware capture and bench: ten screenshot pairs passed the masked comparison. All before/after benchmark batches completed; no Nava TV crash or ANR was logged by these runs.

## Recovery and remaining work

The production signer was not required and no Home assignment or resolution changed. The prior dev APK is `~/nava-tv-phase3/before-release-dev.apk`. It was reinstalled successfully during the matched comparison using `adb -s "$TV_SERIAL" install -r <archived-dev-apk>` with the same package and signer. This rollback leaves production and its data in place.

Keep the official UI as the design baseline. Future maintenance can move the remaining platform action handlers out of RenderEngine, add virtual accessibility nodes and verify OEM/API 26–33 runtime behavior. Treat the startup and rendering figures as StarSat results only. No separate UI redesign is planned.
