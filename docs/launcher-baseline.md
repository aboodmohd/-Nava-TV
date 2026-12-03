# Launcher baseline and implementation plan

Baseline captured on December 2, 2026 from production Nava TV 1.2.1 at source commit `5a42e93`. The development branch is `development/launcher-stability`.

## Hardware and installed app

| Item | Observed |
| --- | --- |
| Device | Expressluck StarSat 4K TV, model `StarSat 4K TV`, device `sepolia` |
| Android | Android TV 14, API 34 |
| CPU | MediaTek MT9676, four cores reporting ARM part `0xd05` (Cortex-A55), CPU 0 maximum 1.68 GHz, 32-bit Android app ABI |
| Memory | 1,836,696 KiB reported by `/proc/meminfo`, about 1.75 GiB available to the OS |
| GPU | ARM Mali-G52, OpenGL ES 3.2 |
| Display | 3840 × 2160 physical panel at 60 Hz, existing 1920 × 1080 WindowManager override used for testing |
| Installed APK | `tv.nava.home`, version 1.2.1, code 2, min API 26, target API 34 |
| Home | `tv.nava.home/.MainActivity` resolved as the default; CleanYourTV's `com.gathin.tvhome/.MainActivity` also launched successfully |
| APK SHA-256 | `81a5d9661955e30c3559d31be0eb20fafba4f86c191d14628b31717ed5cd36f6` for both the installed APK and v1.2.1 GitHub asset |
| Signing certificate SHA-256 | `1ef208230398a610d7b404c68ca61177b7cb0f3b054f8b868ba51251953ccc10` for both APKs, verified with `apksigner` |

The original Nava TV keystore was absent from the fresh checkout and was not found in readable home-directory paths. Verifying the certificate confirms the two APKs are compatible, but does not establish that this workspace can sign an update. A clean invocation of the current build script would generate a fresh key under `build/` while retaining the production package ID. Keep the installed production app and its data intact. Give development builds their own application ID, data, APK output, and debug key. Gate production builds on an explicitly supplied keystore with the expected signer fingerprint. See [Android app signing](https://developer.android.com/studio/publish/app-signing).

## Hardware measurements

| Measure | Result | Method and limits |
| --- | --- | --- |
| Cold launch | Median 553 ms, range 545–642 ms, 5 launches | `am start -W` TotalTime after opening CleanYourTV, force-stopping only Nava TV, and confirming no Nava PID before each launch |
| Warm return | Same PID across three fallback-to-Home returns | Android reported `UNKNOWN` and zero TotalTime for the subsequent explicit starts because Home had already brought the task forward. No warm first-frame latency was established |
| Memory | Home 33,949 KiB PSS immediately after restart; Quick Settings 50,316 KiB after Search; Home 71,150 KiB after Store and returning from Netflix | Single `dumpsys meminfo` samples from different flows. The spread does not establish a leak |
| Idle process CPU | 0–3% across four one-second samples | Device `top`; no interaction CPU trace was captured |
| Rendering | 88 frames; 10 janky (11.36%); legacy jank 75 (85.23%); frame P50/P95 40/69 ms; GPU P50/P95 13/19 ms | Reset package `gfxinfo` then used ten Right and ten Left presses on Home, typed four Search keys, and opened Quick Settings. The two jank counters differ and should be compared only against their matching metric |
| Smoke flows | Home, Search, Quick Settings, Store, explicit CleanYourTV launch, Netflix launch, repeated Home, and launcher process restart exercised | Activity stack confirmed both app launches and Nava TV after repeated Home. The sampled AndroidRuntime and ActivityManager log contained no Nava TV fatal exception or ANR. No TV reboot, extended soak, or older-Android test was run |

Full-size screenshots, the Store reproduction, raw frame and memory data, and timing logs are kept locally under `~/nava-tv-baseline`. The report records conclusions without adding device logs or screenshots to Git.

## Independent audit

Reviewed all tracked source and configuration. The production implementation is a 1,138-line Java activity and Canvas view; the repository also contains a shell build, manifest, wallpaper, README, license and screenshot assets. It has no checked-in regression tests or CI configuration.

| Priority | Finding and evidence |
| --- | --- |
| High | **Catalog lifetime and focus identity.** `onResume` performs package queries, label/icon loads and sorting synchronously on the main thread. There is no foreground package-change listener. Home and Store track positions rather than stable app identity. Store clamps for drawing the hero but can index the raw stored position on OK after a smaller catalog snapshot. Source-confirmed; removal and crash path were not tested on production. |
| High | **Preferences can crash rendering.** `regionIndex` comes directly from preferences and indexes `regions` on Home and Settings. Wrong value types can also throw when preferences are read. Preserve the keys and valid values, normalize entries on read, and test malformed values in the development package. Production preferences were left intact. |
| High | **Canvas elements lack accessibility semantics.** The view supplies one generic content description. Tiles, tabs, keyboard keys, results and the volume control have no individual accessibility nodes, focus events or actions. Source-confirmed; TalkBack was not enabled on the TV. See [Android accessibility for Views](https://developer.android.com/guide/topics/ui/accessibility/views/custom-views). |
| Medium | **Store wraps across rows.** On the TV, Right on the ninth tile moved focus from MultiMediaPlayer at the right edge to Play Games in the next row's first column. The navigation handler adds a linear offset without checking row boundaries. |
| Medium | **Search fills empty matches with unrelated apps.** Typing `qwsa` displayed OSN+, Netflix and a YouTube query action. App matches and external search actions should be modeled separately. The source also checks trimmed input for emptiness but matches the untrimmed query, and recalculates results during drawing and key processing. |
| Medium | **Lifecycle work and render allocation.** The clock handler is scheduled for the entire attached lifetime even when the window is hidden. Paint geometry, date formatters and strings are allocated during drawing; the Search blur is keyed by selected index and app count, not catalog identity or viewport; appearance changes allocate and repaint a full software bitmap on input. Measure these paths before choosing optimizations. |
| Medium | **Compatibility and privacy edges.** API 31 Search blur has a hardware/API guard; API 26–30 and the software path remain untested. The manifest exports the Home activity, whose incoming intent is not used as a command, disables app backup, and requests only `ACCESS_NETWORK_STATE`. No direct internet permission or analytics was found. User-triggered web and YouTube searches hand the query to other apps. Playlist validation checks the scheme only, which accepts a URI with no host; the saved URL should remain private and excluded from logs. See [RenderNode API](https://developer.android.com/reference/android/graphics/RenderNode). |

## Implementation order and gates

1. **Establish safe development builds and repeatable tests.** Add an explicit development package and signer, a release certificate check, Android-free Java tests, and an ADB runner that requires an explicit serial. Verify side-by-side installation, unchanged production package data and Home assignment, and documented fallback. Never copy private signing material into the repo.
2. **Fix demonstrated and source-confirmed stability bugs.** Make Store navigation spatial, keep selection by package/activity identity, clamp safely when the catalog changes, validate preferences without clearing valid data, and distinguish matching apps from external search actions. Bind clock and volume updates to visibility and protect external launch paths. Add regression coverage for empty and shrinking catalogs, stale results, malformed preferences, lifecycle transitions and held or repeated D-pad input. Reproduce and verify each change on the development APK before moving on.
3. **Extract boundaries incrementally.** Keep the activity as the Android lifecycle bridge. Move package discovery and invalidation into an app catalog with immutable snapshots, navigation into a Java component with typed screens and focus targets, persistence into a settings store using the existing schema, and Canvas drawing into renderers that consume state without mutating it. Deliver one behavior-preserving extraction per change and rerun the relevant hardware scenario.
4. **Redesign one screen at a time.** Establish original light and dark visual treatments, typography and focus rules, then apply them to Home, Apps, Search and Quick Settings. Load native TV banners when available, with aspect-preserving icon fallbacks. Use a bounded, configuration-aware artwork cache and downsample wallpaper decodes. Validate local wallpaper selection and keep bundled defaults available. Expose virtual accessibility nodes and test remote focus, text size, long labels, contrast, reduced motion, and safe-area behavior across rendered sizes.
5. **Validate on hardware before requesting release approval.** Repeat cold-start, memory and frame workloads against the baseline with consistent viewport and input timing; compare separate CPU idle and interaction samples. Cover package changes on a test app, rapid D-pad, repeated Home, launch/return, volume and appearance changes, force-stop, and a controlled TV reboot. Verify signed update compatibility separately from development testing when the original key is available. Initial gates are no observed crashes or ANRs during the defined runs, no lost valid preferences or favorites, no incorrect package launch, a working fallback, and cold-start, jank and memory results at least as good as the baseline on comparable workloads. Exercise API 26 and the non-blur Search fallback on supplemental devices or emulators before claiming compatibility.

### Recovery

For development use, launch the development activity explicitly while keeping the production Home assignment. If the production launcher ever needs to be bypassed, the installed CleanYourTV activity can be opened directly:

```sh
adb -s "$TV_SERIAL" shell am start -n com.gathin.tvhome/.MainActivity
```

If a development test deliberately changes the default, restore production Home and check what Android resolves:

```sh
adb -s "$TV_SERIAL" shell cmd package set-home-activity --user 0 tv.nava.home/.MainActivity
adb -s "$TV_SERIAL" shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME
```

Fallback launch was tested. Changing the default to the fallback and rebooting the television are outside this baseline run.
