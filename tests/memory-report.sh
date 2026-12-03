#!/usr/bin/env bash
# Summarize category-level meminfo samples from a soak or benchmark directory.
set -euo pipefail
if (( $# < 1 )); then
  printf 'Usage: %s EVIDENCE_DIRECTORY\n' "$0" >&2
  exit 2
fi
dir=$1
printf '%-30s %8s %10s %10s %8s %8s %8s %8s %8s %6s %6s\n' \
  sample totalPSS native java dex oat art so views activ assets
for f in "$dir"/meminfo-*.txt; do
  [[ -f "$f" ]] || continue
  awk -v name="$(basename "$f" .txt)" '
    /^[[:space:]]*Native Heap /  { native=$3 }
    /^[[:space:]]*Dalvik Heap /  { dalvik=$3 }
    /^[[:space:]]*\.dex mmap /   { dex=$3 }
    /^[[:space:]]*\.oat mmap /   { oat=$3 }
    /^[[:space:]]*\.art mmap /   { art=$3 }
    /^[[:space:]]*\.so mmap /    { so=$3 }
    /^[[:space:]]*TOTAL[[:space:]]+[0-9]/ { total=$2 }
    {
      for (i = 1; i < NF; i++) {
        if ($i == "Java" && $(i+1) == "Heap:") java = $(i+2)
        if ($i == "Views:") views = $(i+1)
        if ($i == "Activities:") activities = $(i+1)
        if ($i == "Assets:") assets = $(i+1)
      }
    }
    END {
      printf "%-30s %8d %10s %10s %8s %8s %8s %8s %6s %6s %6s\n",
        name, total, native, java, dex, oat, art, so, views, activities, assets
    }
  ' "$f"
done
