#!/usr/bin/env bash
# Self-test the visual comparison harness with deterministic fixtures.
# This checks CI logic only; it is not a substitute for device screenshots.
set -euo pipefail
cd "$(dirname "$0")/.."
command -v magick >/dev/null || { printf 'ImageMagick 7 (magick) is required\n' >&2; exit 1; }

before=$(mktemp -d)
after=$(mktemp -d)
trap 'rm -rf "$before" "$after"' EXIT
for appearance in original alternate; do
  for screen in home store search settings clock; do
    name="$appearance-$screen.png"
    magick -size 1920x1080 xc:'#101418' \
      -fill '#f0f0f0' -draw 'rectangle 40,40 300,120' \
      -fill '#4c8eda' -draw 'rectangle 40,200 700,900' "$before/$name"
    cp "$before/$name" "$after/$name"
  done
done

./tests/visual-parity.sh "$before" "$after" > "$before/result.txt"
[[ $(wc -l < "$before/result.txt") -eq 10 ]]
if grep -qv ' 0 (0)' "$before/result.txt"; then
  printf 'Identical fixtures were not reported as identical\n' >&2
  exit 1
fi

# Negative control: a change outside the masks must be detected.
magick "$after/original-home.png" -fill '#ff0000' -draw 'point 700,700' "$after/original-home.png"
if ./tests/visual-parity.sh "$before" "$after" >/dev/null 2>&1; then
  printf 'Changed fixture was not detected\n' >&2
  exit 1
fi
printf 'Visual harness self-test passed (10 identical pairs, 1 detected change)\n'
