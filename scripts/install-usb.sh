#!/usr/bin/env bash
# Alternative deploy: build and install straight onto a phone connected via USB/Wi-Fi debugging.
# Needs the Android SDK locally (Android Studio). Uses debug signing unless PROFE_KEYSTORE_* env vars are set.
set -euo pipefail
cd "$(dirname "$0")/.."
./gradlew :app:installRelease
adb shell monkey -p app.profe -c android.intent.category.LAUNCHER 1 >/dev/null
