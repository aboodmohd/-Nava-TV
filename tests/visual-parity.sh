#!/usr/bin/env bash
# Compare 1080p StarSat captures made with the same input sequence and preferences.
set -euo pipefail
if (( $# != 2 )); then
  printf 'Usage: %s BEFORE_DIRECTORY AFTER_DIRECTORY\n' "$0" >&2
  exit 2
fi
before=$1
after=$2
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
failures=0
for appearance in original alternate; do
  for screen in home store search settings clock; do
    name="$appearance-$screen.png"
    case "$screen" in
      clock) mask='rectangle 120,710 620,890' ;;
      settings) mask='rectangle 1335,40 1880,181' ;;
      *) mask='rectangle 1500,31 1890,118' ;;
    esac
    for image in "$before/$name" "$after/$name"; do
      [[ $(magick identify -format '%wx%h' "$image") == 1920x1080 ]]
    done
    magick "$before/$name" -fill black -draw "$mask" "$work/before.png"
    magick "$after/$name" -fill black -draw "$mask" "$work/after.png"
    # ImageMagick 7 Q16-HDRI reports a normalized AE value and exits 0 even
    # when images differ, so gate on the metric itself rather than the code.
    difference=$(magick compare -metric AE "$work/before.png" "$work/after.png" null: 2>&1 || true)
    count=${difference%% *}
    if [[ $count == 0 ]]; then
      printf '%-24s %s\n' "$name" "$difference"
    else
      printf '%-24s %s\n' "$name" "$difference" >&2
      failures=$((failures + 1))
    fi
  done
done
(( failures == 0 ))
