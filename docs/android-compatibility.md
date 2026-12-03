# Android compatibility audit

Audit date December 3, 2026. Reference implementation `bdcaf5c` on `development/launcher-stability`, extended by the Phase 5 runtime matrix and the Phase 6 release candidate. The production manifest declares Android 8.0 (API 26) as the installation floor and targets Android 14 (API 34). Those declarations do not establish a runtime pass across that range.

## Tests and coverage

| Android version | Evidence | Status |
| --- | --- | --- |
| Android 8.0, API 26 | Official Android TV x86 system image revision 14, `tv_1080p` profile, dedicated local emulator | Phase 3, Phase 4 and Phase 6 release-dev installed and launched. 11 Home nodes, 16 Quick Settings nodes, Store, typed Search query and Quick Settings navigation, force-stop/relaunch; no Nava TV crash or ANR |
| Android 8.1–9, API 27–28 | Source review of Canvas fallback and Java API floor | Runtime untested |
| Android 10, API 29 | Official Android TV x86 system image revision 3, `tv_1080p` profile | Phase 5 and Phase 6 release-dev installed and launched. 15 Home nodes, 16 Quick Settings nodes, Store, typed Search query and Quick Settings navigation, force-stop/relaunch; no Nava TV crash or ANR |
| Android 11–12L, API 30–32 | Source review of package visibility and legacy receiver registration | Runtime untested |
| Android 13, API 33 | AOSP TV x86 system image revision 5, `tv_1080p` profile | Phase 5 and Phase 6 release-dev installed and launched. 15 Home nodes, 16 Quick Settings nodes, Store, typed Search query and Quick Settings navigation, force-stop/relaunch; no Nava TV crash or ANR. The Phase 6 production-package candidate (`tv.nava.home`, disposable key, not debuggable) passed the same smoke |
| Android 14, API 34 | Phase 3 through Phase 6 release-dev on Expressluck StarSat 4K TV, stock physical panel with existing 1080p override | Phase 4 instrumented accessibility, focus, action dispatch, recreation and reduced-motion tests passed; Phase 5 soak, stress and matched benchmarks passed; see [Phase 3 hardware and visual tests](launcher-phase3.md), [Phase 4 completion](launcher-phase4.md), [Phase 5 completion](launcher-phase5.md) and [Phase 6 release preparation](launcher-phase6.md) |
| Android 15 and later | No device runs or target-SDK migration | Runtime untested |

Nava TV is not claimed to be universally compatible with every Android TV device. API 27–28 and 30–32, every Android 15+ runtime and every physical TV model other than the reference StarSat remain unverified.

The API 33 emulator log records one `am_anr` for `com.android.vending` during package verification. That is a Play Store process, not Nava TV, and it did not affect the launcher smoke.

## Emulator harness correction in Phase 6

The Phase 5 and first Phase 6 emulator runs reported a passing navigation smoke, but the harness was driving the launcher incorrectly and the result was not trustworthy:

- Nava TV is a custom `Canvas` view with no touch handler at all. Its only input path is D-pad key events. The harness tapped the tab bar, so those taps could never reach the launcher and did nothing.
- The selected tab index is preserved across screens. The fixed key sequence drifted after the first screen, so the API 29 run never opened Search and instead left the system Wi-Fi settings panel in the foreground. The API 29 screenshot from that run shows the system settings panel, not the launcher.
- The system Home resolution is only stable about two seconds after `sys.boot_completed` becomes 1. The baseline was captured before that, so the default-Home comparison recorded the system's own provisioning transition.

`tests/emulator-matrix.sh` now drives the launcher with key events only, restarts the process before each section so the tab index cannot drift, waits for the expected screen through the accessibility tree instead of sleeping a fixed interval, asserts that the dumped tree belongs to the launcher package, and waits for a stable Home resolution before taking the baseline. The Phase 6 runs listed above were produced by the corrected harness, and the rendered screenshots were inspected for each screen.

A further trap was fixed in the harness itself: `grep ... | head -1` let `head` close the pipe early, which sends `SIGPIPE` to `grep` and, under `set -e` with `pipefail`, aborted the script with status 141 on a large tree. The owner extraction now uses `awk` with no pipe.

Compiled all Phase 3 launcher Java sources with JDK 21 in Java 8 mode against Android SDK Platform 34. Checked the compiled Android and Java API references against the Platform 34 `data/api-versions.xml`, then inspected the guarded call sites and inlined receiver flag in source. The only resolved references above API 26 were `RenderNode` methods, the class itself and `Canvas.drawRenderNode`, all API 29. D8 rewrites Java lambda bootstrap references for the configured minimum SDK.

Ran Android SDK standalone lint 9.3.0 on the Phase 4 source with compiled classes supplied explicitly. The focused XML report contained zero findings for `NewApi`, `InlinedApi`, `MissingPermission`, `WrongConstant`, `UnsafeImplicitIntentLaunch` and `UnspecifiedRegisterReceiverFlag`.

## Source findings

| Area | Finding and follow-up |
| --- | --- |
| Canvas renderer | Both the hero crossfade and Quick Settings cache check API 29 and hardware Canvas acceleration before drawing a `RenderNode`. Phase 4 isolates the SDK-specific objects in `DisplayList.Api29`. Older devices use Canvas drawing and bounded alpha layers. Search uses a Canvas bitmap on all APIs. [Android RenderNode reference](https://developer.android.com/reference/android/graphics/RenderNode) |
| API 26–27 visual effects | Android first supports hardware-accelerated non-text `Paint.setShadowLayer` on API 28. Cached icons drawn onto a software bitmap retain their shadow. The directly drawn hero icon uses this operation on the hardware Canvas, so its shadow can be absent on Android 8.x. Confirm with screenshots; fix with a bounded software-rasterized hero asset only if visual QA requires it. [Hardware acceleration support table](https://developer.android.com/develop/ui/views/graphics/hardware-accel) |
| Package discovery | `AppRepository` queries Leanback and standard launcher activities. The manifest declares both intent patterns, keeping Android 11+ package discovery scoped without `QUERY_ALL_PACKAGES`. Android 13+ receiver registration is version-gated. The filter is limited to system package events, so verify before extending the filter to any new action or tightening the flags. [Android package visibility](https://developer.android.com/training/package-visibility/declaring) · [Android 14 receiver changes](https://developer.android.com/about/versions/14/behavior-changes-14#runtime-receivers-exported) |
| Platform integrations | App launches and optional Settings actions go through `AppLaunchController`, which handles unavailable handlers or denied access. AOSP and OEM TV firmware can expose different Wi-Fi, accessibility, locale, sound and screensaver panels. Phase 4 exposes the volume control as read-only to accessibility services when `AudioManager.isVolumeFixed()` reports fixed volume. Validate on a device with an external-audio or fixed-volume policy. [Settings actions](https://developer.android.com/reference/android/provider/Settings) · [AudioManager fixed-volume behavior](https://developer.android.com/reference/android/media/AudioManager#isVolumeFixed()) |
| Launcher presentation | Both manifests declare a Leanback entry. Production has no app icon or banner, and development has an icon only. Android TV can use either asset in its app row. Add variant-specific TV banners and a production icon before claiming TV presentation readiness. This is separate from whether the API 26 APK can install. [Android TV app quality](https://developer.android.com/develop/adaptive-apps/quality-guidelines/tv-app-quality) |
| Input and future target-SDK changes | D-pad and key-based Back are handled by `MainActivity` and `FocusController`. Fullscreen flags use legacy system UI visibility. Verify edge-to-edge and Back dispatch on newer runtime images before changing target SDK or WindowInsets handling. No target or default Home changes are needed for this smoke. |
| State, preferences and theme data | `LauncherState`, `FocusController`, `SearchEngine`, `LauncherRules` and `DesignTokens` do not depend on Android framework classes. The only Android dependency in `PreferencesStore` is supported `SharedPreferences`. Wallpaper decoding, bitmap cache and reduced-motion handling are available at the minimum API. Hardware graphics and vendor service behavior still require device tests. |

## Host tooling

Use the installed command-line tools at `~/.opt/toolchain/android-sdk`. The lightweight APK builder can continue using `~/.local/share/nava-build`. On this x86_64 Linux host the emulator acceleration check confirms KVM API 12 is usable. The official SDK Manager installed `system-images;android-26;android-tv;x86`, revision 14, using the existing SDK license. The download is about 402 MB. The dedicated headless AVD uses SwiftShader, so emulator timing or GPU results are unsuitable for comparison with the StarSat.

Use explicit ADB serials throughout. The local AVD used a dedicated emulator port with a separate Android user-home directory and the 1080p TV hardware profile. A release-dev APK is sufficient to test installation, rendering, catalogue, remote actions and ordinary lifecycle. It intentionally offers no Home role. Keep the physical StarSat production Home untouched.

The smoke used the Phase 4 release-dev build with SHA-256 `6b6a93ac95a88d2db48dbe6dba0f8049c5cd8fbf5b4ddf3c63ad3e72715b6755`. UIAutomator exposed 11 nodes on Home, including all four top navigation tabs, and 16 nodes in Quick Settings, including the volume control. D-pad input opened Store, entered a Search query, and opened Quick Settings. The rendered screenshots were inspected. The app started again after a package-scoped force-stop. Logcat showed zero Nava TV Dev crashes or ANRs in the sampled run. The emulator's stock Google launcher remained the resolved Home throughout. The emulator catalog exposed one app, so this smoke did not exercise multi-row or fast-scrolling behavior.

Local evidence is under `~/nava-tv-phase4`, including `api26-grid.jpg`, UIAutomator XML, `api26-phase3-install.txt`, `api26-phase4-smoke.txt`, crash and ANR logs, and `compatibility-lint.xml`. Re-run the focused lint checks with `tests/api-lint.sh`; set `NAVA_ANDROID_SDK` to select a different SDK root.

For the next API matrix runs, prioritize API 29 for the first hardware display-list path, API 30 for package visibility, and API 33 for runtime receiver registration. Run one alternate physical TV before generalizing StarSat results to other vendor builds. Keep ABI, build identity, emulator platform revision and physical model in every report.
