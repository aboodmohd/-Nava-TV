#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

sdk="${NAVA_BUILD_TOOLS:-$HOME/.local/share/nava-build}"
java_bin=("$sdk"/jdk-*/bin)
build_tools=("$sdk"/android-*/aapt2)
aapt="${build_tools[0]}"
export PATH="${java_bin[0]}:$PATH"
signer="$(dirname "$aapt")/apksigner"
apk=build/dev/nava-tv-dev.apk
expected_production=1ef208230398a610d7b404c68ca61177b7cb0f3b054f8b868ba51251953ccc10

assert_contains() {
  if [[ "$1" != *"$2"* ]]; then
    printf 'Expected output to contain %s\n' "$2" >&2
    exit 1
  fi
}
assert_contains_any() {
  local output=$1
  shift
  local candidate
  for candidate in "$@"; do
    if [[ "$output" == *"$candidate"* ]]; then
      return 0
    fi
  done
  printf 'Expected output to contain one of: %s\n' "$*" >&2
  exit 1
}
assert_absent() {
  if [[ "$1" == *"$2"* ]]; then
    printf 'Unexpected content: %s\n' "$2" >&2
    exit 1
  fi
}

./build.sh --dev
badging=$("$aapt" dump badging "$apk")
version_code=$(sed -n 's/.*android:versionCode="\([0-9][0-9]*\)".*/\1/p' AndroidManifest.xml | head -1)
version_name=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' AndroidManifest.xml | head -1)
assert_contains "$badging" "package: name='tv.nava.home.dev'"
assert_contains "$badging" "package: name='tv.nava.home.dev' versionCode='$version_code' versionName='$version_name'"
assert_contains "$badging" "sdkVersion:'26'"
assert_contains "$badging" "targetSdkVersion:'34'"
assert_contains "$badging" "application-label:'Nava TV Dev'"
assert_contains "$badging" "res/drawable/nava_dev_icon.xml"
assert_contains "$badging" "application-debuggable"
assert_contains "$badging" "leanback-launchable-activity: name='tv.nava.home.MainActivity'"
manifest=$("$aapt" dump xmltree --file AndroidManifest.xml "$apk")
assert_absent "$manifest" "android.intent.category.HOME"
dev_cert=$("$signer" verify --print-certs "$apk" | awk '/Signer #1 certificate SHA-256 digest:/ {print $NF}')
[[ -n "$dev_cert" && "$dev_cert" != "$expected_production" ]]

./build.sh --release-dev
release_dev=build/dev/nava-tv-dev-release.apk
release_badging=$("$aapt" dump badging "$release_dev")
assert_contains "$release_badging" "package: name='tv.nava.home.dev'"
assert_contains "$release_badging" "application-label:'Nava TV Dev'"
assert_absent "$release_badging" "application-debuggable"
assert_absent "$("$aapt" dump xmltree --file AndroidManifest.xml "$release_dev")" "android.intent.category.HOME"
release_cert=$("$signer" verify --print-certs "$release_dev" | awk '/Signer #1 certificate SHA-256 digest:/ {print $NF}')
[[ "$release_cert" == "$dev_cert" ]]


if missing_key=$(env -u NAVA_RELEASE_KEYSTORE ./build.sh --release 2>&1); then
  echo "Release accepted a missing keystore" >&2
  exit 1
fi
# The committed authorization file is checked before the environment, so the
# first gate to reject the build is either the signer allowlist or the
# keystore variable, depending on the state of release-signers.txt.
assert_contains_any "$missing_key" \
  "Set NAVA_RELEASE_KEYSTORE" \
  "No active production signer is authorized"

release_checksum() {
  if [[ -f build/nava-tv.apk ]]; then sha256sum build/nava-tv.apk; fi
}
before=$(release_checksum)
if wrong_key=$(NAVA_RELEASE_KEYSTORE="$PWD/build/dev/nava-dev.keystore" \
  NAVA_RELEASE_STORE_PASS=android NAVA_RELEASE_KEY_PASS=android NAVA_RELEASE_KEY_ALIAS=nava-dev \
  ./build.sh --release 2>&1); then
  echo "Release accepted the development certificate" >&2
  exit 1
fi
assert_contains_any "$wrong_key" \
  "release keystore is the development keystore" \
  "signed with the development certificate" \
  "Release signer does not match the authorized Nava TV production certificate" \
  "No active production signer is authorized"
[[ "$before" == "$(release_checksum)" ]]
echo "Development APK identity and release signing gates verified"
