#!/usr/bin/env bash
# Run only on a disposable emulator or an explicitly authorized Android test device.
set -euo pipefail
cd "$(dirname "$0")/.."
APK=${1:-app/build/outputs/apk/debug/app-debug.apk}
[[ -f "$APK" ]] || { echo "Build APK first: $APK" >&2; exit 2; }
command -v adb >/dev/null || { echo 'adb not installed' >&2; exit 2; }
adb wait-for-device
[[ "$(adb shell getprop sys.boot_completed | tr -d '\r')" == 1 ]] || { echo 'Device not ready' >&2; exit 2; }
adb install -r "$APK"
adb shell am force-stop dev.cloudlisten.helper
adb shell am start -W -n dev.cloudlisten.helper/.MainActivity
sleep 3
PID=$(adb shell pidof dev.cloudlisten.helper | tr -d '\r')
[[ -n "$PID" ]] || { echo 'Process not running' >&2; exit 1; }
adb logcat -d -t 1000 -s AndroidRuntime:E > /tmp/cloudlisten-android-runtime.log
if grep -q 'Process: dev.cloudlisten.helper,' /tmp/cloudlisten-android-runtime.log; then
  cat /tmp/cloudlisten-android-runtime.log >&2; exit 1
fi
echo 'PASS: APK installed, activity launched, process alive; not an accessibility/ad test.'
