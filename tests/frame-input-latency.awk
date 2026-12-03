# Emit HandleInputStart-to-DisplayPresentTime samples in ms for gfxinfo
# frames associated with an input event. Input device and dispatch time
# before HandleInputStart are outside this measurement.
BEGIN { FS = "," }
/^Flags,FrameTimelineVsyncId,/ {
    delete columns
    for (i = 1; i <= NF; i++) columns[$i] = i
    next
}
$1 ~ /^[[:digit:]]+$/ && NF > 20 &&
    ("InputEventId" in columns) && ("HandleInputStart" in columns) &&
    ("DisplayPresentTime" in columns) {
    event_id = $(columns["InputEventId"])
    started = $(columns["HandleInputStart"]) + 0
    presented = $(columns["DisplayPresentTime"]) + 0
    elapsed = presented - started
    if ($1 != 0 || event_id == "" || event_id == 0 ||
        started <= 0 || elapsed <= 0 || elapsed > 10000000000) next
    if (!(event_id in first_present) || presented < first_present[event_id]) {
        first_present[event_id] = presented
        latency[event_id] = elapsed
    }
}
END {
    for (event_id in latency) printf "%.3f\n", latency[event_id] / 1000000
}
