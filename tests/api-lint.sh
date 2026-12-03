#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

if (( $# > 1 )); then
    printf 'Usage: %s [report.xml]\n' "$0" >&2
    exit 2
fi

sdk="${NAVA_ANDROID_SDK:-${ANDROID_HOME:-$HOME/.opt/toolchain/android-sdk}}"
jdk="${JAVA_HOME:-${NAVA_BUILD_TOOLS:-$HOME/.local/share/nava-build}/jdk-21}"
# `latest` points at whatever the SDK image shipped; prefer the pinned 22.0
# install so CI runs the same lint that was verified locally.
lint=''
for candidate in "$sdk"/cmdline-tools/*/bin/lint; do
  [[ -x "$candidate" ]] || continue
  lint=$candidate
  case "$candidate" in */cmdline-tools/22.0/*) break ;; esac
done
platform="$sdk/platforms/android-34/android.jar"
if [[ -z "$lint" || ! -f "$platform" || ! -x "$jdk/bin/javac" ]]; then
    printf 'Set NAVA_ANDROID_SDK to an SDK with command-line tools and Platform 34, and JAVA_HOME to a JDK.\n' >&2
    exit 1
fi

report="${1:-build/compatibility-lint.xml}"
mkdir -p "$(dirname "$report")"
classes="$(mktemp -d)"
trap 'find "$classes" -depth -delete' EXIT
mapfile -d '' -t sources < <(find src -name '*.java' -type f -print0)
"$jdk/bin/javac" --release 8 -classpath "$platform" -d "$classes" "${sources[@]}"
checks=NewApi,InlinedApi,MissingPermission,WrongConstant,UnsafeImplicitIntentLaunch,UnspecifiedRegisterReceiverFlag
ANDROID_HOME="$sdk" ANDROID_SDK_ROOT="$sdk" JAVA_HOME="$jdk" "$lint" \
    --exitcode --sources "$PWD/src" --classpath "$classes" \
    --check "$checks" --error "$checks" \
    --xml "$report" "$PWD"
printf 'Compatibility lint report: %s\n' "$report"
