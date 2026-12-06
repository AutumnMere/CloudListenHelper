#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
javac -encoding UTF-8 --release 17 -d "$OUT" app/src/main/java/dev/cloudlisten/helper/Rules.java app/src/main/java/dev/cloudlisten/helper/Engine.java tests/EngineTest.java tests/RecordingReplayTest.java tests/RecoveryTest.java app/src/main/java/dev/cloudlisten/helper/NavGeometry.java tests/NavigationTest.java tests/MinutesTest.java app/src/main/java/dev/cloudlisten/helper/MinuteGeometry.java app/src/main/java/dev/cloudlisten/helper/PopupCloseDetector.java app/src/main/java/dev/cloudlisten/helper/InterruptGuard.java tests/InterruptTest.java
java -ea -cp "$OUT" dev.cloudlisten.helper.EngineTest

java -ea -cp "$OUT" dev.cloudlisten.helper.RecordingReplayTest

java -ea -cp "$OUT" dev.cloudlisten.helper.RecoveryTest

java -ea -cp "$OUT" dev.cloudlisten.helper.NavigationTest

java -ea -cp "$OUT" dev.cloudlisten.helper.MinutesTest

java -ea -cp "$OUT" dev.cloudlisten.helper.InterruptTest
