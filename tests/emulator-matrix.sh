#!/usr/bin/env bash
# Boot one Android TV AVD, smoke the release-dev launcher and restore its Home.
set -euo pipefail
cd "$(dirname "$0")/.."

if (( $# < 3 || $# > 4 )); then
  printf 'Usage: %s AVD_NAME PORT EVIDENCE_DIR [APK]\n' "$0" >&2
  exit 2
fi
avd=$1
port=$2
mkdir -p -- "$3"
output=$3
apk=${4:-$PWD/build/dev/nava-tv-dev-release.apk}
[[ -f "$apk" ]] || { printf 'Release-dev APK missing: %s\n' "$apk" >&2; exit 1; }

sdk="${NAVA_ANDROID_SDK:-${ANDROID_HOME:-$HOME/.opt/toolchain/android-sdk}}"
avd_home=${ANDROID_AVD_HOME:-$HOME/.android/avd}
export ANDROID_AVD_HOME=$avd_home
export JAVA_HOME=${JAVA_HOME:-$(ls -d "$HOME"/.local/share/nava-build/jdk-*/ | head -1)}
export ANDROID_HOME=$sdk
emulator="$sdk/emulator/emulator"
adb=("${ADB:-adb}" -s "emulator-$port")
serial="emulator-$port"
package=${NAVA_TEST_PACKAGE:-tv.nava.home.dev}
component=${NAVA_TEST_COMPONENT:-tv.nava.home.dev/tv.nava.home.MainActivity}

fail() { printf '%s\nEvidence: %s\n' "$1" "$output" >&2; exit 1; }

# Send key events one at a time. The launcher state machine depends on the
# exact order of the events, and a batched `input keyevent a b c` is not
# guaranteed to be delivered in order on every emulator image.
keys() {
  local code
  for code in "$@"; do
    "${adb[@]}" shell input keyevent "$code" >/dev/null 2>&1 || true
    sleep 0.12
  done
}

printf 'Booting %s on emulator-%s\n' "$avd" "$port"
"$emulator" -avd "$avd" -port "$port" -no-window -no-snapshot -no-audio -gpu swiftshader_indirect \
  > "$output/emulator.log" 2>&1 &
emu_pid=$!
cleanup() {
  local status=$?
  "${adb[@]}" shell input keyevent 3 >/dev/null 2>&1 || true
  kill "$emu_pid" >/dev/null 2>&1 || true
  wait "$emu_pid" >/dev/null 2>&1 || true
  if (( status != 0 )); then printf 'Emulator smoke failed with status %s\n' "$status" >&2; fi
}
trap cleanup EXIT

boot=0
for (( attempt=0; attempt<240; attempt++ )); do
  state=$("${ADB:-adb}" devices | awk -v s="$serial" '$1 == s && $2 == "device" { print $2 }')
  if [[ $state == device ]]; then
    boot=$("${adb[@]}" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r\n' || true)
    printf '%s %s\n' "$attempt" "$boot" >> "$output/boot-poll.txt"
    [[ $boot == 1 ]] && break
  fi
  sleep 1
done
[[ $boot == 1 ]] || fail 'Emulator did not finish booting.'

"${adb[@]}" shell getprop ro.build.version.sdk | tr -d '\r' > "$output/api.txt"
"${adb[@]}" shell getprop ro.product.model | tr -d '\r' > "$output/model.txt"
"${adb[@]}" shell wm size | tr -d '\r' > "$output/display.txt"
printf 'API %s, model %s\n' "$(cat "$output/api.txt")" "$(cat "$output/model.txt")"

# --- Accessibility helpers ----------------------------------------------------
dump_tree() {
  local name=$1 remote=/sdcard/nava-$1.xml
  "${adb[@]}" shell uiautomator dump "$remote" >/dev/null 2>&1 || true
  "${adb[@]}" shell cat "$remote" > "$output/$name.xml" 2>/dev/null || true
}

# Screen changes are animated, so a fixed sleep races the transition and can
# capture the previous screen. Poll the accessibility tree for the marker
# instead and only fail when the screen never appears.
wait_for_screen() {
  local marker=$1 name=$2 attempt=0
  while (( attempt < 60 )); do
    dump_tree "$name"
    if grep -Fq "$marker" "$output/$name.xml"; then
      return 0
    fi
    sleep 0.25
    attempt=$((attempt + 1))
  done
  return 1
}

# A foreign window (a system Settings panel, for example) would otherwise be
# dumped and mistaken for the launcher, which is exactly how the API 29 run
# passed while showing the system Wi-Fi settings. The root node carries the
# package that owns the foreground window.
#
# The owner is the package of the first node in the dump. It is extracted with
# awk rather than `grep | head -1`: the dump is a single line, so grep -m1
# keeps matching it, and head closing the pipe early sends SIGPIPE to grep,
# which under `set -e` with `pipefail` aborts the script with status 141.
assert_own_tree() {
  local name=$1 owner
  owner=$(awk 'match($0, /<node [^>]*package="[^"]*"/) {
             owner = substr($0, RSTART, RLENGTH)
             sub(/^.*package="/, "", owner)
             sub(/"$/, "", owner)
             print owner
             exit
           }' "$output/$name.xml")
  [[ "$owner" == "$package" ]] ||
    fail "$name tree belongs to '$owner', not '$package'; the launcher lost the foreground"
}

# `am start -W` reports "Status: timeout" when the activity is up but has not
# reported a fully drawn frame inside its fixed window, which is common on a
# freshly booted software rendered emulator. Confirm the launch through the
# accessibility tree instead of trusting the -W status.
launch_and_wait() {
  local log=$1
  "${adb[@]}" shell am start -n "$component" > "$log" 2>&1 || true
  wait_for_screen 'Nava TV launcher' home || fail 'Launcher did not reach its Home screen.'
}

# A fresh process resets the launcher to Home with the focus on the catalog.
restart_app() {
  "${adb[@]}" shell am force-stop "$package"
  launch_and_wait /dev/null
}

# --- Remote navigation --------------------------------------------------------
# Nava TV is a custom Canvas view. It has no touch handler at all: its only
# input path is D-pad key events, exactly like a TV remote. The harness
# therefore drives it with key events and verifies every screen through the
# accessibility tree.
#
# The previous version of this script tapped the tab bar and used a fixed key
# sequence. Both were wrong:
#   * A tap cannot reach a Canvas view without a touch handler, so the tab
#     taps never did anything.
#   * The selected tab index is preserved across screens. After visiting Store,
#     two RIGHT presses moved from Home to Settings instead of Search, and the
#     trailing CENTER presses opened the system Wi-Fi settings over the
#     launcher. On the API 29 image that activity failed to open silently, so
#     the suite passed without ever rendering the Search screen.
#
# open_tab drives the same path a remote user takes: lift focus from the
# catalog to the tab bar, reset the tab index to Home, step right to the
# wanted tab and press CENTER.
open_tab() {
  local index=$1 step
  keys 19 19          # catalog -> tab bar
  keys 21 21 21      # tab index -> Home
  for ((step=0; step<index; step++)); do keys 22; done
  keys 23             # open the selected tab
}

# --- Set up -------------------------------------------------------------------
# The system's own Home activity is only selected after the emulator finishes
# provisioning, so the first resolution can still point at the AOSP fallback
# home. Settle the resolution before taking the baseline: otherwise the
# comparison records the system's own startup transition instead of a change
# made by Nava TV.
resolve_home() {
  "${adb[@]}" shell cmd package resolve-activity --brief --user 0 \
    -a android.intent.action.MAIN -c android.intent.category.HOME 2>/dev/null | tr -d '\r' || true
}

wait_for_stable_home() {
  local previous='' current='' attempt=0
  while (( attempt < 30 )); do
    current=$(resolve_home)
    if [[ -n "$current" && "$current" == "$previous" ]]; then
      printf '%s\n' "$current" > "$1"
      return 0
    fi
    previous=$current
    sleep 1
    attempt=$((attempt + 1))
  done
  printf '%s\n' "$current" > "$1"
}

wait_for_stable_home "$output/home-before.txt"
"${adb[@]}" install -r "$apk" > "$output/install.txt" 2>&1
grep -q Success "$output/install.txt" || fail 'Release-dev APK did not install.'
sha256sum "$apk" > "$output/apk-sha256.txt"

launch_and_wait "$output/launch.txt"
printf 'Home accessible nodes: %s\n' "$(grep -o '<node' "$output/home.xml" | wc -l)"
for label in Home Store Search Settings; do
  grep -q "$label" "$output/home.xml" || fail "Home tree is missing $label"
done

restart_app
open_tab 1
wait_for_screen 'Back to Home' store || fail 'Store screen did not appear'
assert_own_tree store
"${adb[@]}" exec-out screencap -p > "$output/store.png"

restart_app
open_tab 2
wait_for_screen 'Search query' search || fail 'Search screen did not appear'
keys 22 22 22 22 22   # keyboard row 2 "qwertyuiop", key 0 -> key 5 ('y')
keys 23                # type 'y'
wait_for_screen 'Search query, y' search || fail 'Search screen did not accept the typed query'
assert_own_tree search
"${adb[@]}" exec-out screencap -p > "$output/search.png"

restart_app
open_tab 3
wait_for_screen 'Close Quick Settings' settings || fail 'Quick Settings did not appear'
assert_own_tree settings
printf 'Quick Settings accessible nodes: %s\n' "$(grep -o '<node' "$output/settings.xml" | wc -l)"
grep -Fq 'Volume,' "$output/settings.xml" ||
  fail 'Quick Settings tree is missing its volume control'
"${adb[@]}" exec-out screencap -p > "$output/settings.png"

"${adb[@]}" shell am force-stop "$package"
launch_and_wait "$output/relaunch.txt"
sleep 1
keys 3
sleep 1
wait_for_stable_home "$output/home-after.txt"
cmp -s "$output/home-before.txt" "$output/home-after.txt" || fail 'Default Home changed in the emulator.'
"${adb[@]}" logcat -d -b events -s am_crash am_anr > "$output/crash-anr.txt" 2>&1 || true
if grep -Eq 'am_(crash|anr).*[,[:space:]]tv\.nava\.home(\.dev)?[,[:space:]]' "$output/crash-anr.txt"; then
  fail 'Nava TV crash or ANR in emulator run.'
fi
printf 'Emulator smoke passed for %s\n' "$avd"
