# Nava TV 1.3.0

Prepared December 3, 2026. This release candidate was verified locally on one
physical Android TV and on disposable Android TV emulators. The production APK
is signed by the project owner from their own terminal.

## Signing-key migration — read this first

The Nava TV 1.2.1 production signing key could not be located, so 1.3.0 is
signed with a **new** production certificate. Android refuses to install an
update signed by a different certificate, so **1.3.0 must be installed as a
fresh installation**:

```sh
adb uninstall tv.nava.home
adb install nava-tv.apk
```

Uninstalling 1.2.1 removes its local preferences, including saved favorites,
appearance and region. Re-create them after installing 1.3.0. Devices that
keep 1.2.1 installed continue to work normally and can be upgraded later.

After uninstalling, set Nava TV as the default Home app again:

```sh
adb shell cmd package set-home-activity --user 0 tv.nava.home/.MainActivity
```

The retired 1.2.1 certificate fingerprint is recorded in
`release-signers.txt` for audit. Only the certificate listed as `active` is
accepted for new releases.

## What changed

### Stability and navigation

- **Improved launcher stability.** Search results, focus and action dispatch
  were separated from rendering state, and the activity recreates cleanly under
  configuration changes without losing the selected app.
- **Corrected Store navigation.** The Store keeps focus inside its tile grid,
  stays valid when the catalog is empty, and no longer jumps to the system
  Settings screen on some Android TV builds.
- **Stable application selection.** The selected app is tracked by package
  identity, so the highlighted tile survives a catalog refresh, a theme change
  or a live install/uninstall instead of drifting to another row.
- **Live installed-app discovery.** The catalog updates when apps are
  installed, updated or removed, through a version-gated receiver that never
  requests `QUERY_ALL_PACKAGES`.
- **Malformed preferences recovery.** A favorites list, region or appearance
  value stored with the wrong type or an out-of-range number falls back to a
  safe default instead of failing the launch.
- **Improved Search matching.** Search is case-insensitive across app labels,
  refreshes as the query changes, and keeps the selected result in place when
  the result set changes underneath it.

### Performance

- **Reduced startup latency.** Canvas surfaces, theme and motion moved behind
  the activity, artwork is cached, and rendering and service work are bounded.
- **Improved memory and rendering efficiency.** Measured on the reference TV:
  cold startup median 324–332 ms, fully drawn median 489–500 ms, Home memory
  37–42 MiB, input-to-present P95 about 49 ms, Search frame P95 23 ms and
  Quick Settings P95 26 ms. A 300-second active plus 180-second idle soak and
  a 20-cycle in-process stress run showed no crash, no ANR and no reproducible
  memory growth.
- The original wallpaper, layout, colors, typography, focus indicators,
  animations and navigation behavior are unchanged. The only visible
  difference from 1.2.1 is the version number.

### Accessibility

- **Virtual accessibility hierarchy.** The Canvas screens expose a real
  accessibility node tree with stable identities across catalog refreshes,
  correct labels, focus and action synchronization, and bounded event
  coalescing.
- Quick Settings exposes its controls, including the volume value, as
  read-only to accessibility services when the TV reports a fixed volume.
- 24 rapid content changes are delivered as a single content-change event.

### Architecture and testing

- **Modular Java architecture.** The launcher is split into focused components
  for rules, state, focus, search, preferences, catalog, design tokens,
  animation, rendering, accessibility and platform services. The pure Java
  core has no Android framework dependency and is covered by unit tests.
- **Expanded Android runtime testing.** Install, launch, navigation, the
  accessibility tree and process recovery are verified on Android TV emulators
  for API 26, API 29 and API 33, and on a physical Android TV 14 device.
- **Automated regression tests.** Unit rules, architecture rules, preferences,
  API compatibility lint, build isolation, APK identity, certificate
  authorization, visual parity, stress and soak harnesses are all scripted.

## Compatibility

| Android version | Verification |
| --- | --- |
| Android 8.0, API 26 | Android TV emulator: install, launch, navigation, accessibility tree, relaunch |
| Android 10, API 29 | Android TV emulator: install, launch, Store and Search navigation, Quick Settings, relaunch |
| Android 13, API 33 | Android TV emulator: install, launch, Store and Search navigation, Quick Settings, relaunch |
| Android 14, API 34 | Physical StarSat 4K TV: full soak, stress, accessibility, visual and performance suites |

Android 8.1–9 (API 27–28), Android 11–12L (API 30–32) and Android 15 and
later are supported by the declared minimum SDK and targeted source review
only. They have **not** been runtime tested. No second physical TV vendor has
been tested. Nava TV is not claimed to be universally compatible with every
Android TV device.

## Known limitations

- **TalkBack has not been verified by a human.** The accessibility tree,
  labels, actions and focus synchronization are verified programmatically.
  Human speech and gesture verification is still outstanding; the procedure is
  written up in `docs/talkback-manual-procedure.md`.
- Home frame times exceed the 25 ms P95 goal in some batches on the reference
  TV's GPU, with roughly one janky frame per short batch. This is unchanged
  from 1.2.1 and is not a regression.
- The production manifest has no TV banner artwork or launcher icon. Android
  TV falls back to a default presentation in the app row.
- Nava TV stores a playlist URL only. It does not play media.

## Privacy

Nava TV requests one permission, `ACCESS_NETWORK_STATE`, so Quick Settings can
show whether the TV is on Wi-Fi or Ethernet. It has no internet permission, no
analytics, no telemetry and no advertising. Favorites, appearance, region and
any saved playlist URL stay in the app's local preferences. Selecting a web,
YouTube or Play search hands the request to the corresponding app, which then
performs its own network access. See `SECURITY.md`.

## License

MIT. See `LICENSE`.
