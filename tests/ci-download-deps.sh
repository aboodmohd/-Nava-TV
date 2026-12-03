#!/usr/bin/env bash
# Download the pinned R8 artifact and verify its SHA-256 before it is used.
set -euo pipefail
cd "$(dirname "$0")/.."

sdk="${NAVA_BUILD_TOOLS:-$HOME/.local/share/nava-build}"
# Google's Maven repository is the publishing home of com.android.tools; the
# Central copy of 8.13.17 has since been removed, so pin the source here.
url=${NAVA_R8_URL:-https://maven.google.com/com/android/tools/r8/8.13.17/r8-8.13.17.jar}
expected=$(awk '$2 == "r8.jar" { print $1 }' tests/ci-toolchain.sha256)
[[ -n "$expected" ]] || { printf 'No pinned r8.jar hash\n' >&2; exit 1; }

if [[ -f "$sdk/r8.jar" ]] && [[ "$(sha256sum "$sdk/r8.jar" | awk '{print $1}')" == "$expected" ]]; then
  printf 'Pinned R8 already present\n'
  exit 0
fi

mkdir -p "$sdk"
archive=$(mktemp)
trap 'rm -f "$archive"' EXIT
curl -fsSL --retry 3 --connect-timeout 15 "$url" -o "$archive"
actual=$(sha256sum "$archive" | awk '{print $1}')
[[ "$actual" == "$expected" ]] || {
  printf 'R8 checksum mismatch: expected %s, got %s\n' "$expected" "$actual" >&2
  exit 1
}
mv "$archive" "$sdk/r8.jar"
trap - EXIT
printf 'Verified R8 8.13.17 written to %s\n' "$sdk/r8.jar"
