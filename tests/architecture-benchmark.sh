#!/usr/bin/env bash
# Benchmark an already installed release-dev APK on a StarSat at 1080p.
set -euo pipefail

if (( $# < 1 || $# > 2 )); then
  printf 'Usage: %s ADB_SERIAL [new-evidence-directory]\n' "$0" >&2
  exit 2
fi

adb=("${ADB:-adb}" -s "$1")
if (( $# == 2 )); then
  mkdir -- "$2"
  output=$2
else
  output=$(mktemp -d "${TMPDIR:-/tmp}/nava-architecture.XXXXXXXX")
fi

test_directory=$(cd -- "$(dirname -- "$0")" && pwd)
production=tv.nava.home
development=tv.nava.home.dev
component=$development/tv.nava.home.MainActivity
fallback=com.gathin.tvhome/.MainActivity
cold_runs=${NAVA_COLD_RUNS:-5}
frame_runs=${NAVA_FRAME_RUNS:-3}
search_cycles=${NAVA_SEARCH_CYCLES:-8}

fail() {
  printf '%s\nEvidence directory: %s\n' "$1" "$output" >&2
  exit 1
}

[[ $cold_runs =~ ^[1-9][0-9]*$ &&
   $frame_runs =~ ^[1-9][0-9]*$ &&
   $search_cycles =~ ^[1-9][0-9]*$ ]] || fail 'Run counts must be positive integers.'

default_home() {
  "${adb[@]}" shell cmd package resolve-activity --brief --user 0 \
    -a android.intent.action.MAIN -c android.intent.category.HOME
}

capture_events() {
  local since=$1 name=$2
  "${adb[@]}" logcat -d -T "$since" -s ActivityTaskManager:I |
    awk '/(Displayed |Fully drawn ).*tv[.]nava[.]home[.]dev\//' > "$output/$name.txt"
}

assert_foreground() {
  local package=$1 record=$2
  for (( attempt=0; attempt<8; attempt++ )); do
    "${adb[@]}" shell dumpsys activity activities > "$record"
    if awk -v pkg="$package" '/topResumedActivity=|mResumedActivity[:=]/ {
          if (index($0, " " pkg "/")) found=1
        } END {exit !found}' "$record"; then
      return 0
    fi
    sleep 0.25
  done
  fail "Expected $package in foreground."
}

keys() {
  "${adb[@]}" shell input keyevent "$@"
}

cold_start() {
  local name=$1 before displayed_since
  "${adb[@]}" shell am start -W -n "$fallback" > "$output/$name-fallback.txt"
  grep -q 'Status: ok' "$output/$name-fallback.txt" || fail 'CleanYourTV did not launch.'
  "${adb[@]}" shell am force-stop "$development"
  if "${adb[@]}" shell pidof "$development" > "$output/$name-unexpected-pid.txt"; then
    fail 'Development process survived force-stop.'
  fi
  displayed_since=$("${adb[@]}" shell 'date "+%m-%d %H:%M:%S.000"' | tr -d '\r')
  capture_events "$displayed_since" "$name-startup-before"
  before=$(grep -c 'Fully drawn ' "$output/$name-startup-before.txt" || true)
  "${adb[@]}" shell am start -W -n "$component" > "$output/$name-am-start.txt"
  grep -q 'LaunchState: COLD' "$output/$name-am-start.txt" ||
    fail "Android did not report a cold launch for $name."
  grep -Eq 'TotalTime: [1-9][0-9]*' "$output/$name-am-start.txt" ||
    fail "Android did not report a launch duration for $name."

  # Allow the catalog to finish drawing before checking its log entry.
  sleep 1
  for (( attempt=0; attempt<8; attempt++ )); do
    capture_events "$displayed_since" "$name-startup"
    if [[ $(grep -c 'Fully drawn ' "$output/$name-startup.txt" || true) -gt $before ]]; then
      return 0
    fi
    sleep 0.25
  done
  printf 'No new Fully drawn event was observed for %s.\n' "$name" >&2
  printf '%s\n' "$name" >> "$output/missing-fully-drawn.txt"
}

home_workload() {
  keys 22 22 22 22 22 22 22 22 22 22 21 21 21 21 21 21 21 21 21 21
}

settings_workload() {
  # Sweep through tiles without activating settings or selecting volume.
  keys 22 20 21 20 22 19 21 19 22 20 21 20 22 19 21 19
}

search_workload() {
  local events=()
  for (( cycle=1; cycle<=search_cycles; cycle++ )); do
    # Type qwsa from the initial q position and delete it with the on-screen key.
    # Finish by returning the cursor to q for the next cycle.
    events+=(23 22 23 20 23 21 23 20 20 22 22 22 22 23 23 23 23 19 19 19 21 21 21 21)
  done
  # Keep a query visible in the captured screenshot.
  events+=(23 22 23 20 23 21 23)
  keys "${events[@]}"
}

benchmark_surface() {
  local surface=$1 run=$2 name="$1-$2" total
  cold_start "$name"
  case "$surface" in
    settings) keys 19 19 22 22 22 23 ;;
    search) keys 19 19 22 22 23 ;;
  esac
  sleep 0.5
  "${adb[@]}" shell dumpsys gfxinfo "$development" reset > "$output/$name-reset.txt"
  "${surface}_workload"
  sleep 0.5
  "${adb[@]}" shell dumpsys gfxinfo "$development" framestats > "$output/$name-frames.txt"
  "${adb[@]}" shell dumpsys meminfo "$development" > "$output/$name-memory.txt"
  "${adb[@]}" exec-out screencap -p > "$output/$name.png"
  [[ -s "$output/$name.png" ]] || fail "Screenshot $name is missing."
  assert_foreground "$development" "$output/$name-foreground.txt"

  total=$(awk '/^Total frames rendered:/ { print $4; exit }' "$output/$name-frames.txt")
  [[ $total =~ ^[1-9][0-9]*$ ]] || fail "$name produced no frame data."
  awk -f "$test_directory/frame-input-latency.awk" "$output/$name-frames.txt" |
    sort -n > "$output/$name-input-to-present.txt"
  printf '\n%s (run %s)\n' "$surface" "$run"
  awk '/^(Total frames rendered:|Janky frames:|50th percentile:|95th percentile:)/ {
        if (!seen[$1 " " $2 " " $3]++) print
      }' "$output/$name-frames.txt"
  grep -m 1 'TOTAL PSS:' "$output/$name-memory.txt"
  awk '
    { samples[NR]=$1 }
    END {
      if (NR) {
        p50=int((50 * NR + 99) / 100)
        p95=int((95 * NR + 99) / 100)
        printf "HandleInputStart to display present (n=%d): P50 %.3f ms, P95 %.3f ms\n",
          NR, samples[p50], samples[p95]
      } else print "HandleInputStart to display present: unavailable"
    }
  ' "$output/$name-input-to-present.txt"
}

printf 'Evidence directory: %s\n' "$output"
"${adb[@]}" shell wm size > "$output/display.txt"
"${adb[@]}" shell wm density >> "$output/display.txt"
grep -Fq 'Override size: 1920x1080' "$output/display.txt" ||
  fail 'Expected the installed 1920x1080 override.'
default_home > "$output/default-home-before.txt"
grep -Eq '^tv\.nava\.home/\.MainActivity[[:space:]]*$' "$output/default-home-before.txt" ||
  fail 'Expected production Nava TV to be default Home.'
"${adb[@]}" shell dumpsys package "$production" > "$output/production-before.txt"
"${adb[@]}" shell dumpsys package "$development" > "$output/release-dev-package.txt"
grep -Eq '^[[:space:]]+flags=\[' "$output/release-dev-package.txt" ||
  fail 'Development runtime flags could not be found.'
if grep -Eq 'flags=\[[^]]*\bDEBUGGABLE\b' "$output/release-dev-package.txt"; then
  fail 'Development APK is debuggable. Install the release-dev build first.'
fi
apk_path=$("${adb[@]}" shell pm path "$development" | tr -d '\r' |
  awk '/^package:/ { sub(/^package:/,""); print; exit }')
[[ -n "$apk_path" ]] || fail 'Development APK path could not be found.'
"${adb[@]}" shell sha256sum "$apk_path" > "$output/installed-release-dev-sha256.txt"
log_start=$("${adb[@]}" shell 'date "+%m-%d %H:%M:%S.000"' | tr -d '\r')
cleanup() {
  local status=$?
  if (( status != 0 )); then
    "${adb[@]}" logcat -d -T "$log_start" -b events -s am_crash am_anr \
      > "$output/crash-anr-on-failure.txt" 2>&1 || true
  fi
  keys 3 >/dev/null 2>&1 || true
}
trap cleanup EXIT

printf 'Cold launches: %s; batches per surface: %s; Search interactions per batch: %s keys\n' \
  "$cold_runs" "$frame_runs" "$((search_cycles * 24 + 7))"
for (( run=1; run<=cold_runs; run++ )); do
  cold_start "cold-$run"
  awk -v run="$run" '/TotalTime:/ { print "Cold start " run ": " $2 " ms" }' \
    "$output/cold-$run-am-start.txt"
  awk '/Fully drawn / { last=$0 } END { if (last != "") print last }' \
    "$output/cold-$run-startup.txt"
done

# Interleave surface batches to reduce systematic drift over the run.
for (( run=1; run<=frame_runs; run++ )); do
  for surface in home settings search; do
    benchmark_surface "$surface" "$run"
  done
done

keys 3 3 3
assert_foreground "$production" "$output/production-foreground-after.txt"
default_home > "$output/default-home-after.txt"
cmp -s "$output/default-home-before.txt" "$output/default-home-after.txt" ||
  fail 'Default Home resolution changed.'
"${adb[@]}" shell dumpsys package "$production" > "$output/production-after.txt"
for state in before after; do
  grep -E 'versionName=|versionCode=|codePath=|lastUpdateTime=' \
    "$output/production-$state.txt" > "$output/production-install-$state.txt"
done
cmp -s "$output/production-install-before.txt" "$output/production-install-after.txt" ||
  fail 'Production install metadata changed.'

capture_events "$log_start" startup-events
"${adb[@]}" logcat -d -T "$log_start" -b events -s am_crash am_anr > "$output/crash-anr-events.txt"
if grep -Eq 'am_(crash|anr).*[,[:space:]]tv\.nava\.home(\.dev)?[,[:space:]]' "$output/crash-anr-events.txt"; then
  fail 'Android reported a Nava TV crash or ANR.'
fi
printf '\nProduction Home verified. No Nava TV crash or ANR events matched.\n'
printf 'Review screenshots and launch timing completeness before comparing results.\n'
