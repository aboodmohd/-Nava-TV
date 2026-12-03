#!/usr/bin/env bash
# Verify the pinned build-tool fingerprints and versions used by the local jobs.
set -euo pipefail
cd "$(dirname "$0")/.."

sdk="${NAVA_BUILD_TOOLS:-$HOME/.local/share/nava-build}"
android_sdk="${NAVA_ANDROID_SDK:-${ANDROID_HOME:-$HOME/.opt/toolchain/android-sdk}}"
java_bins=("$sdk"/jdk-*/bin)
jdk_bin=${java_bins[0]:-}
[[ -x "$jdk_bin/java" && -x "$jdk_bin/javac" ]] || {
  printf 'JDK not found under %s\n' "$sdk" >&2
  exit 1
}
version=$("$jdk_bin/java" -version 2>&1 | head -1)
[[ $version == *'21.0.6'* ]] || {
  printf 'Expected JDK 21.0.6, found %s\n' "$version" >&2
  exit 1
}

manifest=$(mktemp)
trap 'rm -f "$manifest"' EXIT
grep -v '^#' tests/ci-toolchain.sha256 > "$manifest"
(
  cd "$sdk"
  sha256sum --check --status "$manifest"
) || {
  printf 'Build-tool fingerprint mismatch under %s\n' "$sdk" >&2
  exit 1
}

tools_version=''
# sdkmanager installs a version-numbered directory and leaves `latest`
# pointing at whatever the SDK image shipped, so locate the installed pinned
# revision instead of assuming a single canonical path.
for candidate in "$android_sdk"/cmdline-tools/*/source.properties; do
  [[ -f "$candidate" ]] || continue
  if grep -q 'Pkg.Revision=22.0' "$candidate"; then
    tools_version=$candidate
    break
  fi
done
[[ -n "$tools_version" ]] || {
  printf 'Expected Android command-line tools 22.0\n' >&2
  exit 1
}
platform_version="$android_sdk/platforms/android-34/source.properties"
[[ -f "$platform_version" ]] && grep -q 'Pkg.Revision=3' "$platform_version" || {
  printf 'Expected Android platform 34 revision 3\n' >&2
  exit 1
}
printf 'Pinned toolchain verified: %s\n' "$version"
