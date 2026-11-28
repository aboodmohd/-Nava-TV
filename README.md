# Nava TV

Nava TV is a remote-first Android TV Home launcher. It includes an installed-app catalog, favorites, an on-screen search keyboard, light and dark appearance, and a Quick Settings panel with live volume feedback.

## Screenshots

![Nava TV Home with the featured app and app row](docs/images/home.webp)

| Search | Quick Settings |
| --- | --- |
| ![Search results and the on-screen keyboard](docs/images/search.webp) | ![Quick Settings with Wi-Fi, appearance, and volume controls](docs/images/quick-settings.webp) |

## Install

Download `nava-tv.apk` from [GitHub Releases](https://github.com/aboodmohd/-Nava-TV/releases). The APK supports Android 8.0 and newer. With ADB connected to your TV, run:

```sh
adb install -r nava-tv.apk
adb shell cmd package set-home-activity --user 0 tv.nava.home/.MainActivity
```

Press Home on the remote to open Nava TV. Some TV firmware restricts changing the default launcher.

## Compatibility

Tested on an **Expressluck StarSat 4K TV running Android TV 14** with a D-pad remote. The APK targets Android TV and can install on Android 8.0 or later. Other TV models and Android versions have yet to be verified.

Nava TV is a standalone launcher built after setting up [CleanYourTV](https://github.com/Gathin23/cleanyourtv) on the StarSat. It leaves app packages and debloating to the TV owner.

## Permissions and privacy

- `ACCESS_NETWORK_STATE` lets Quick Settings show whether the TV is connected by Wi-Fi or Ethernet.
- Favorites, appearance, region, and any saved playlist URL stay in local app preferences.
- Nava TV includes no analytics or telemetry and requests no internet permission. If you select a web search, YouTube search, or Google Play, Nava TV hands the request to that app. The receiving app handles the network connection.

## Build

On Linux, `build.sh` uses a JDK, Android SDK Platform 34, Android Build Tools 34.0.0, and R8 8.13.17. Set `NAVA_BUILD_TOOLS` to a directory with this layout. The default is `~/.local/share/nava-build`.

```text
jdk-21/bin/
android-34/android.jar
android-14/aapt2
android-14/apksigner
android-14/zipalign
r8.jar
```

The `android-14` directory name comes from the Linux Build Tools archive. Run `./build.sh` to produce `build/nava-tv.apk`. The build generates a local signing key in `build/nava.keystore` on first use. Keep that key for future updates to your installation. A locally built APK uses your own signing key and cannot update a release signed with a different key.

## License

Nava TV's source code and written documentation are available under the [MIT License](LICENSE). The wallpaper, screenshots, and third-party app marks are outside that license.
