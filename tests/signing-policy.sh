#!/usr/bin/env bash
# Positive and negative regression matrix for release certificate authorization.
#
# Every case runs against a disposable copy of the repository and disposable
# keys that live outside the repository. No production or development key is
# ever used, and no signed artifact is left in the real repository.
set -euo pipefail
cd "$(dirname "$0")/.."
repo=$PWD

sdk="${NAVA_BUILD_TOOLS:-$HOME/.local/share/nava-build}"
jdk=$(ls -d "$sdk"/jdk-*/bin | head -1)
signer="$(dirname "$(ls "$sdk"/android-*/apksigner | head -1)")/apksigner"
export PATH="$jdk:$PATH"
export JAVA_HOME="$(dirname "$jdk")"

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

passed=0
failed=0
build_status=0
build_output=""

pass() {
  printf 'PASS  %s\n' "$1"
  passed=$((passed + 1))
}

fail() {
  printf 'FAIL  %s\n' "$1" >&2
  failed=$((failed + 1))
}

expect_failure() {
  local name=$1 pattern=$2
  if (( build_status == 0 )); then
    fail "$name: the release build succeeded but should have failed"
    return
  fi
  if grep -Fq "$pattern" <<<"$build_output"; then
    pass "$name"
  else
    fail "$name: expected message '$pattern'"
    printf '%s\n' "$build_output" | tail -4 >&2
  fi
}

expect_success() {
  local name=$1 pattern=$2
  if (( build_status != 0 )); then
    fail "$name: the release build failed"
    printf '%s\n' "$build_output" | tail -6 >&2
    return
  fi
  if grep -Fq "$pattern" <<<"$build_output"; then
    pass "$name"
  else
    fail "$name: expected output '$pattern'"
    printf '%s\n' "$build_output" | tail -6 >&2
  fi
}

# --- Disposable fixture ------------------------------------------------------
fixture="$work/fixture"
mkdir -p "$fixture"
tar -C "$repo" --exclude=./build --exclude=./.git -cf - . | tar -C "$fixture" -xf -

password=$(head -c 64 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | head -c 32)
[[ ${#password} -ge 16 ]] || { printf 'Could not generate a disposable password\n' >&2; exit 1; }
production_keystore="$work/production-test.keystore"
keytool -genkeypair -keystore "$production_keystore" -storepass "$password" -keypass "$password" \
  -alias nava -keyalg RSA -keysize 2048 -validity 3650 -dname 'CN=Nava TV Release Test'
production_fingerprint=$(keytool -list -v -keystore "$production_keystore" \
  -storepass "$password" -alias nava | awk '/SHA256:/ {gsub(/:/, ""); print tolower($2); exit}')
[[ "$production_fingerprint" =~ ^[0-9a-f]{64}$ ]] || {
  printf 'Could not read the disposable certificate fingerprint\n' >&2
  exit 1
}
other_fingerprint=$(printf 'nava-tv-phase6-unrelated-certificate' | sha256sum | cut -d' ' -f1)

# The fixture builds its own development keystore so the development-certificate
# rejection can be exercised against a real key.
"$fixture/build.sh" --dev > "$work/dev-build.log" 2>&1 || {
  printf 'Fixture development build failed\n' >&2
  tail -5 "$work/dev-build.log" >&2
  exit 1
}
development_keystore="$fixture/build/dev/nava-dev.keystore"
development_fingerprint=$(keytool -list -v -keystore "$development_keystore" \
  -storepass android -alias nava-dev | awk '/SHA256:/ {gsub(/:/, ""); print tolower($2); exit}')
cp "$development_keystore" "$work/development-copy.keystore"

signers() {
  printf '%s\n' "$@" > "$fixture/release-signers.txt"
}

build_release() {
  build_output=$("$fixture/build.sh" --release 2>&1) && build_status=0 || build_status=$?
}

export NAVA_RELEASE_KEYSTORE="$production_keystore"
export NAVA_RELEASE_STORE_PASS="$password"
export NAVA_RELEASE_KEY_ALIAS=nava
export NAVA_RELEASE_KEY_MIGRATION=0
unset NAVA_RELEASE_EXPECTED_SHA256 || true

printf 'Release certificate authorization matrix\n'

# --- Authorization file failures ---------------------------------------------
rm -f "$fixture/release-signers.txt"
build_release
expect_failure 'missing authorization file fails closed' \
  'release-signers.txt is missing'

signers 'legacy 1ef208230398a610d7b404c68ca61177b7cb0f3b054f8b868ba51251953ccc10 Nava TV v1.2.1'
build_release
expect_failure 'no active signer fails closed' \
  'No active production signer is authorized'

signers 'primary 1ef208230398a610d7b404c68ca61177b7cb0f3b054f8b868ba51251953ccc10 Nava TV'
build_release
expect_failure 'unknown role is rejected' "role must be 'legacy' or 'active'"

signers 'active 1ef208230398a610d7b404c68ca61177b7cb0f3b054f8b868ba51251953ccc1 Nava TV'
build_release
expect_failure 'shortened fingerprint is rejected' \
  'fingerprint must be 64 lowercase hex characters'

signers 'active 1EF208230398A610D7B404C68CA61177B7CB0F3B054F8B868BA51251953CCC10 Nava TV'
build_release
expect_failure 'uppercase fingerprint is rejected' \
  'fingerprint must be 64 lowercase hex characters'

signers 'active 1ef208230398a610d7b404c68ca61177b7cb0f3b054f8b868ba51251953ccc10'
build_release
expect_failure 'missing description label is rejected' \
  'a description label is required'

signers 'active 1ef208230398a610d7b404c68ca61177b7cb0f3b054f8b868ba51251953ccc10 Nava TV' \
       'legacy 1ef208230398a610d7b404c68ca61177b7cb0f3b054f8b868ba51251953ccc10 Nava TV old'
build_release
expect_failure 'duplicate fingerprint is rejected' 'listed more than once'

signers 'active 1ef208230398a610d7b404c68ca61177b7cb0f3b054f8b868ba51251953ccc10 Nava TV one' \
       'active 4ef208230398a610d7b404c68ca61177b7cb0f3b054f8b868ba51251953ccc10 Nava TV two'
build_release
expect_failure 'ambiguous active signers fail closed' 'Ambiguous active signers'

# --- Environment variables cannot authorize a certificate on their own --------
signers 'legacy 1ef208230398a610d7b404c68ca61177b7cb0f3b054f8b868ba51251953ccc10 Nava TV v1.2.1'
export NAVA_RELEASE_EXPECTED_SHA256="$production_fingerprint"
build_release
expect_failure 'expected fingerprint without migration mode is not authorized' \
  'No active production signer is authorized'
unset NAVA_RELEASE_EXPECTED_SHA256

export NAVA_RELEASE_KEY_MIGRATION=2
build_release
expect_failure 'invalid migration flag is rejected' \
  'NAVA_RELEASE_KEY_MIGRATION must be 0 or 1'
export NAVA_RELEASE_KEY_MIGRATION=0

export NAVA_RELEASE_KEY_MIGRATION=1
build_release
expect_failure 'migration mode without an expected fingerprint is rejected' \
  'Migration mode requires NAVA_RELEASE_EXPECTED_SHA256'

export NAVA_RELEASE_EXPECTED_SHA256=1ef208230398a610d7b404c68ca61177b7cb0f3b054f8b868ba51251953ccc1
build_release
expect_failure 'migration mode validates the fingerprint strictly' \
  'must be a 64-character lowercase hex SHA-256 digest'

export NAVA_RELEASE_EXPECTED_SHA256=1EF208230398A610D7B404C68CA61177B7CB0F3B054F8B868BA51251953CCC10
build_release
expect_failure 'migration mode rejects an uppercase fingerprint' \
  'must be a 64-character lowercase hex SHA-256 digest'
export NAVA_RELEASE_KEY_MIGRATION=0
unset NAVA_RELEASE_EXPECTED_SHA256

# --- Positive release build ---------------------------------------------------
signers 'legacy 1ef208230398a610d7b404c68ca61177b7cb0f3b054f8b868ba51251953ccc10 Nava TV v1.2.1' \
       "active $production_fingerprint Nava TV v1.3.0 release test"
build_release
expect_success 'authorized active signer builds the release APK' \
  'Release certificate verified via release-signers.txt active signer'
if [[ -f "$fixture/build/nava-tv.apk" ]]; then
  signed_fingerprint=$("$signer" verify --print-certs \
    "$fixture/build/nava-tv.apk" 2>/dev/null |
    awk '/Signer #1 certificate SHA-256 digest:/ {print $NF}')
  if [[ "$signed_fingerprint" == "$production_fingerprint" ]]; then
    pass 'signed APK carries the authorized certificate'
  else
    fail 'signed APK carries the authorized certificate'
  fi
else
  fail 'signed APK carries the authorized certificate (APK missing)'
fi

# --- Release environment diagnostics ------------------------------------------
# The committed authorization file is checked before the environment, so the
# keystore variable is only reported as missing once a signer is authorized.
saved_keystore=$NAVA_RELEASE_KEYSTORE
unset NAVA_RELEASE_KEYSTORE
build_release
expect_failure 'a missing keystore variable is reported once a signer is authorized' \
  'Set NAVA_RELEASE_KEYSTORE'
export NAVA_RELEASE_KEYSTORE="$saved_keystore"

# --- Negative release builds that reach the signing step ---------------------
signers "active $other_fingerprint Nava TV v1.3.0 unrelated"
build_release
expect_failure 'an unauthorized certificate is refused' \
  'Release signer does not match the authorized Nava TV production certificate'

signers "active $development_fingerprint Nava TV development"
export NAVA_RELEASE_KEYSTORE="$work/development-copy.keystore"
export NAVA_RELEASE_STORE_PASS=android
export NAVA_RELEASE_KEY_ALIAS=nava-dev
build_release
expect_failure 'the development certificate is refused' \
  'signed with the development certificate'

export NAVA_RELEASE_KEYSTORE="$development_keystore"
build_release
expect_failure 'the development keystore is refused' \
  'release keystore is the development keystore'
export NAVA_RELEASE_KEYSTORE="$production_keystore"
export NAVA_RELEASE_STORE_PASS="$password"
export NAVA_RELEASE_KEY_ALIAS=nava

# --- Migration override -------------------------------------------------------
signers 'legacy 1ef208230398a610d7b404c68ca61177b7cb0f3b054f8b868ba51251953ccc10 Nava TV v1.2.1'
export NAVA_RELEASE_KEY_MIGRATION=1
export NAVA_RELEASE_EXPECTED_SHA256="$production_fingerprint"
build_release
expect_success 'migration mode signs and verifies the release APK' \
  'Release certificate verified via explicit migration override'
expect_success 'migration mode is logged' \
  'WARNING: release certificate migration override is active.'

export NAVA_RELEASE_EXPECTED_SHA256="$development_fingerprint"
export NAVA_RELEASE_KEYSTORE="$work/development-copy.keystore"
export NAVA_RELEASE_STORE_PASS=android
export NAVA_RELEASE_KEY_ALIAS=nava-dev
build_release
expect_failure 'migration mode still refuses the development certificate' \
  'signed with the development certificate'
export NAVA_RELEASE_KEYSTORE="$production_keystore"
export NAVA_RELEASE_STORE_PASS="$password"
export NAVA_RELEASE_KEY_ALIAS=nava

export NAVA_RELEASE_KEY_MIGRATION=0
unset NAVA_RELEASE_EXPECTED_SHA256

# --- The committed authorization file ----------------------------------------
legacy_fingerprint=1ef208230398a610d7b404c68ca61177b7cb0f3b054f8b868ba51251953ccc10
if grep -Eq "^legacy $legacy_fingerprint .+" "$repo/release-signers.txt"; then
  pass 'the committed file records the v1.2.1 production certificate'
else
  fail 'the committed file records the v1.2.1 production certificate'
fi
active_count=$(grep -Ec '^active [0-9a-f]{64} .+' "$repo/release-signers.txt" || true)
if (( active_count == 0 )); then
  pass 'no active signer is committed yet (owner authorization pending)'
elif (( active_count == 1 )); then
  pass 'exactly one active signer is committed'
else
  fail 'exactly one active signer is committed'
fi

printf '\nSigning policy: %d passed, %d failed\n' "$passed" "$failed"
(( failed == 0 ))
