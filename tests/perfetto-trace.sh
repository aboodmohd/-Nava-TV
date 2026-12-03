#!/usr/bin/env bash
# Capture a bounded Perfetto trace while driving a repeatable launcher workload.
set -euo pipefail
if (( $# < 2 || $# > 3 )); then
  printf 'Usage: %s ADB_SERIAL EVIDENCE_DIR [seconds]\n' "$0" >&2
  exit 2
fi
adb=("${ADB:-adb}" -s "$1")
mkdir -p -- "$2"
output=$2
seconds=${3:-15}
[[ $seconds =~ ^[1-9][0-9]*$ ]] || { printf 'seconds must be a positive integer\n' >&2; exit 2; }
remote=/data/misc/perfetto-traces/nava-phase5.perfetto-trace
"${adb[@]}" shell rm -f "$remote" >/dev/null 2>&1 || true
"${adb[@]}" shell perfetto -o "$remote" -t "${seconds}s" -b 16mb \
  sched freq idle am wm gfx view input dalvik res > "$output/perfetto.log" 2>&1 &
trace_pid=$!
for (( i=0; i<seconds/2; i++ )); do
  "${adb[@]}" shell input keyevent 22 21 22 21 20 19 22 21 20 19 \
    >/dev/null 2>&1 || true
  sleep 0.4
done
wait "$trace_pid"
"${adb[@]}" pull "$remote" "$output/launcher.perfetto-trace" > "$output/pull.txt" 2>&1
[[ -s "$output/launcher.perfetto-trace" ]] || { printf 'Trace is empty\n' >&2; exit 1; }
printf 'Trace captured: %s (%s bytes)\n' "$output/launcher.perfetto-trace" \
  "$(stat -c%s "$output/launcher.perfetto-trace")"
