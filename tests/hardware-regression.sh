#!/usr/bin/env bash
# Run on a StarSat with the development APK already installed.
set -euo pipefail

if (( $# < 1 || $# > 2 )); then
  printf 'Usage: %s ADB_SERIAL [new-evidence-directory]\n' "$0" >&2
  exit 2
fi

adb=("${ADB:-adb}" -s "$1")
if (( $# == 2 )); then
  mkdir -p -- "$2"
  output=$2
else
  output=$(mktemp -d "${TMPDIR:-/tmp}/nava-hardware.XXXXXXXX")
fi
production=tv.nava.home
dev=tv.nava.home.dev
fallback=com.gathin.tvhome
production_component=$production/.MainActivity
dev_component=$dev/tv.nava.home.MainActivity
test_directory=$(cd -- "$(dirname -- "$0")" && pwd)
fallback_component=$fallback/.MainActivity
cold_runs=${NAVA_COLD_RUNS:-5}
frame_runs=${NAVA_FRAME_RUNS:-3}
[[ $cold_runs =~ ^[1-9][0-9]*$ && $frame_runs =~ ^[1-9][0-9]*$ ]] || {
  printf 'Run counts must be positive integers.\n' >&2
  exit 2
}

fail() {
  printf '%s\nEvidence directory: %s\n' "$1" "$output" >&2
  exit 1
}

assert_default_home() {
  local record=$1
  "${adb[@]}" shell cmd package resolve-activity --brief --user 0 \
    -a android.intent.action.MAIN -c android.intent.category.HOME > "$record"
  grep -Eq '^tv\.nava\.home/\.(MainActivity)[[:space:]]*$' "$record" ||
    fail 'Production Nava TV does not resolve as default Home.'
}

expect_foreground() {
  local package=$1 record=$2
  for (( attempt=0; attempt<8; attempt++ )); do
    "${adb[@]}" shell dumpsys activity activities > "$record"
    if grep -E 'topResumedActivity=|mResumedActivity[:=]' "$record" |
        grep -Fq " $package/"; then
      return 0
    fi
    sleep 0.25
  done
  fail "Expected $package in foreground."
}

start() {
  local component=$1 log=$2
  "${adb[@]}" shell am start -W -n "$component" > "$log"
  grep -q 'Status: ok' "$log" || fail "Android failed to launch $component."
}

cold_start() {
  local log=$1
  start "$fallback_component" "$output/fallback-before-cold.txt"
  "${adb[@]}" shell am force-stop "$dev"
  if "${adb[@]}" shell pidof "$dev" >> "$output/unexpected-dev-pid.txt"; then
    fail 'Development process remained alive following force-stop.'
  fi
  start "$dev_component" "$log"
  grep -q 'LaunchState: COLD' "$log" || fail 'Android did not report a cold launch.'
  grep -Eq 'TotalTime: [1-9][0-9]*' "$log" || fail 'Cold launch timing is missing.'
}

keys() {
  "${adb[@]}" shell input keyevent "$@"
}

screenshot() {
  "${adb[@]}" exec-out screencap -p > "$output/$1.png"
  [[ -s "$output/$1.png" ]] || fail "Screenshot $1 is missing."
}

printf 'Evidence directory: %s\n' "$output"
"${adb[@]}" shell wm size > "$output/display.txt"
grep -Fq 'Override size: 1920x1080' "$output/display.txt" ||
  fail 'Expected the existing 1920x1080 override. Display settings were not changed.'
assert_default_home "$output/default-home-before.txt"
"${adb[@]}" shell dumpsys package "$production" > "$output/production-package-before.txt"
# The production install is not modified by this harness. The exact version is
# not pinned: after the owner publishes a release it changes, and the
# before/after metadata comparison below is what proves it was untouched.
production_version_code=$(sed -n 's/.*versionCode=\([0-9][0-9]*\).*/\1/p' \
  "$output/production-package-before.txt" | head -1)
[[ -n "$production_version_code" ]] && (( production_version_code >= 2 )) ||
  fail 'Expected the production Nava TV install (versionCode 2 or newer).'
"${adb[@]}" shell pm path "$dev" > "$output/dev-package.txt"
grep -q '^package:' "$output/dev-package.txt" || fail 'Development APK is not installed.'
log_start=$("${adb[@]}" shell 'date "+%m-%d %H:%M:%S.000"' | tr -d '\r')
cleanup() {
  local status=$?
  if (( status != 0 )); then
    "${adb[@]}" logcat -d -T "$log_start" -b events -s am_crash am_anr \
      > "$output/crash-anr-on-failure.txt" 2>&1 || true
  fi
  "${adb[@]}" shell input keyevent 3 >/dev/null 2>&1 || true
}
trap cleanup EXIT

start "$fallback_component" "$output/fallback-start.txt"
expect_foreground "$fallback" "$output/fallback-foreground.txt"
keys 3 3 3
expect_foreground "$production" "$output/production-foreground-before.txt"

for (( run=1; run<=cold_runs; run++ )); do
  cold_start "$output/cold-$run.txt"
done
expect_foreground "$dev" "$output/dev-foreground.txt"

# Preserve the baseline input pattern. Each run starts from a fresh dev process.
for (( run=1; run<=frame_runs; run++ )); do
  if (( run > 1 )); then
    cold_start "$output/frame-start-$run.txt"
  fi
  sleep 1
  screenshot "home-$run"
  "${adb[@]}" shell dumpsys meminfo "$dev" > "$output/home-memory-$run.txt"
  pid=$("${adb[@]}" shell pidof "$dev" | tr -d '\r')
  "${adb[@]}" shell top -b -n 4 -d 1 -p "$pid" > "$output/cpu-idle-$run.txt"

  "${adb[@]}" shell dumpsys gfxinfo "$dev" reset > /dev/null
  "${adb[@]}" shell top -b -n 6 -d 1 -p "$pid" > "$output/cpu-navigation-$run.txt" &
  cpu_sampler=$!
  keys 22 22 22 22 22 22 22 22 22 22 21 21 21 21 21 21 21 21 21 21
  keys 19 19 22 22 23
  keys 23 22 23 20 23 21 23
  sleep 0.4
  screenshot "search-$run"
  keys 4 22 23
  sleep 0.5
  screenshot "settings-$run"
  "${adb[@]}" shell dumpsys gfxinfo "$dev" framestats > "$output/frames-$run.txt"
  "${adb[@]}" shell dumpsys meminfo "$dev" > "$output/settings-memory-$run.txt"
  wait "$cpu_sampler"
done

keys 4 21 21 23
sleep 0.3
keys 22 22 22 22 22 22 22 22
sleep 0.4
screenshot store-right-edge
keys 22
sleep 0.4
screenshot store-after-right
expect_foreground "$dev" "$output/store-foreground.txt"
if command -v magick >/dev/null 2>&1; then
  # Compare the Store hero and tile grid, away from the header clock.
  for shot in store-right-edge store-after-right; do
    magick "$output/$shot.png" -crop 1730x690+95+160 +repage rgba:- |
      sha256sum | cut -d ' ' -f 1 > "$output/$shot.sha256"
  done
  cmp -s "$output/store-right-edge.sha256" "$output/store-after-right.sha256" ||
    fail 'The Store changed after pressing Right on the last tile in the row.'
  printf 'Store row boundary kept the same visual selection.\n'
else
  printf 'Store edge screenshots saved. Automated image comparison needs ImageMagick.\n'
fi

keys 3 3 3
expect_foreground "$production" "$output/production-foreground-after.txt"
assert_default_home "$output/default-home-after.txt"
"${adb[@]}" shell dumpsys package "$production" > "$output/production-package-after.txt"
for state in before after; do
  grep -E 'versionName=|versionCode=|codePath=|lastUpdateTime=' \
    "$output/production-package-$state.txt" > "$output/production-install-$state.txt"
done
cmp -s "$output/production-install-before.txt" "$output/production-install-after.txt" ||
  fail 'Production install metadata changed during the run.'

"${adb[@]}" logcat -d -T "$log_start" -b events -s am_crash am_anr > "$output/crash-anr-events.txt"
"${adb[@]}" logcat -d -T "$log_start" -s ActivityTaskManager:I |
  awk '/(Displayed |Fully drawn ).*tv[.]nava[.]home[.]dev\//' > "$output/dev-startup-events.txt"
if grep -Eq 'am_(crash|anr).*[,[:space:]]tv\.nava\.home(\.dev)?[,[:space:]]' "$output/crash-anr-events.txt"; then
  fail 'Android recorded a Nava TV crash or ANR.'
fi

for (( run=1; run<=cold_runs; run++ )); do
  awk -v run="$run" '/TotalTime:/ {print "Cold start " run ": " $2 " ms"}' "$output/cold-$run.txt"
done
for (( run=1; run<=frame_runs; run++ )); do
  printf '\nNavigation run %s\n' "$run"
  grep -E 'Total frames rendered: [1-9][0-9]*' "$output/frames-$run.txt" > /dev/null ||
    fail "Navigation run $run has no frame data."
  grep -m 1 '^Total frames rendered:' "$output/frames-$run.txt"
  grep -m 1 '^Janky frames:' "$output/frames-$run.txt"
  grep -m 1 '^50th percentile:' "$output/frames-$run.txt"
  grep -m 1 '^95th percentile:' "$output/frames-$run.txt"
  awk -f "$test_directory/frame-input-latency.awk" "$output/frames-$run.txt" |
    sort -n > "$output/input-to-present-$run.txt"
  awk '
    { sample[NR] = $1 }
    END {
      if (NR) {
        p50 = int((50 * NR + 99) / 100)
        p95 = int((95 * NR + 99) / 100)
        printf "HandleInputStart to display present (n=%d): P50 %.3f ms, P95 %.3f ms\n",
          NR, sample[p50], sample[p95]
      } else {
        print "HandleInputStart to display present: unavailable for this run"
      }
    }
  ' "$output/input-to-present-$run.txt"
  grep -m 1 'TOTAL PSS:' "$output/home-memory-$run.txt"
  grep -m 1 'TOTAL PSS:' "$output/settings-memory-$run.txt"
done

printf '\nProduction Home and fallback verified. No Nava TV crash or ANR events matched.\n'
printf 'Inspect the screenshots for screen and focus correctness. Evidence directory: %s\n' "$output"
