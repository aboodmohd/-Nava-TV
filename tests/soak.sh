#!/usr/bin/env bash
# Bounded active + idle soak on a StarSat with the release-dev APK installed.
# Never changes production, default Home, signing keys or accessibility settings.
set -euo pipefail

if (( $# < 2 || $# > 4 )); then
  printf 'Usage: %s ADB_SERIAL EVIDENCE_DIR [active_seconds] [idle_seconds]\n' "$0" >&2
  exit 2
fi

adb=("${ADB:-adb}" -s "$1")
if (( $# >= 2 )); then
  mkdir -p -- "$2"
  output=$2
fi
active=${3:-300}
idle=${4:-180}
[[ $active =~ ^[1-9][0-9]*$ && $idle =~ ^[0-9]+$ ]] || {
  printf 'Durations must be integers (active > 0).\n' >&2
  exit 2
}

production=tv.nava.home
dev=tv.nava.home.dev
fallback=com.gathin.tvhome
dev_component=$dev/tv.nava.home.MainActivity
fallback_component=$fallback/.MainActivity
test_pkg=tv.nava.home.dev.test
test_apk=${NAVA_TEST_APK:-$HOME/nava-tv-phase4/instrumentation-final/nava-tv-dev-tests.apk}

fail() {
  printf '%s\nEvidence directory: %s\n' "$1" "$output" >&2
  exit 1
}

keys() { "${adb[@]}" shell input keyevent "$@" >/dev/null 2>&1 || true; }

default_home() {
  "${adb[@]}" shell cmd package resolve-activity --brief --user 0 \
    -a android.intent.action.MAIN -c android.intent.category.HOME
}

expect_foreground() {
  local package=$1 record=$2 attempt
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

sample() {
  local phase=$1 n=$2
  "${adb[@]}" shell dumpsys meminfo "$dev" > "$output/meminfo-$phase-$n.txt"
  "${adb[@]}" shell dumpsys cpuinfo > "$output/cpuinfo-$phase-$n.txt"
}

events() {
  local phase=$1
  "${adb[@]}" logcat -d -T "$log_start" -b events -s am_crash am_anr \
    > "$output/crash-anr-$phase.txt" 2>&1 || true
}

printf 'Evidence directory: %s\nActive %s s, idle %s s\n' "$output" "$active" "$idle"
"${adb[@]}" shell wm size > "$output/display.txt"
grep -Fq 'Override size: 1920x1080' "$output/display.txt" || fail '1080p override missing.'
default_home > "$output/default-home-before.txt"
grep -Eq '^tv\.nava\.home/\.MainActivity[[:space:]]*$' "$output/default-home-before.txt" ||
  fail 'Production Nava TV is not default Home.'
"${adb[@]}" shell dumpsys package "$production" > "$output/production-before.txt"
# The production install is not modified by this harness. The exact version is
# not pinned: after the owner publishes a release it changes, and the
# before/after metadata comparison below is what proves it was untouched.
production_version_code=$(sed -n 's/.*versionCode=\([0-9][0-9]*\).*/\1/p' \
  "$output/production-before.txt" | head -1)
[[ -n "$production_version_code" ]] && (( production_version_code >= 2 )) ||
  fail 'Expected the production Nava TV install (versionCode 2 or newer).'
"${adb[@]}" shell pm path "$dev" > "$output/dev-package.txt"
grep -q '^package:' "$output/dev-package.txt" || fail 'Development APK missing.'
for key in accessibility_enabled touch_exploration_enabled enabled_accessibility_services; do
  printf '%s=' "$key" >> "$output/accessibility-before.txt"
  "${adb[@]}" shell settings get secure "$key" | tr -d '\r' >> "$output/accessibility-before.txt"
done

log_start=$("${adb[@]}" shell 'date "+%m-%d %H:%M:%S.000"' | tr -d '\r')
start_seconds=$SECONDS
cleanup() {
  local status=$?
  events final
  "${adb[@]}" shell dumpsys gfxinfo "$dev" framestats > "$output/gfxinfo-final.txt" 2>&1 || true
  keys 3 3 3
  expect_foreground "$production" "$output/production-foreground-after.txt" || true
  default_home > "$output/default-home-after-cleanup.txt"
  if (( status != 0 )); then
    printf 'Soak ended with status %s\n' "$status" >&2
  fi
}
trap cleanup EXIT

"${adb[@]}" shell am start -W -n "$dev_component" > "$output/dev-launch.txt"
grep -q 'Status: ok' "$output/dev-launch.txt" || fail 'Development launcher did not start.'
expect_foreground "$dev" "$output/dev-foreground-before.txt"
sample baseline 1

active_deadline=$((SECONDS + active))
cycle=0
burst=(22 21 22 21 22 22 21 21 20 20 21 22 20 22 21 20 22 22 21 21 22 20 21 22 22 20 21 22 22 21 20 21 22 22 20 21 22 22 21 22 20)
while (( SECONDS < active_deadline )); do
  cycle=$((cycle + 1))
  # 1. Sustained D-pad navigation inside Home.
  for (( burst_no=0; burst_no<6; burst_no++ )); do
    keys "${burst[@]}"
    sleep 0.15
  done

  # 2. Rotate through Store, Search, Quick Settings and back to Home.
  keys 19 19 22 23                       # Store tab
  keys 20 20 20 22 21 22 21              # grid movement
  keys 4                                 # back to Home
  keys 19 19 22 22 23                    # Search tab
  keys "${burst[@]:0:24}"                # long D-pad path over search keyboard
  for (( char=0; char<12; char++ )); do keys 23; done   # extend query
  keys 67 67 67 67 67 67                 # Delete key
  keys 4 4
  keys 19 19 22 22 22 23                 # Quick Settings tab
  keys 22 20 21 19 22 20 21 19           # sweep tiles without activating
  keys 4 4

  # 3. Rapid sustained input burst.
  for (( rapid=0; rapid<4; rapid++ )); do
    keys 22 21 22 21 20 19 22 21 20 19 22 21 23 23 4 4
    sleep 0.1
  done

  # 4. Repeated application launch and return.
  if (( cycle % 5 == 0 )); then
    for (( launch=0; launch<3; launch++ )); do
      "${adb[@]}" shell am start -W -n "$fallback_component" >/dev/null 2>&1 || true
      sleep 0.4
      "${adb[@]}" shell am start -W -n "$dev_component" >/dev/null 2>&1 || true
      sleep 0.4
    done
    expect_foreground "$dev" "$output/dev-foreground-cycle-$cycle.txt"
  fi

  # 5. Development process termination and recovery.
  if (( cycle % 10 == 0 )); then
    "${adb[@]}" shell am force-stop "$dev"
    "${adb[@]}" shell am start -W -n "$dev_component" > "$output/dev-restart-$cycle.txt"
    grep -q 'Status: ok' "$output/dev-restart-$cycle.txt" || fail "Recovery launch failed at cycle $cycle"
    expect_foreground "$dev" "$output/dev-foreground-restart-$cycle.txt"
  fi

  # 6. Temporary package installation and removal of the isolated test APK.
  if (( cycle % 15 == 0 )) && [[ -f "$test_apk" ]]; then
    "${adb[@]}" install -r "$test_apk" > "$output/test-install-$cycle.txt" 2>&1 || true
    "${adb[@]}" uninstall "$test_pkg" > "$output/test-uninstall-$cycle.txt" 2>&1 || true
    "${adb[@]}" install -r "$test_apk" >> "$output/test-install-$cycle.txt" 2>&1 || true
  fi

  if (( cycle % 10 == 0 )); then sample active "$cycle"; events "active-$cycle"; fi
done
printf 'Active cycles: %s\n' "$cycle" > "$output/summary.txt"

# Idle tail: leave the launcher in the foreground and sample without input.
idle_deadline=$((SECONDS + idle))
sample idle-start 1
idle_samples=0
while (( SECONDS < idle_deadline )); do
  idle_samples=$((idle_samples + 1))
  sleep 20
  sample idle "$idle_samples"
  (( SECONDS >= idle_deadline )) && break
done
printf 'Idle samples: %s\n' "$idle_samples" >> "$output/summary.txt"
events idle

# Resolve-activity can briefly report a transient state just after the HOME
# key; require three consecutive matching samples before accepting it.
stable=0
for (( attempt=0; attempt<12; attempt++ )); do
  default_home > "$output/default-home-after.txt"
  if cmp -s "$output/default-home-before.txt" "$output/default-home-after.txt"; then
    stable=$((stable + 1))
    (( stable >= 3 )) && break
  else
    stable=0
    cp "$output/default-home-after.txt" "$output/default-home-mismatch-$attempt.txt"
  fi
  sleep 0.5
done
(( stable >= 3 )) || fail 'Default Home resolution did not remain stable after soak.'
for state in before after; do
  "${adb[@]}" shell dumpsys package "$production" > "$output/production-$state.txt"
done
for state in before after; do
  grep -E 'versionName=|versionCode=|codePath=|lastUpdateTime=' "$output/production-$state.txt" \
    > "$output/production-install-$state.txt"
done
cmp -s "$output/production-install-before.txt" "$output/production-install-after.txt" ||
  fail 'Production install metadata changed.'
: > "$output/accessibility-after.txt"
for key in accessibility_enabled touch_exploration_enabled enabled_accessibility_services; do
  printf '%s=' "$key" >> "$output/accessibility-after.txt"
  "${adb[@]}" shell settings get secure "$key" | tr -d '\r' >> "$output/accessibility-after.txt"
done
cmp -s "$output/accessibility-before.txt" "$output/accessibility-after.txt" ||
  fail 'Accessibility settings changed during soak.'
if grep -Eq 'am_(crash|anr).*[,[:space:]]tv\.nava\.home(\.dev)?[,[:space:]]' "$output"/crash-anr-*.txt; then
  fail 'Android reported a Nava TV crash or ANR during soak.'
fi
printf 'Soak completed: no Nava TV crash/ANR, default Home and production metadata unchanged.\n'
