#!/usr/bin/env bash
# Disposable CI emulator only: use the app as R8 shrinks it for Google Play, starting from a fresh install.
set -euo pipefail
adb uninstall com.fireamun.amariptv || true
bash ./gradlew --no-daemon --max-workers=2 --console=plain :release-check:connectedMinifiedAndroidTest
python3 scripts/check_device_results.py --expected-tests 1 --results-dir release-check/build/outputs/androidTest-results/connected/minified
# The full suite starts without this app's library and accepted Terms.
adb uninstall com.fireamun.amariptv || true
