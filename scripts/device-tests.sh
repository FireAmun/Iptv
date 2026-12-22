#!/usr/bin/env bash
# Preserve the Gradle result while collecting synthetic previews before emulator shutdown.
set -u
result=0
# The shrunk app first: it takes about a minute, and the full suite needs far longer.
bash ./scripts/release-check.sh || result=$?
if [[ "$result" -eq 0 ]]; then
  bash ./gradlew --no-daemon --console=plain :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.diagnosticTimeoutSeconds=90 || result=$?
fi
if [[ "$result" -eq 0 ]]; then
  python3 scripts/check_device_results.py --expected-tests 149 --results-dir app/build/outputs/androidTest-results/connected/debug || result=$?
fi
if [[ "$result" -eq 0 ]]; then
  bash ./scripts/persistence-process-test.sh || result=$?
fi
mkdir -p app/build/reports/device-previews
adb pull /data/local/tmp/iptv-previews app/build/reports/device-previews/ || true
exit "$result"
