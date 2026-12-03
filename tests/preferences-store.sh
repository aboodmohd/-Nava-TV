#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

sdk="${NAVA_BUILD_TOOLS:-$HOME/.local/share/nava-build}"
java_bin=("$sdk"/jdk-*/bin)
platform=("$sdk"/android-*/android.jar)
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT
"${java_bin[0]}/javac" --release 8 -classpath "${platform[0]}" -d "$out" \
  src/tv/nava/home/{LauncherRules,PreferencesStore}.java tests/PreferencesStoreTest.java
"${java_bin[0]}/java" -classpath "$out:${platform[0]}" tv.nava.home.PreferencesStoreTest
