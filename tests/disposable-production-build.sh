#!/usr/bin/env bash
# Build a production-package release candidate signed with a disposable key.
#
# The candidate is for emulator testing only. The disposable keystore lives
# outside the repository, the authorization file is a fixture, and the result
# is written outside the repository. No production or development key is used
# and no artifact is left in the repository's build directory.
set -euo pipefail
cd "$(dirname "$0")/.."
repo=$PWD

if (( $# > 1 )); then
  printf 'Usage: %s [OUTPUT_DIRECTORY]\n' "$0" >&2
  exit 2
fi
output=${1:-${TMPDIR:-/tmp}/nava-tv-production-candidate}
mkdir -p "$output"
output=$(cd "$output" && pwd)

sdk="${NAVA_BUILD_TOOLS:-$HOME/.local/share/nava-build}"
jdk=$(ls -d "$sdk"/jdk-*/bin | head -1)
export PATH="$jdk:$PATH"
export JAVA_HOME="$(dirname "$jdk")"

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

keystore="$work/disposable-production.p12"
password=$(head -c 64 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | head -c 32)
keytool -genkeypair -keystore "$keystore" -storetype PKCS12 \
  -storepass "$password" -keypass "$password" -alias nava \
  -keyalg RSA -keysize 2048 -validity 365 \
  -dname 'CN=Nava TV Disposable Emulator Candidate'
fingerprint=$(keytool -list -v -keystore "$keystore" -storepass "$password" -alias nava |
  awk '/SHA256:/ {gsub(/:/, ""); print tolower($2); exit}')

fixture="$work/fixture"
mkdir -p "$fixture"
tar -C "$repo" --exclude=./build --exclude=./.git -cf - . | tar -C "$fixture" -xf -
printf 'active %s Nava TV disposable emulator candidate\n' "$fingerprint" \
  > "$fixture/release-signers.txt"

NAVA_RELEASE_KEYSTORE="$keystore" \
NAVA_RELEASE_STORE_PASS="$password" \
NAVA_RELEASE_KEY_ALIAS=nava \
  "$fixture/build.sh" --release > "$output/build.log" 2>&1 || {
    printf 'Disposable production build failed\n' >&2
    tail -10 "$output/build.log" >&2
    exit 1
  }

cp "$fixture/build/nava-tv.apk" "$output/nava-tv-production-candidate.apk"
printf '%s\n' "$fingerprint" > "$output/certificate-sha256.txt"
sha256sum "$output/nava-tv-production-candidate.apk" | cut -d' ' -f1 > "$output/apk-sha256.txt"

printf 'Disposable production candidate: %s\n' "$output/nava-tv-production-candidate.apk"
printf 'Certificate SHA-256: %s\n' "$fingerprint"
printf 'APK SHA-256: %s\n' "$(cat "$output/apk-sha256.txt")"
printf 'This key is disposable and must never sign a published release.\n'
