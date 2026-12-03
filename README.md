# Nava TV

![Nava TV Home with the featured app and app row](docs/images/home.webp)

Nava TV is a remote-first Android TV Home launcher. It gives a television a
clean, fast home screen with the apps you actually installed, favorites you
choose, an on-screen search keyboard, and a Quick Settings panel that reflects
the TV's real network and volume state. It is written in plain Java, draws
with the Android Canvas, and needs no account, no network connection and no
tracking.

Current release: **1.3.0** (version code 3)

| Search | Quick Settings |
| --- | --- |
| ![Search results and the on-screen keyboard](docs/images/search.webp) | ![Quick Settings with Wi-Fi, appearance, and volume controls](docs/images/quick-settings.webp) |

## Features

- **Home** — a featured app, a live catalog of everything installed for
  Leanback and standard launchers, and a favorites row.
- **Store** — a browsable grid of installed apps with a stable focus
  position, including a bounded edge case at the last tile of a row.
- **Search** — an on-screen keyboard that matches app labels
  case-insensitively and keeps the selected result in place while the result
  set changes.
- **Quick Settings** — Wi-Fi or Ethernet state, region, system language, light
  and dark appearance, an accessibility shortcut, a preview clock, a saved
  playlist URL, TV audio status and the app version.
- **Clock screen** — a full-screen clock.
- **Live app discovery** — the catalog updates when apps are installed,
  updated or removed.
- **Favorites** — starred apps kept in the app's own preferences.
- **Remote-first** — every action is reachable with a D-pad, and focus is
  always visible.
- **Light and dark appearance** — with a reduced-motion path.
- **Accessibility** — the Canvas screens expose a real accessibility node
  tree to TalkBack and other services.

## Requirements

- Android TV, Android 8.0 (API 26) or newer.
- A TV or emulator with a D-pad remote.

## Installation

Download `nava-tv.apk` from the
[GitHub releases page](https://github.com/aboodmohd/-Nava-TV/releases) and
install it on the TV. With ADB connected:

```sh
adb install -r nava-tv.apk
```

### Signing-key migration notice

Nava TV 1.3.0 is signed with a **new** production certificate. The 1.2.1
production key could not be located, so 1.3.0 cannot replace 1.2.1 as an
in-place update. Android requires matching certificates to update an
installed app.

**Existing 1.2.1 users must uninstall the old version and install 1.3.0
fresh:**

```sh
adb uninstall tv.nava.home
adb install nava-tv.apk
```

Uninstalling 1.2.1 erases its local preferences, including saved favorites,
appearance and region. Recreate them after installing 1.3.0. Devices that
keep 1.2.1 installed continue to work normally and can be upgraded later.

### Setting Nava TV as the default Home app

```sh
adb shell cmd package set-home-activity --user 0 tv.nava.home/.MainActivity
```

Press Home on the remote to open Nava TV. Some TV firmware restricts changing
the default launcher; on those devices use the system's own launcher
settings.

### Recovery

If Nava TV stops behaving as expected, the previous launcher is still
installed. To switch back:

```sh
adb shell cmd package set-home-activity --user 0 <other-home-component>
```

List the available Home activities with:

```sh
adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME
```

To remove Nava TV completely:

```sh
adb uninstall tv.nava.home
```

## Verified Android compatibility

Nava TV declares a minimum of Android 8.0 (API 26) and targets Android 14
(API 34). The following versions were verified at runtime:

| Android version | Verification |
| --- | --- |
| Android 8.0, API 26 | Android TV emulator: install, launch, navigation, accessibility tree, relaunch |
| Android 10, API 29 | Android TV emulator: install, launch, Store and Search navigation, Quick Settings, relaunch |
| Android 13, API 33 | Android TV emulator: install, launch, Store and Search navigation, Quick Settings, relaunch |
| Android 14, API 34 | Physical StarSat 4K TV: soak, stress, accessibility, visual and performance suites |

Android 8.1–9 (API 27–28), Android 11–12L (API 30–32) and Android 15 and
later are supported by the declared minimum SDK and targeted source review
only, and have **not** been runtime tested. Only one physical TV model has
been tested. Nava TV is **not** claimed to be universally compatible with
every Android TV device. See
[docs/android-compatibility.md](docs/android-compatibility.md) for the full
audit.

## Accessibility

Nava TV's screens are drawn on a Canvas, so the application builds a virtual
accessibility hierarchy for them.

- Every visible app tile, tab, search result and Quick Settings control is
  exposed as an accessibility node with a label, a role and a stable identity.
- Node identities survive a catalog refresh, a theme change and a
  configuration change, so a screen reader does not lose its place.
- Focus and accessibility selection stay synchronized.
- Content-change events are coalesced, so a rapidly changing screen produces
  one announcement instead of many.
- Quick Settings exposes its values, including the current volume, as
  read-only to accessibility services. When the TV reports a fixed volume
  policy, the volume control is presented accordingly.

**Limitation:** the accessibility tree, labels, actions and focus
synchronization are verified by automated instrumentation, but **speech and
gesture behavior with TalkBack has not been verified by a human**. The
procedure for that check is written up in
[docs/talkback-manual-procedure.md](docs/talkback-manual-procedure.md).

## Privacy

Nava TV is entirely local.

- It requests one permission, `ACCESS_NETWORK_STATE`, so Quick Settings can
  show whether the TV is connected by Wi-Fi or Ethernet.
- It does **not** request internet access, and contains no analytics,
  telemetry, crash reporting, advertising or tracking.
- Favorites, appearance, region and any saved playlist URL stay in the app's
  local preferences. Android backup is disabled for the app.
- Selecting a web search, YouTube search or Google Play hands the request to
  that app, which then performs its own network connection under its own
  privacy policy.
- Nava TV stores a playlist URL only. It does not download or play media.

See [SECURITY.md](SECURITY.md) for the full security properties.

## Building from source

On Linux, `build.sh` uses a JDK, Android SDK Platform 34, Android Build Tools
34.0.0 and R8 8.13.17. Set `NAVA_BUILD_TOOLS` to a directory with this
layout. The default is `~/.local/share/nava-build`.

```text
jdk-21/bin/
android-34/android.jar
android-14/aapt2
android-14/apksigner
android-14/zipalign
r8.jar
```

The `android-14` directory name comes from the Linux Build Tools archive.

There are three build modes:

| Command | Package | Signed with | Debuggable | Purpose |
| --- | --- | --- | --- | --- |
| `./build.sh --dev` | `tv.nava.home.dev` | development key | yes | Everyday development |
| `./build.sh --release-dev` | `tv.nava.home.dev` | development key | no | Measurements and release-candidate testing |
| `./build.sh --release` | `tv.nava.home` | authorized production key | no | The published release |

The development builds deliberately have no Home intent filter, so they can
be installed next to the production launcher without competing for the Home
role. The production build is the only one that can become the default Home
app, and it is refused unless its certificate matches the authorized signer
in [`release-signers.txt`](release-signers.txt).

### Building a production APK

```sh
export NAVA_RELEASE_KEYSTORE=~/.config/nava-tv/keys/nava-tv-production.p12
export NAVA_RELEASE_KEY_ALIAS=nava
./build.sh --release
```

The keystore must live outside the repository. `build.sh` prompts for the
password without echoing it. See
[docs/signing-key-backup.md](docs/signing-key-backup.md) for key generation,
storage, backup and recovery, and
[docs/publication.md](docs/publication.md) for the full publication procedure.

### Regression checks

```sh
tests/unit.sh                    # Java rules and architecture rules
tests/preferences-store.sh       # preference handling
tests/api-lint.sh                # Android API compatibility lint
tests/build-isolation.sh         # APK identity, package separation, signing gates
tests/signing-policy.sh          # certificate authorization and migration matrix
tests/version-consistency.sh     # version agreement across manifest, UI and docs
tests/ci-toolchain.sh            # pinned tool fingerprints
tests/ci-download-deps.sh        # pinned dependency checksum
tests/ci-visual-fixtures.sh      # visual harness self-test with a negative control
```

With the development APK installed on a TV, the device suites take an
explicit ADB serial:

```sh
tests/hardware-regression.sh "$TV_SERIAL"
tests/device-edge.sh "$TV_SERIAL"
tests/android-instrumentation.sh "$TV_SERIAL"
```

The device scripts preserve the production Home assignment and restore the
settings they change. See the [Phase reports](docs/launcher-phase5.md) for
what each phase covered and the measured results.

## Known limitations

- **TalkBack has not been verified by a human.** The accessibility tree is
  verified programmatically; speech and gesture behavior are not.
- Home frame times exceed the 25 ms P95 goal in some batches on the reference
  TV's GPU, with roughly one janky frame per short batch. This is unchanged
  from 1.2.1.
- The production manifest has no TV banner artwork or launcher icon. Android
  TV falls back to a default presentation in the app row.
- Nava TV stores a playlist URL only; it does not play media.
- API 27–28 and 30–32 are not runtime tested, and only one physical TV model
  has been verified.
- On Android 8.x, the focused hero icon may not show its drop shadow, because
  hardware-accelerated non-text shadow layers only arrive in Android 9.

## License

Nava TV's source code and written documentation are available under the
[MIT License](LICENSE).

The wallpaper, the screenshots and third-party app marks are outside that
license.
