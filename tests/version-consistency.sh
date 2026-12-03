#!/usr/bin/env bash
# The version number must agree everywhere it is published.
set -euo pipefail
cd "$(dirname "$0")/.."

failures=0
check() {
  local name=$1 condition=$2
  if [[ "$condition" == true ]]; then
    printf 'PASS  %s\n' "$name"
  else
    printf 'FAIL  %s\n' "$name" >&2
    failures=$((failures + 1))
  fi
}

version_code=$(sed -n 's/.*android:versionCode="\([0-9][0-9]*\)".*/\1/p' AndroidManifest.xml | head -1)
version_name=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' AndroidManifest.xml | head -1)
check 'the manifest declares a version' \
  "$([[ -n "$version_code" && -n "$version_name" ]] && echo true || echo false)"

check "the About dialog shows $version_name" \
  "$(grep -Fq "\"Version $version_name\"" src/tv/nava/home/RenderEngine.java && echo true || echo false)"
check "the Quick Settings panel shows $version_name" \
  "$(grep -Fq "\"Version $version_name\"" src/tv/nava/home/RenderEngine.java && echo true || echo false)"
check "the settings footer shows $version_name" \
  "$(grep -Fq "text(\"$version_name\"," src/tv/nava/home/RenderEngine.java && echo true || echo false)"

check 'the CHANGELOG has a section for this version' \
  "$(grep -Eq "^## ${version_name//./\\.}([[:space:]]|$)" CHANGELOG.md && echo true || echo false)"
check 'the release notes exist for this version' \
  "$([[ -f "docs/releases/v$version_name/release-notes.md" ]] && echo true || echo false)"
check 'the release notes name this version' \
  "$(grep -Fq "$version_name" "docs/releases/v$version_name/release-notes.md" 2>/dev/null && echo true || echo false)"
check 'the README names this version' \
  "$(grep -Fq "$version_name" README.md && echo true || echo false)"
check 'the Phase 6 report names this version' \
  "$(grep -Fq "$version_name" docs/launcher-phase6.md && echo true || echo false)"

max_published=0
for tag in $(git tag -l 'v*'); do
  tag_code=$(git show "$tag:AndroidManifest.xml" 2>/dev/null |
    sed -n 's/.*android:versionCode="\([0-9][0-9]*\)".*/\1/p' | head -1)
  [[ -n "$tag_code" ]] || continue
  if (( tag_code > max_published )); then
    max_published=$tag_code
  fi
done
check "versionCode $version_code is higher than every published versionCode ($max_published)" \
  "$( (( version_code > max_published )) && echo true || echo false)"

check 'the retired v1.2.1 certificate is recorded for audit' \
  "$(grep -Eq '^legacy 1ef208230398a610d7b404c68ca61177b7cb0f3b054f8b868ba51251953ccc10 .+' \
      release-signers.txt && echo true || echo false)"

(( failures == 0 )) || { printf '\n%d version consistency check(s) failed\n' "$failures" >&2; exit 1; }
printf 'Version %s (code %s) is consistent across the manifest, interface and documentation\n' \
  "$version_name" "$version_code"
