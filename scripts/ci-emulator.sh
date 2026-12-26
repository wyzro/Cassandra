#!/usr/bin/env bash
# Runs inside the emulator job: smoke-launches the minified release
# APK first, then runs the instrumented tests that do not depend on
# live sites. The live engine smoke test runs in the nightly
# workflow instead of gating pull requests.
set -euo pipefail

release_apk="$(ls app/build/outputs/apk/release/*x86_64*.apk 2>/dev/null | head -n 1 || true)"
if [ -z "$release_apk" ]; then
  # Staging runs smoke-launch the debug APK; release ABI assembly is
  # reserved for main, tags, and manual full runs.
  release_apk="$(ls app/build/outputs/apk/debug/*x86_64*.apk 2>/dev/null | head -n 1 || true)"
  if [ -z "$release_apk" ]; then
    release_apk="$(ls app/build/outputs/apk/debug/*.apk | head -n 1)"
  fi
fi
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
case "$release_apk" in
  *debug*) package="com.wyzro.cassandra.debug" ;;
  *) package="com.wyzro.cassandra" ;;
esac
echo "Installing $release_apk"
adb install -r "$release_apk"
adb shell am start -W -n "$package/com.wyzro.cassandra.MainActivity"
sleep 5
pid="$(adb shell pidof "$package" || true)"
if [ -z "$pid" ]; then
  echo "APK did not stay running after launch"
  adb logcat -d | tail -n 200
  exit 1
fi
if adb logcat -d | grep -q "FATAL EXCEPTION"; then
  echo "APK crashed after launch"
  adb logcat -d | grep -A 30 "FATAL EXCEPTION" | head -n 60
  exit 1
fi
echo "APK launched (pid $pid)"
adb uninstall "$package"

# The emulator reports a hardware keyboard, which suppresses the soft
# keyboard even when a field is focused. Instrumented tests assert the
# IME becomes visible after tapping an input, so allow the soft
# keyboard to show alongside the hardware keyboard.
adb shell settings put secure show_ime_with_hard_keyboard 1 || true

./gradlew connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.notClass=com.wyzro.cassandra.EngineSmokeTest \
  -Pandroid.testInstrumentationRunnerArguments.showcase=true \
  --stacktrace

mkdir -p showcase-screenshots
adb pull /sdcard/Android/data/com.wyzro.cassandra.debug/files/showcase/. showcase-screenshots/ || true
ls -lh showcase-screenshots/ || true
