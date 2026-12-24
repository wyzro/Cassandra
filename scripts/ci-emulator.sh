#!/usr/bin/env bash
# Runs inside the emulator job: smoke-launches the minified release
# APK first, then runs the instrumented tests that do not depend on
# live sites. The live engine smoke test runs in the nightly
# workflow instead of gating pull requests.
set -euo pipefail

release_apk="$(ls app/build/outputs/apk/release/*x86_64*.apk | head -n 1)"
# Pull request builds are unsigned, and Android refuses to install an
# unsigned APK. Sign the minified build with a throwaway key so the
# exact release code can smoke-launch; signed release builds already
# carry a signature and skip this.
build_tools="$ANDROID_HOME/build-tools/36.0.0"
if ! "$build_tools/apksigner" verify "$release_apk" > /dev/null 2>&1; then
  keystore="$(mktemp -u)/smoke.keystore"
  mkdir -p "$(dirname "$keystore")"
  keytool -genkeypair -keystore "$keystore" -storepass smoke-pass \
    -keypass smoke-pass -alias smoke -keyalg RSA -keysize 2048 \
    -validity 1 -dname "CN=Cassandra CI smoke" > /dev/null 2>&1
  aligned="${release_apk%.apk}-aligned.apk"
  signed="${release_apk%.apk}-smoke-signed.apk"
  "$build_tools/zipalign" -f 4 "$release_apk" "$aligned"
  "$build_tools/apksigner" sign --ks "$keystore" \
    --ks-pass pass:smoke-pass --key-pass pass:smoke-pass \
    --out "$signed" "$aligned"
  release_apk="$signed"
fi
echo "Installing $release_apk"
adb install -r "$release_apk"
adb shell am start -W -n com.wyzro.cassandra/.MainActivity
sleep 5
pid="$(adb shell pidof com.wyzro.cassandra || true)"
if [ -z "$pid" ]; then
  echo "Release APK did not stay running after launch"
  adb logcat -d | tail -n 200
  exit 1
fi
if adb logcat -d | grep -q "FATAL EXCEPTION"; then
  echo "Release APK crashed after launch"
  adb logcat -d | grep -A 30 "FATAL EXCEPTION" | head -n 60
  exit 1
fi
echo "Release APK launched (pid $pid)"
adb uninstall com.wyzro.cassandra

./gradlew connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.notClass=com.wyzro.cassandra.EngineSmokeTest \
  --stacktrace
