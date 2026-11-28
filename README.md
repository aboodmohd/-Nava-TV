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
