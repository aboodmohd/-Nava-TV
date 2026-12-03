#!/usr/bin/env bash
# Build a separate instrumentation APK signed only with the local development key.
set -euo pipefail
cd "$(dirname "$0")/.."
if (( $# < 1 || $# > 2 )); then
  printf 'Usage: %s {ADB_SERIAL|--build-only} [new-evidence-directory]\n' "$0" >&2
  exit 2
fi
if (( $# == 2 )); then
  mkdir -- "$2"
  output=$2
else
  output=$(mktemp -d "${TMPDIR:-/tmp}/nava-instrumentation.XXXXXXXX")
fi

sdk="${NAVA_BUILD_TOOLS:-$HOME/.local/share/nava-build}"
java_bin=("$sdk"/jdk-*/bin)
platform=("$sdk"/android-*/android.jar)
build_tools=("$sdk"/android-*/aapt2)
jdk="${java_bin[0]}"
export PATH="$jdk:$PATH"
android_jar="${platform[0]}"
tools="$(dirname "${build_tools[0]}")"
key="$PWD/build/dev/nava-dev.keystore"
[[ -f "$key" ]] || { echo 'Build Nava TV Dev before building its tests' >&2; exit 1; }

mkdir "$output/classes" "$output/dex"
"$jdk/javac" --release 8 -classpath "$android_jar" -d "$output/classes" \
  tests/instrumentation/*.java
"$jdk/jar" cf "$output/classes.jar" -C "$output/classes" .
"$jdk/java" -cp "$sdk/r8.jar" com.android.tools.r8.D8 --lib "$android_jar" \
  --min-api 26 --output "$output/dex" "$output/classes.jar"
"$tools/aapt2" link -o "$output/unsigned.apk" --manifest tests/instrumentation/AndroidManifest.xml \
  -I "$android_jar"
"$jdk/jar" uf "$output/unsigned.apk" -C "$output/dex" classes.dex
"$tools/zipalign" -f 4 "$output/unsigned.apk" "$output/aligned.apk"
apk="$output/nava-tv-dev-tests.apk"
"$tools/apksigner" sign --ks "$key" --ks-pass pass:android --ks-key-alias nava-dev \
  --out "$apk" "$output/aligned.apk"
"$tools/apksigner" verify "$apk"
printf 'Instrumentation APK: %s\n' "$apk"
if [[ "$1" == --build-only ]]; then exit 0; fi

adb=("${ADB:-adb}" -s "$1")
"${adb[@]}" install -r "$apk"
"${adb[@]}" shell am instrument -w -r tv.nava.home.dev.test/.DeviceRegression | tee "$output/device.log"
grep -q 'PASS unavailable activity' "$output/device.log"
grep -q 'PASS virtual Home node identity' "$output/device.log"
grep -q 'PASS Store grid boundaries' "$output/device.log"
grep -q 'PASS unavailable marketplace' "$output/device.log"
grep -q 'PASS fixed volume' "$output/device.log"
grep -q 'PASS accessibility tree' "$output/device.log"
grep -q 'PASS activity recreation' "$output/device.log"
grep -q 'PASS reduced motion' "$output/device.log"
grep -q 'PASS empty catalog' "$output/device.log"
grep -q '^INSTRUMENTATION_CODE: -1' "$output/device.log"
printf 'Instrumentation results: %s/device.log\n' "$output"
