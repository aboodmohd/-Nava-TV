# Changelog

All notable changes to Nava TV are recorded here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the project uses
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## 1.3.0 - 2026-12-03

### Added

- Repository-tracked release certificate authorization in `release-signers.txt`,
  with an explicit emergency migration override, development-certificate
  rejection and fail-closed parsing.
- `tests/signing-policy.sh`, a positive and negative regression matrix for
  certificate authorization and migration mode.
- `tests/release-artifact-check.sh`, a verifier for the final release APK.
- `tests/version-consistency.sh`, which checks that the version agrees across
  the manifest, the interface and the documentation.
- A native virtual accessibility hierarchy for the Canvas screens, with stable
  node identities across catalog refreshes and bounded content-change
  coalescing.
- Live installed-app discovery through a version-gated receiver.
- Automated Android TV emulator coverage for API 26, API 29 and API 33.
- `tests/disposable-production-build.sh`, which builds the production package
  with a disposable key outside the repository for emulator verification.
- `docs/signing-key-backup.md` and `docs/publication.md`.

### Changed

- The launcher is split into focused Java components for rules, state, focus,
  search, preferences, catalog, design tokens, animation, rendering,
  accessibility and platform services. The pure Java core no longer depends on
  the Android framework.
- Canvas surfaces, theme and motion moved behind the activity; artwork is
  cached; rendering and service work are bounded.
- Search results, focus and action dispatch are separated from rendering
  state, so the selected app survives catalog, theme and configuration
  changes.
- The Store keeps focus inside its tile grid and stays valid when the catalog
  is empty.
- Malformed favorites, region and appearance preferences fall back to safe
  defaults instead of failing the launch.
- The version number is now 1.3.0 with version code 3.

### Fixed

- The visual regression gate returned success even when the compared images
  differed, because ImageMagick 7 reports a normalized metric value and exits
  zero. The gate now checks the metric itself, and the harness self-test
  includes a negative control.
- The soak harness mis-parsed its own timing arithmetic and raced the Home
  screen while sampling, and compared accessibility settings with the wrong
  formatting.
- The emulator harness launched a windowed emulator and navigated to Quick
  Settings with D-pad offsets that land in the system Settings app on some
  Android versions.
- The emulator harness navigated by tapping the screen. Nava TV has no touch
  handler at all, so those taps did nothing, and the selected-tab index persists
  across screens, so the fixed key sequence drifted and left the system Wi-Fi
  settings panel in the foreground on API 29 while still reporting a pass. The
  harness now drives the launcher with key events only, restarts the process
  before each section, waits for each screen through the accessibility tree
  instead of sleeping, asserts that the dumped tree belongs to the launcher, and
  waits for a stable system Home resolution before comparing. Every screen
  reached by the corrected harness was inspected as a rendered screenshot.
- `grep … | head -1` inside the emulator harness sent `SIGPIPE` to `grep` under
  `set -e` with `pipefail` and aborted the run with status 141 on a large
  accessibility tree. Extractions use `awk` with no pipe.
- The in-process stress harness reused an emptied catalog list and needed a
  genuinely enabled `AccessibilityManager` to exercise event coalescing.

### Security

- The production signing key is no longer referenced only by a hard-coded
  digest. The accepted certificate is an explicit, reviewable repository entry.
- The development certificate is refused for production builds, including in
  migration mode.
- The public documentation no longer contains the private network address of
  the test television. The address survives only in the unpublished development
  branch's ancestry, so publication uses a new clean lineage branched from
  `main` rather than pushing that branch; see `docs/publication.md`.

### Compatibility

- Verified at runtime on Android TV emulators for API 26, API 29 and API 33,
  and on a physical Android TV 14 device.

## 1.2.1 - 2026-11-28

### Fixed

- The focused app outline was drawn as a single blue rectangle.

## 1.2.0 - 2026-11-28

### Added

- First public release of Nava TV: Home with an installed-app catalog,
  favorites, Store, Search with an on-screen keyboard, Quick Settings, light
  and dark appearance, and a clock screen.
- MIT license, privacy statement, screenshots and build instructions.
