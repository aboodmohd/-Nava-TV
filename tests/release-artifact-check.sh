#!/usr/bin/env bash
# Verify a release APK before the owner publishes it.
#
# Checks the artifact against the repository manifest, the authorized release
# certificate and the declared permission set. Exits non-zero on any mismatch.
set -euo pipefail
cd "$(dirname "$0")/.."

if (( $# > 1 )); then
  printf 'Usage: %s [APK]\n' "$0" >&2
  exit 2
fi

apk=${1:-build/nava-tv.apk}
[[ -f "$apk" ]] || { printf 'APK not found: %s\n' "$apk" >&2; exit 1; }

sdk="${NAVA_BUILD_TOOLS:-$HOME/.local/share/nava-build}"
jdk=$(ls -d "$sdk"/jdk-*/bin | head -1)
aapt2="$(ls "$sdk"/android-*/aapt2 | head -1)"
signer="$(dirname "$aapt2")/apksigner"
export PATH="$jdk:$PATH"
export JAVA_HOME="$(dirname "$jdk")"

failures=0
check() {
  local name=$1 condition=$2
  if [[ "$condition" == true ]]; then
    printf 'PASS  %s\n' "$name"
  else
    printf 'FAIL  %s\n' "$name" >&2
    failures=$((failures + 1))
  fi
}

version_code=$(sed -n 's/.*android:versionCode="\([0-9][0-9]*\)".*/\1/p' AndroidManifest.xml | head -1)
version_name=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' AndroidManifest.xml | head -1)
min_sdk=$(sed -n 's/.*android:minSdkVersion="\([0-9][0-9]*\)".*/\1/p' AndroidManifest.xml | head -1)
target_sdk=$(sed -n 's/.*android:targetSdkVersion="\([0-9][0-9]*\)".*/\1/p' AndroidManifest.xml | head -1)

badging=$("$aapt2" dump badging "$apk")
contains() { grep -Fq "$1" <<<"$badging"; }
contains_bool() {
  if contains "$1"; then
    echo true
  else
    echo false
  fi
}


check 'package is tv.nava.home' \
  "$(contains_bool "package: name='tv.nava.home'")"
check "versionName is $version_name" \
  "$(contains_bool "package: name='tv.nava.home' versionCode='$version_code' versionName='$version_name'")"
check "minimum SDK is $min_sdk" "$(contains_bool "sdkVersion:'$min_sdk'")"
check "target SDK is $target_sdk" "$(contains_bool "targetSdkVersion:'$target_sdk'")"
check 'APK is not debuggable' \
  "$(if contains 'application-debuggable'; then echo false; else echo true; fi)"

permissions=$(grep -o "uses-permission: name='[^']*'" <<<"$badging" | sed "s/.*name='//;s/'//" | sort)
expected_permission=android.permission.ACCESS_NETWORK_STATE
check "the only permission is $expected_permission" \
  "$([[ "$permissions" == "$expected_permission" ]] && echo true || echo false)"

fingerprint=$("$signer" verify --print-certs "$apk" |
  awk '/Signer #1 certificate SHA-256 digest:/ {print $NF}')
check 'the certificate fingerprint is a complete SHA-256 digest' \
  "$([[ "$fingerprint" =~ ^[0-9a-f]{64}$ ]] && echo true || echo false)"

active=$(awk '$1 == "active" { print $2 }' release-signers.txt | head -1)
if [[ -z "$active" ]]; then
  check 'an active production signer is authorized' false
  printf '      No active signer is recorded in release-signers.txt.\n' >&2
else
  check 'an active production signer is authorized' true
  check 'the APK is signed by the authorized active certificate' \
    "$([[ "$fingerprint" == "$active" ]] && echo true || echo false)"
fi

dev_keystore=build/dev/nava-dev.keystore
if [[ -f "$dev_keystore" ]]; then
  dev_fingerprint=$(keytool -list -v -keystore "$dev_keystore" -storepass android -alias nava-dev 2>/dev/null |
    awk '/SHA256:/ {gsub(/:/, ""); print tolower($2); exit}')
  check 'the APK is not signed with the development certificate' \
    "$([[ -n "$dev_fingerprint" && "$fingerprint" != "$dev_fingerprint" ]] && echo true || echo false)"
fi

schemes=$("$signer" verify -v "$apk" 2>&1)
check 'the APK carries an APK Signature Scheme v2 signature' \
  "$(grep -Fxq 'Verified using v2 scheme (APK Signature Scheme v2): true' <<<"$schemes" && echo true || echo false)"

max_published=0
for tag in $(git tag -l 'v*'); do
  tag_code=$(git show "$tag:AndroidManifest.xml" 2>/dev/null |
    sed -n 's/.*android:versionCode="\([0-9][0-9]*\)".*/\1/p' | head -1)
  [[ -n "$tag_code" ]] || continue
  if (( tag_code > max_published )); then
    max_published=$tag_code
  fi
done
check "versionCode $version_code is higher than every published versionCode ($max_published)" \
  "$( (( version_code > max_published )) && echo true || echo false)"

printf '\nArtifact: %s\n' "$apk"
printf 'Size: %s bytes\n' "$(stat -c %s "$apk")"
printf 'SHA-256: %s\n' "$(sha256sum "$apk" | cut -d' ' -f1)"
printf 'Certificate SHA-256: %s\n' "$fingerprint"
printf 'Version: %s (code %s), min API %s, target API %s\n' \
  "$version_name" "$version_code" "$min_sdk" "$target_sdk"

(( failures == 0 )) || { printf '\n%d artifact check(s) failed\n' "$failures" >&2; exit 1; }
printf 'All artifact checks passed\n'
