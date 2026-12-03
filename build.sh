#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"

die() {
  printf '%s\n' "$1" >&2
  exit 1
}

# --- Release certificate authorization ---------------------------------------
# The accepted production certificate is the `active` entry of release-signers.txt.
# The file is parsed before the build starts, so every authorization failure
# stops the build before any work is done and before any APK is written.
signers_file=release-signers.txt
ACTIVE_SIGNER=""

read_authorized_signers() {
  local file=$1 line role fingerprint label line_no=0 active="" seen=" "
  [[ -f "$file" ]] ||
    die "Release certificate authorization failed: $file is missing from the repository."
  while IFS= read -r line || [[ -n "$line" ]]; do
    line_no=$((line_no + 1))
    line="${line%%#*}"
    line="${line#"${line%%[![:space:]]*}"}"
    line="${line%"${line##*[![:space:]]}"}"
    if [[ -z "$line" ]]; then
      continue
    fi
    role=""
    fingerprint=""
    label=""
    read -r role fingerprint label <<<"$line"
    case "$role" in
      legacy|active) ;;
      *) die "Malformed $file line $line_no: role must be 'legacy' or 'active'." ;;
    esac
    [[ "$fingerprint" =~ ^[0-9a-f]{64}$ ]] ||
      die "Malformed $file line $line_no: fingerprint must be 64 lowercase hex characters."
    [[ -n "$label" ]] ||
      die "Malformed $file line $line_no: a description label is required."
    if [[ "$seen" == *" $fingerprint "* ]]; then
      die "Malformed $file line $line_no: the same fingerprint is listed more than once."
    fi
    seen="$seen$fingerprint "
    if [[ "$role" == active ]]; then
      [[ -z "$active" ]] ||
        die "Ambiguous active signers in $file: more than one active certificate is listed."
      active="$fingerprint"
    fi
  done < "$file"
  ACTIVE_SIGNER="$active"
}

authorize_release_signer() {
  read_authorized_signers "$signers_file"

  case "${NAVA_RELEASE_KEY_MIGRATION:-0}" in
    0) ;;
    1) migration=1 ;;
    *) die "NAVA_RELEASE_KEY_MIGRATION must be 0 or 1." ;;
  esac

  if (( ${migration:-0} == 1 )); then
    [[ -n "${NAVA_RELEASE_EXPECTED_SHA256:-}" ]] ||
      die "Migration mode requires NAVA_RELEASE_EXPECTED_SHA256 to name the authorized certificate."
    [[ "${NAVA_RELEASE_EXPECTED_SHA256}" =~ ^[0-9a-f]{64}$ ]] ||
      die "NAVA_RELEASE_EXPECTED_SHA256 must be a 64-character lowercase hex SHA-256 digest."
    expected_fingerprint="$NAVA_RELEASE_EXPECTED_SHA256"
    authorization="explicit migration override (NAVA_RELEASE_KEY_MIGRATION=1)"
    printf 'WARNING: release certificate migration override is active.\n' >&2
    printf 'WARNING: the signed APK will be checked against the fingerprint supplied in NAVA_RELEASE_EXPECTED_SHA256.\n' >&2
    printf 'WARNING: record that fingerprint as the active signer in %s and commit it before the next release.\n' "$signers_file" >&2
  else
    [[ -n "$ACTIVE_SIGNER" ]] ||
      die "No active production signer is authorized in $signers_file. The owner must add one 'active <sha256> <label>' line and commit it before a production release can be built."
    expected_fingerprint="$ACTIVE_SIGNER"
    authorization="$signers_file active signer"
    if [[ -n "${NAVA_RELEASE_EXPECTED_SHA256:-}" ]]; then
      printf 'Ignoring NAVA_RELEASE_EXPECTED_SHA256: it is only honored when NAVA_RELEASE_KEY_MIGRATION=1.\n' >&2
    fi
  fi

  local dev_keystore="$PWD/build/dev/nava-dev.keystore"
  if [[ -f "$dev_keystore" && -n "${NAVA_RELEASE_KEYSTORE:-}" ]]; then
    local release_keystore development_keystore
    release_keystore=$(readlink -f "$NAVA_RELEASE_KEYSTORE")
    development_keystore=$(readlink -f "$dev_keystore")
    [[ "$release_keystore" != "$development_keystore" ]] ||
      die "The release keystore is the development keystore. Development and production keys must stay separate."
  fi
}

mode="${1:---dev}"
signing=development
case "$mode" in
  --dev)
    package=tv.nava.home.dev
    output=build/dev
    apk="$output/nava-tv-dev.apk"
    debuggable=true
    d8_mode=()
    ;;
  --release-dev)
    package=tv.nava.home.dev
    output=build/dev
    apk="$output/nava-tv-dev-release.apk"
    debuggable=false
    d8_mode=(--release)
    ;;
  --release)
    signing=production
    package=tv.nava.home
    output=build
    apk="$output/nava-tv.apk"
    debuggable=false
    d8_mode=(--release)
    # The certificate authorization is checked first, before any environment
    # variable, password prompt or compilation work, so an unauthorized release
    # fails immediately with a deterministic, actionable message and never
    # reaches the signing step.
    authorize_release_signer
    : "${NAVA_RELEASE_KEYSTORE:?Set NAVA_RELEASE_KEYSTORE to the production signing keystore}"
    if [[ -z "${NAVA_RELEASE_STORE_PASS:-}" && -t 0 ]]; then
      read -rsp "Enter release keystore password: " NAVA_RELEASE_STORE_PASS
      echo >&2
      export NAVA_RELEASE_STORE_PASS
    fi
    : "${NAVA_RELEASE_STORE_PASS:?Set NAVA_RELEASE_STORE_PASS for apksigner}"
    [[ -f "$NAVA_RELEASE_KEYSTORE" ]] || die "Release keystore does not exist"
    ;;
  *)
    echo "Usage: $0 [--dev|--release-dev|--release]" >&2
    exit 2
    ;;
esac

sdk="${NAVA_BUILD_TOOLS:-$HOME/.local/share/nava-build}"
java_bin=("$sdk"/jdk-*/bin)
platform=("$sdk"/android-*/android.jar)
build_tools=("$sdk"/android-*/aapt2)
jdk="${java_bin[0]}"
export PATH="$jdk:$PATH"
export JAVA_HOME
JAVA_HOME="$(dirname "$jdk")"
android_jar="${platform[0]}"
tools="$(dirname "${build_tools[0]}")"

source_manifest=AndroidManifest.xml
version_code=$(sed -n 's/.*android:versionCode="\([0-9][0-9]*\)".*/\1/p' "$source_manifest" | head -1)
version_name=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' "$source_manifest" | head -1)
min_sdk=$(sed -n 's/.*android:minSdkVersion="\([0-9][0-9]*\)".*/\1/p' "$source_manifest" | head -1)
target_sdk=$(sed -n 's/.*android:targetSdkVersion="\([0-9][0-9]*\)".*/\1/p' "$source_manifest" | head -1)
[[ -n "$version_code" && -n "$version_name" && -n "$min_sdk" && -n "$target_sdk" ]] ||
  die "Could not read version metadata from $source_manifest"

mkdir -p "$output"
work="$(mktemp -d "$output/.build.XXXXXX")"
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/classes" "$work/dex"
manifest=$source_manifest
resources=()
if [[ "$mode" == --dev || "$mode" == --release-dev ]]; then
  manifest="$work/AndroidManifest.xml"
  label_attr='android:label="Nava TV Dev" android:icon="@drawable\/nava_dev_icon"'
  if [[ "$debuggable" == true ]]; then
    label_attr="$label_attr android:debuggable=\"true\""
  fi
  sed -e 's/package="tv.nava.home"/package="tv.nava.home.dev"/' \
      -e "s/android:label=\"Nava TV\"/$label_attr/" \
      -e 's/android:name=".MainActivity"/android:name="tv.nava.home.MainActivity"/' \
      -e '/android.intent.category.HOME/d' "$source_manifest" > "$manifest"
  "$tools/aapt2" compile --dir res-dev -o "$work/dev-resources.zip"
  resources=("$work/dev-resources.zip")
fi

shopt -s globstar
sources=(src/**/*.java)
"$jdk/javac" --release 8 -classpath "$android_jar" -d "$work/classes" "${sources[@]}"
"$jdk/jar" cf "$work/classes.jar" -C "$work/classes" .
"$jdk/java" -cp "$sdk/r8.jar" com.android.tools.r8.D8 "${d8_mode[@]}" --lib "$android_jar" \
  --min-api 26 --output "$work/dex" "$work/classes.jar"
"$tools/aapt2" link -o "$work/unsigned.apk" --manifest "$manifest" -A assets \
  -I "$android_jar" "${resources[@]}"
actual_package=$("$tools/aapt2" dump packagename "$work/unsigned.apk")
[[ "$actual_package" == "$package" ]] || die "Unexpected APK package: $actual_package"
"$jdk/jar" uf "$work/unsigned.apk" -C "$work/dex" classes.dex
"$tools/zipalign" -f 4 "$work/unsigned.apk" "$work/aligned.apk"

development_certificate_fingerprint() {
  local dev_keystore="$PWD/build/dev/nava-dev.keystore"
  [[ -f "$dev_keystore" ]] || return 0
  "$jdk/keytool" -list -v -keystore "$dev_keystore" -storepass android -alias nava-dev 2>/dev/null |
    awk '/SHA256:/ {gsub(/:/, ""); print tolower($2); exit}'
}

if [[ "$signing" == development ]]; then
  dev_key="$output/nava-dev.keystore"
  if [[ ! -f "$dev_key" ]]; then
    "$jdk/keytool" -genkeypair -keystore "$work/nava-dev.keystore" \
      -storepass android -keypass android -alias nava-dev -keyalg RSA -keysize 2048 \
      -validity 10000 -dname 'CN=Nava TV Development'
    ln "$work/nava-dev.keystore" "$dev_key" || [[ -f "$dev_key" ]]
  fi
  "$tools/apksigner" sign --ks "$dev_key" --ks-pass pass:android --ks-key-alias nava-dev \
    --out "$work/signed.apk" "$work/aligned.apk"
else
  key_password=()
  if [[ -n "${NAVA_RELEASE_KEY_PASS:-}" ]]; then
    key_password=(--key-pass env:NAVA_RELEASE_KEY_PASS)
  fi
  "$tools/apksigner" sign --ks "$NAVA_RELEASE_KEYSTORE" --ks-pass env:NAVA_RELEASE_STORE_PASS \
    --ks-key-alias "${NAVA_RELEASE_KEY_ALIAS:-nava}" "${key_password[@]}" \
    --out "$work/signed.apk" "$work/aligned.apk"

  fingerprint=$("$tools/apksigner" verify --print-certs "$work/signed.apk" |
    awk '/Signer #1 certificate SHA-256 digest:/ {print $NF}')
  [[ "$fingerprint" =~ ^[0-9a-f]{64}$ ]] ||
    die "Could not read a complete SHA-256 certificate fingerprint from the signed APK."

  dev_fingerprint=$(development_certificate_fingerprint)
  if [[ -n "$dev_fingerprint" && "$fingerprint" == "$dev_fingerprint" ]]; then
    die "The release APK is signed with the development certificate. Development and production keys must stay separate."
  fi

  [[ "$fingerprint" == "$expected_fingerprint" ]] ||
    die "Release signer does not match the authorized Nava TV production certificate ($expected_fingerprint)."
  printf 'Release certificate verified via %s.\n' "$authorization"
fi

"$tools/apksigner" verify "$work/signed.apk"

# --- Built artifact metadata gate --------------------------------------------
badging=$("$tools/aapt2" dump badging "$work/signed.apk")
require_badging() {
  grep -Fq "$1" <<<"$badging" || die "Built APK $2 is wrong: expected '$1'."
}
require_badging "package: name='$package' versionCode='$version_code' versionName='$version_name'" "version metadata"
require_badging "sdkVersion:'$min_sdk'" "minimum SDK"
require_badging "targetSdkVersion:'$target_sdk'" "target SDK"
if [[ "$debuggable" == true ]]; then
  require_badging "application-debuggable" "debuggable flag"
else
  if grep -Fq 'application-debuggable' <<<"$badging"; then
    die "Built APK is debuggable in $mode mode."
  fi
fi

mv "$work/signed.apk" "$apk"
printf 'Built %s (%s %s, code %s, min API %s, target API %s)\n' \
  "$apk" "$package" "$version_name" "$version_code" "$min_sdk" "$target_sdk"
