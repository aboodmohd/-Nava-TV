# Phase 2 stability and performance validation

Development branch: `development/launcher-stability`. Baseline commit: `e421f64`. Device: Expressluck StarSat 4K TV, Android TV 14, 60 Hz, existing 1920 × 1080 WindowManager override. The development APK was installed as `tv.nava.home.dev` with its own certificate and preferences. Production v1.2.1 remained the default Home throughout.

## Stability changes and evidence

- **Grid focus.** The baseline moved right from the last tile of a Store row to the first tile of the next row. The development APK kept the same selection in an automated screenshot comparison. Vertical movement preserves the column where possible and clamps into a short final row.
- **Catalog updates.** Discovery runs serially off the UI thread. The last catalog remains available when the activity stops and resumes. Package broadcasts invalidate it, and updates preserve selected app identities across reorder and clamp missing entries. On the StarSat, a temporary Leanback app appeared in Search after installation and disappeared after removal without a development process restart.
- **Search.** The baseline showed unrelated streaming apps for `qwsa`. The development launcher showed an empty app-match state and a separately labeled web action. Matching ignores surrounding whitespace and case, and the four-row viewport scrolls through every match. YouTube search falls back to opening the installed app if its search intent is unavailable.
- **Preferences.** Valid keys and values retain their schema. Invalid types, invalid region indexes and malformed playlist URLs are given safe defaults at read time. Development-only malformed preference tests used cold recreation and verified the default region; the test restored the original files. IPTV is labeled URL storage without a player, and Power directs users to their TV remote.
- **Lifecycle and fallback.** Clock and volume callbacks follow visibility. Media, network and application launch paths handle missing services or targets, preview transitions are cleared when hidden, and held OK does not repeatedly activate a control. Search blur and Settings underlay caches are refreshed for screen entry, catalog changes, viewport changes, and other relevant state. Production package metadata was byte-compared before and after the hardware runner. Production Home and CleanYourTV were both launched successfully.

## Verified tests

| Test | Result |
| --- | --- |
| `tests/unit.sh` | 34 assertions passed, covering Store movement, 1,000 repeated directions, empty and reordered catalogs, all-match Search and result windows, preference types and playlist validation |
| `tests/build-isolation.sh` | Passed. Verified distinct dev package, label, icon, certificate and no Home filter. Missing and incorrect release keys were rejected |
| `tests/hardware-regression.sh` | Passed on StarSat. Five confirmed cold launches, three navigation measurements, screenshot assertion at the Store edge, and production and fallback verification. The sampled Android event logs contained no Nava TV crash or ANR |
| `tests/device-edge.sh` | Cold recreation with malformed development preferences and foreground Search package install/removal exercised. Original development preferences restored; production preferences were not accessed |
| Developer instrumentation | Android reported `INSTRUMENTATION_CODE: -1` after all three scenarios passed: an unavailable activity, reduced-motion snapping through a test-injected policy, and an injected empty catalog under held and rapid D-pad input. System animation settings were untouched |

Shell syntax and Git whitespace checks also passed. API 26–33, a full TV reboot, TalkBack and extended soak runs were outside these tests.

## Performance

Cold timing uses `am start -W` TotalTime with the target process absent. Rendering uses Android package `gfxinfo` after reset, with 10 Right and 10 Left Home presses, Search typing, and opening Quick Settings. Frame percentiles below are per-run summaries, not pooled percentiles. The replay starts on the same hardware and viewport but compares the installed production Home in its existing Dark appearance with a debuggable development activity in Light appearance. Android launch policy, artwork, runtime compilation, and memory sampling times can affect the results. Device input timestamps measure from app handling to presentation and exclude physical remote and Android input-dispatch latency.

| Measure | Original production baseline | Production replay | Phase 2 Dev |
| --- | --- | --- | --- |
| Cold first displayed frame | 553 ms median, 545–642 ms (5) | 613 ms median, 588–658 ms (3) | 711 ms median, 690–730 ms (5) |
| Rendered and janky frames | 88 / 10 (11.36%) | 215 / 17 (7.91%, 3 runs) | 204 / 16 (7.84%, 3 runs) |
| Frame P50 / P95 | 40 / 69 ms | 36–42 / 57 ms | 38 / 44–57 ms |
| Input-to-presentation P50 / P95 | 65.19 / 119.31 ms (35 samples) | 65.29 / 81.89 ms (96 samples) | 64.18 / 76.15 ms (112 samples) |
| Home PSS | 33,949 KiB in the startup snapshot | 36,855–37,067 KiB | 55,703–57,119 KiB |
| Quick Settings PSS after Search | 50,316 KiB | 44,292–45,981 KiB | 43,482–43,730 KiB |

Development `Fully drawn` reports included 1,297, 1,344 and 1,294 ms from three observed launches. These include async catalog and wallpaper availability and are different from first displayed frame. The CPU samples near launch included app initialization; the last idle sample was 0% on each of the three runs. Sampled navigation intervals varied with key input and screenshots.

The first development iteration before graphics cache work had 47 janky frames among 243 (19.34%), a per-run P95 of 81–250 ms and 1,010 ms median cold display over five launches. Its Perfetto trace contained 100 Android draw slices, meaning the mean and max UI recording times of 14.63 and 43.97 ms were measured over those 100 calls. RenderThread drawing averaged 12.86 ms and reached 78.72 ms; GPU-completion waits averaged 8.01 ms. This pointed to UI drawing and RenderThread work, alongside GPU waits. The compositor workload was reduced by reusing tile rasters, caching hero commands and the Settings underlay, and converting repeated full-screen Search blur into a small prefiltered image. Wallpaper decode and catalog work moved off the UI thread, and Settings no longer queries network state while drawing. See [Perfetto system tracing](https://perfetto.dev/docs/getting-started/system-tracing).

The first graphics-cache build exposed a 284.59 ms maximum Search backdrop slice in a separate Perfetto run. After removing the per-pixel filter, the final trace recorded a 22.65 ms maximum across 29 Search backdrop calls. The final trace measured a 7.51 ms average for 94 Android view-recording slices and 8.09 ms for 94 RenderThread draw slices. Frame P99 in the three final workload runs was 65–69 ms, compared with 300 ms in each of the three preceding pixel-filter runs. The filtered upscale is visually softer at the cost of some backdrop detail.

The frame P95 range improved over the original baseline and reached the production replay P95 at its worst. Input-to-presentation P95 and Quick Settings PSS improved over the fresh replay. Cold startup and Home PSS regressed. Jank improved over the original baseline and was close to the production replay. The 553 ms cold-start, below-5% jank and below-33.3 ms P95 targets were **not met**. Repeat with equivalent signing/build characteristics and appearance before attributing the gap to an individual code change, then profile startup and first-use tile cache creation.

## Evidence and release constraints

Screenshots, raw timings, frame data and PSS samples are local under `~/nava-tv-phase2-complete`, with the matched replay under `~/nava-tv-phase2-production`. Fixture and instrumentation evidence is in the separate local Phase 2 evidence directories. The development APK is `build/dev/nava-tv-dev.apk`.

The production signing key remains unavailable to this workspace. Development tests, including malformed-data fixture writes, use isolated app data. Existing production data was kept in place. No default Home assignment was changed. No release was published and no changes were merged into `main`.
