#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
sdk=${NAVA_BUILD_TOOLS:-$HOME/.local/share/nava-build}
java_bins=("$sdk"/jdk-*/bin)
jdk=${java_bins[0]}
output=$(mktemp -d)
trap 'rm -rf "$output"' EXIT
"$jdk/javac" --release 8 -Xlint:-options -d "$output" src/tv/nava/home/{LauncherRules,LauncherState,FocusController,SearchEngine}.java tests/{LauncherRulesTest,ArchitectureRulesTest}.java
"$jdk/java" -cp "$output" tv.nava.home.LauncherRulesTest
"$jdk/java" -cp "$output" tv.nava.home.ArchitectureRulesTest
