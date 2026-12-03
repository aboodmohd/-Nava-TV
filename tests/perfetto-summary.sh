#!/usr/bin/env bash
# Produce a small, repeatable SQL summary of a Perfetto trace.
set -euo pipefail
if (( $# < 1 )); then
  printf 'Usage: %s TRACE [PROCESSOR]\n' "$0" >&2
  exit 2
fi
trace=$1
processor=${2:-$HOME/nava-tv-phase5/tools/trace_processor_shell}
[[ -x "$processor" ]] || { printf 'trace_processor_shell not found\n' >&2; exit 1; }

run() { "$processor" query "$trace" "$1"; }
printf 'section: top slices by count\n'
run "SELECT name, count(*) AS occurrences FROM slice WHERE name IS NOT NULL GROUP BY name ORDER BY occurrences DESC LIMIT 15;"
printf 'section: slowest named slices\n'
run "SELECT name, count(*) AS n, round(avg(dur)/1e6, 2) AS avg_ms, round(max(dur)/1e6, 2) AS max_ms FROM slice WHERE name IS NOT NULL AND dur > 0 GROUP BY name ORDER BY avg_ms DESC LIMIT 15;"
printf 'section: Choreographer frame slices\n'
run "SELECT name, count(*) AS n, round(avg(dur)/1e6, 2) AS avg_ms, round(max(dur)/1e6, 2) AS max_ms FROM slice WHERE name LIKE '%Choreographer%' GROUP BY name ORDER BY n DESC LIMIT 12;"
