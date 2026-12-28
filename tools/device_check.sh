#!/usr/bin/env bash
# Only run on a disposable Actions runner. No private release credentials are used.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_ENVIRONMENT:-}" == github-hosted ]] || exit 2
export PATH="$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$PATH"
sdkmanager "emulator" "system-images;android-35;google_apis;x86_64" >/dev/null
avdmanager create avd -n reader -k "system-images;android-35;google_apis;x86_64" --force <<'INPUT'
no
INPUT
emulator -avd reader -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -camera-back none > "$RUNNER_TEMP/emulator.log" 2>&1 &
emu=$!
stop_emulator() {
    local status=$?
    if [[ $status != 0 ]]; then
        timeout 8 adb logcat -d -b crash | tail -100 || true
        timeout 8 adb logcat -d -s AndroidRuntime:E PDF_CHECK:I | tail -100 || true
        for name in page dark dark-sheet light light-sheet failure; do
            if adb shell run-as com.study.tweek.dev test -f "files/$name.png"; then
                adb exec-out run-as com.study.tweek.dev cat "files/$name.png" > "build/screens/$name.png" || true
            fi
        done
        timeout 8 adb exec-out screencap -p > build/screens/last-view.png || true
    fi
    kill "$emu" 2>/dev/null || true
}
trap stop_emulator EXIT
mkdir -p build/screens
export TWEAK_VERSION_CODE=$((100000 + GITHUB_RUN_NUMBER))
TWEAK_VERSION_CODE=$((TWEAK_VERSION_CODE - 1)) bash tools/build_release.sh assembleDebug assembleDebugAndroidTest
sign_dev_if_configured() {
    if [[ -n "${TWEAK_DEV_KEYSTORE_PATH:-}" ]]; then
        : "${TWEAK_DEV_KEYSTORE_PASSWORD:?}" "${TWEAK_DEV_KEY_ALIAS:?}"
        if [[ "${TWEAK_DEV_SIGNING_PERSISTENT:-false}" == true ]]; then
            : "${TWEAK_DEV_CERT_SHA256:?Independent persistent Dev certificate pin is required}"
        else
            export TWEAK_DEV_CERT_SHA256
            TWEAK_DEV_CERT_SHA256=$(keytool -exportcert -keystore "$TWEAK_DEV_KEYSTORE_PATH" \
                -storepass:env TWEAK_DEV_KEYSTORE_PASSWORD -alias "$TWEAK_DEV_KEY_ALIAS" |
                sha256sum | cut -d' ' -f1)
        fi
        bash tools/sign_dev_apk.sh app/build/outputs/apk/debug/app-debug.apk "$1"
    fi
}
sign_dev_if_configured "$((TWEAK_VERSION_CODE - 1))"
timeout 180 adb wait-for-device
for i in {1..100}; do
    if [[ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ]]; then break; fi
    sleep 2
done
[[ "$(adb shell getprop sys.boot_completed | tr -d '\r')" == 1 ]] || {
    echo '::error::Android did not finish booting.'
    exit 1
}
adb shell input keyevent 82
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
# Wait for the first HOME launch before sending package changes to Pixel Launcher.
timeout 60 adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.HOME
install_test() {
    adb install -r "$apk"
    adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
    timeout 150 adb shell am instrument -w -e phase "$1" -e disposableEmulator true \
        com.study.tweek.dev.test/com.study.pwjarvis.PdfSmoke | tee "$RUNNER_TEMP/result"
    if ! tr -d '\r' < "$RUNNER_TEMP/result" | grep -Fx "PDF_SMOKE_OK $2" > /dev/null; then
        timeout 8 adb shell dumpsys window windows | grep -E 'mCurrentFocus|mFocusedApp' || true
        echo "::error::The $1 test did not pass for version $2."
        exit 1
    fi
}
apk=app/build/outputs/apk/debug/app-debug.apk
install_test seed "$((TWEAK_VERSION_CODE - 1))"
bash tools/build_release.sh assembleDebug assembleDebugAndroidTest
sign_dev_if_configured "$TWEAK_VERSION_CODE"
# Record which APK is installed. Never rebuild it or ship the instrumentation package.
tested_hash=$(sha256sum "$apk" | cut -d' ' -f1)
install_test verify "$TWEAK_VERSION_CODE"
timeout 8 adb logcat -d -s PDF_CHECK:W | tail -10 || true
for name in dark dark-sheet light light-sheet page; do
    adb exec-out run-as com.study.tweek.dev cat "files/$name.png" > "build/screens/$name.png"
    file "build/screens/$name.png" | grep 'PNG image'
done
bash tools/stage_device_apk.sh "$apk" "$tested_hash"
