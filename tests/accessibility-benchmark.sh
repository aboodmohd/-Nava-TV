#!/usr/bin/env bash
# Matched release-dev benchmarks with accessibility services disabled and enabled.
# "Enabled" means an isolated UiAutomation accessibility connection is held open
# for the duration; no global accessibility setting is changed.
set -euo pipefail
cd "$(dirname "$0")/.."

if (( $# < 2 )); then
  printf 'Usage: %s ADB_SERIAL EVIDENCE_DIR\n' "$0" >&2
  exit 2
fi
serial=$1
mkdir -p -- "$2"
output=$2
adb=("${ADB:-adb}" -s "$serial")

"${adb[@]}" shell pm list packages tv.nava.home.dev.test | grep -q '^package:' || {
  printf 'Install the dev test APK first (tests/android-instrumentation.sh --build-only + adb install)\n' >&2
  exit 1
}

export NAVA_COLD_RUNS=3
export NAVA_FRAME_RUNS=3
export NAVA_SEARCH_CYCLES=4
session_ms=300000

printf 'Baseline: accessibility disabled\n'
./tests/architecture-benchmark.sh "$serial" "$output/disabled" > "$output/disabled-console.txt" 2>&1

printf 'Matched run: accessibility connection held open\n'
"${adb[@]}" shell am instrument -w -r -e durationMs "$session_ms" \
  tv.nava.home.dev.test/.AccessibilitySession > "$output/accessibility-session.log" 2>&1 &
session_pid=$!
for (( attempt=0; attempt<40; attempt++ )); do
  grep -q 'ACCESSIBILITY_SESSION_READY' "$output/accessibility-session.log" && break
  sleep 0.25
done
grep -q 'ACCESSIBILITY_SESSION_READY' "$output/accessibility-session.log" || {
  kill "$session_pid" >/dev/null 2>&1 || true
  printf 'Accessibility session never became ready\n' >&2
  exit 1
}
./tests/architecture-benchmark.sh "$serial" "$output/enabled" > "$output/enabled-console.txt" 2>&1 || {
  wait "$session_pid" || true
  exit 1
}
# Close the isolated connection as soon as the matched run ends; its duration
# is deliberately longer than the benchmark so the entire run stays enabled.
"${adb[@]}" shell am force-stop tv.nava.home.dev.test
wait "$session_pid" || true
grep -q 'ACCESSIBILITY_SESSION_READY' "$output/accessibility-session.log" ||
  { printf 'Accessibility session log lost its ready marker\n' >&2; exit 1; }
printf 'Matched accessibility benchmarks written to %s\n' "$output"
