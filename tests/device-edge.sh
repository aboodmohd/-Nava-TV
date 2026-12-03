#!/usr/bin/env bash
# Regression checks that mutate only development app data and a temporary fixture app.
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
  output=$(mktemp -d "${TMPDIR:-/tmp}/nava-device-edge.XXXXXXXX")
fi
sdk=${NAVA_BUILD_TOOLS:-$HOME/.local/share/nava-build}
jdk=("$sdk"/jdk-*/bin/java)
platform=("$sdk"/android-*/android.jar)
aapt=("$sdk"/android-*/aapt2)
signer="$(dirname "${aapt[0]}")/apksigner"
repo=$(cd -- "$(dirname -- "$0")/.." && pwd)
key="$repo/build/dev/nava-dev.keystore"
dev=tv.nava.home.dev
component=$dev/tv.nava.home.MainActivity
fixture="tv.nava.phase2fixture.f$(date +%s)p$$"
fixture_label='Q Nava Fixture'
preferences=(shared_prefs/nava.xml shared_prefs/nava.xml.bak)
prefs_changed=0
fixture_started=0
work=$(mktemp -d "${TMPDIR:-/tmp}/nava-edge-private.XXXXXXXX")

fail() {
  printf '%s\nEvidence directory: %s\n' "$1" "$output" >&2
  exit 1
}

restore_preferences() {
  local file backup
  "${adb[@]}" shell am force-stop "$dev" || return
  for file in "${preferences[@]}"; do
    backup="$work/${file##*/}"
    if [[ -f "$backup" ]]; then
      "${adb[@]}" shell -T "run-as $dev sh -c 'mkdir -p shared_prefs && cat > $file'" \
        < "$backup" || return
      "${adb[@]}" exec-out run-as "$dev" cat "$file" > "$work/restored.xml" || return
      cmp -s "$backup" "$work/restored.xml" || return
    else
      "${adb[@]}" shell "run-as $dev sh -c 'test ! -e $file || unlink $file'" || return
      "${adb[@]}" shell run-as "$dev" test ! -e "$file" || return
    fi
  done
}

cleanup() {
  local status=$?
  trap - EXIT
  if (( fixture_started )); then
    if "${adb[@]}" shell pm path "$fixture" | grep -q '^package:'; then
      "${adb[@]}" uninstall "$fixture" > "$output/fixture-cleanup.txt" 2>&1 || status=1
    else
      "${adb[@]}" get-state >/dev/null 2>&1 || status=1
    fi
  fi
  if (( prefs_changed )); then
    if restore_preferences; then
      printf 'Development preference files restored and verified.\n'
    else
      printf 'Could not verify development preference restoration. Local backup retained at %s\n' "$work" >&2
      status=1
      exit "$status"
    fi
  fi
  for temporary_file in "$work"/*; do
    if [[ -f "$temporary_file" ]]; then
      unlink "$temporary_file" || status=1
    fi
  done
  rmdir -- "$work" || status=1
  exit "$status"
}
trap cleanup EXIT

for command in magick tesseract; do
  command -v "$command" > /dev/null || fail "Install $command to verify the on-screen fixture label."
done
[[ -x "${jdk[0]}" && -x "${aapt[0]}" && -x "$signer" && -f "${platform[0]}" && -f "$key" ]] ||
  fail 'The SDK and original development keystore must be available. Run the development build first.'

resolve_home() {
  "${adb[@]}" shell cmd package resolve-activity --brief --user 0 \
    -a android.intent.action.MAIN -c android.intent.category.HOME
}
resolve_home > "$output/default-home-before.txt"
grep -Eq '^tv\.nava\.home/\.MainActivity[[:space:]]*$' "$output/default-home-before.txt" ||
  fail 'Expected production Nava TV as default Home.'
"${adb[@]}" shell wm size > "$output/display.txt"
grep -Fq 'Override size: 1920x1080' "$output/display.txt" ||
  fail 'Expected the existing 1920x1080 override for screenshot assertions.'
"${adb[@]}" shell run-as "$dev" id > "$output/dev-run-as.txt" ||
  fail 'The development APK must be installed and debuggable.'
if "${adb[@]}" shell pm path "$fixture" | grep -q '^package:'; then
  fail 'The generated fixture package name already exists.'
fi

cat > "$work/AndroidManifest.xml" <<MANIFEST
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="$fixture"
    android:versionCode="1" android:versionName="1">
    <uses-sdk android:minSdkVersion="26" android:targetSdkVersion="34" />
    <application android:label="$fixture_label" android:hasCode="false">
        <activity android:name="android.app.Activity" android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LEANBACK_LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>
MANIFEST
"${aapt[0]}" link -I "${platform[0]}" --manifest "$work/AndroidManifest.xml" \
  -o "$work/unsigned.apk"
export JAVA_HOME
JAVA_HOME=$(dirname "$(dirname "${jdk[0]}")")
export PATH="$JAVA_HOME/bin:$PATH"
"$signer" sign --ks "$key" --ks-pass pass:android --ks-key-alias nava-dev \
  --out "$work/fixture.apk" "$work/unsigned.apk"
"$signer" verify "$work/fixture.apk"
[[ $("${aapt[0]}" dump packagename "$work/fixture.apk") == "$fixture" ]] ||
  fail 'Fixture APK package did not match the generated test package.'

log_start=$("${adb[@]}" shell 'date "+%m-%d %H:%M:%S.000"' | tr -d '\r')
"${adb[@]}" shell am force-stop "$dev"
for file in "${preferences[@]}"; do
  if "${adb[@]}" shell run-as "$dev" test -f "$file"; then
    "${adb[@]}" exec-out run-as "$dev" cat "$file" > "$work/${file##*/}"
  else
    "${adb[@]}" shell run-as "$dev" test ! -e "$file" ||
      fail 'Unexpected development preferences file type.'
  fi
done

cat > "$work/malformed.xml" <<'XML'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="dark">not-a-boolean</string>
    <int name="region" value="9000" />
    <int name="favorites" value="17" />
    <string name="playlist">https:/</string>
</map>
XML
prefs_changed=1
"${adb[@]}" shell -T "run-as $dev sh -c 'mkdir -p shared_prefs && (test ! -e shared_prefs/nava.xml.bak || unlink shared_prefs/nava.xml.bak) && cat > shared_prefs/nava.xml'" \
  < "$work/malformed.xml"
"${adb[@]}" shell am start -W -n "$component" > "$output/malformed-prefs-start.txt"
grep -q 'LaunchState: COLD' "$output/malformed-prefs-start.txt" ||
  fail 'Expected the dev process to start cold with malformed preferences.'

read_screen() {
  local shot=$1 crop=$2
  "${adb[@]}" exec-out screencap -p > "$output/$shot.png" &&
    magick "$output/$shot.png" -crop "$crop" +repage -resize 125% "$work/ocr.png" &&
    tesseract "$work/ocr.png" stdout --psm 6 > "$output/$shot.txt" 2> "$work/ocr-errors.txt"
}

for (( attempt=0; attempt<12; attempt++ )); do
  read_screen malformed-prefs-home 590x110+105+320
  if grep -Eiq 'United[[:space:]]+States' "$output/malformed-prefs-home.txt"; then
    break
  fi
  sleep 0.3
done
grep -Eiq 'United[[:space:]]+States' "$output/malformed-prefs-home.txt" ||
  fail 'Default region could not be verified on Home after malformed preferences.'
pid=$("${adb[@]}" shell pidof "$dev" | tr -d '\r')
[[ -n "$pid" ]] || fail 'Development process is missing after the malformed-preferences test.'
printf 'Cold recreation with malformed preferences reached the default Home region.\n'

# Home → Search, then select q, the first key on the initial text row.
"${adb[@]}" shell input keyevent 19 19 22 22 23 23

wait_for_fixture() {
  local shot=$1 expect=$2
  for (( attempt=0; attempt<15; attempt++ )); do
    read_screen "$shot" 1040x410+439+215
    if grep -Eiq 'search[[:space:]]+the[[:space:]]+web' "$output/$shot.txt"; then
      if grep -Eiq 'Nava[[:space:]]+Fixture' "$output/$shot.txt"; then
        [[ "$expect" == present ]] && return 0
      elif [[ "$expect" == absent ]]; then
        return 0
      fi
    fi
    sleep 0.3
  done
  fail "Expected fixture $expect in the active search results."
}

wait_for_fixture search-before-install absent
fixture_started=1
"${adb[@]}" install "$work/fixture.apk" > "$output/fixture-install.txt"
grep -q 'Success' "$output/fixture-install.txt" || fail 'Fixture install did not report success.'
wait_for_fixture search-after-install present
"${adb[@]}" uninstall "$fixture" > "$output/fixture-uninstall.txt"
grep -q 'Success' "$output/fixture-uninstall.txt" || fail 'Fixture uninstall did not report success.'
fixture_started=0
wait_for_fixture search-after-uninstall absent
[[ $("${adb[@]}" shell pidof "$dev" | tr -d '\r') == "$pid" ]] ||
  fail 'Development launcher process changed during the package refresh test.'
printf 'Fixture appeared and disappeared in the same foreground search process.\n'

"${adb[@]}" logcat -d -T "$log_start" -b events -s am_crash am_anr > "$output/crash-anr-events.txt"
if grep -Eq 'am_(crash|anr).*[,[:space:]]tv\.nava\.home\.dev[,[:space:]]' "$output/crash-anr-events.txt"; then
  fail 'Android reported a development launcher crash or ANR.'
fi
resolve_home > "$output/default-home-after.txt"
cmp -s "$output/default-home-before.txt" "$output/default-home-after.txt" ||
  fail 'Default Home resolution changed during edge tests.'
printf 'Production remains default Home. Evidence directory: %s\n' "$output"
