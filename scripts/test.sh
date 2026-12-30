#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
src=app/src/main/java/dev/cloudlisten/helper
tests=(EngineTest RecordingReplayTest RecoveryTest NavigationTest StableNavigationTest MinutesTest InterruptTest RedirectAndResumeTest SafetyTest)
files=()
for name in "${tests[@]}"; do
    files+=("tests/$name.java")
done
javac -encoding UTF-8 --release 17 -d "$OUT" \
    "$src"/{Rules,Engine,Progress,DiagnosticPrivacy,NavGeometry,NavigationProbe,MinuteGeometry,PopupCloseDetector,InterruptGuard}.java \
    "${files[@]}"
for name in "${tests[@]}"; do
    java -ea -cp "$OUT" "dev.cloudlisten.helper.$name"
done
