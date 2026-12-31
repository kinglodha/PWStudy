#!/usr/bin/env bash
# Sign the disposable Dev package and verify its configured certificate identity.
set -euo pipefail
apk=${1:?unsigned Dev APK required}
version=${2:?expected Dev version code required}
: "${TWEAK_DEV_KEYSTORE_PATH:?}" "${TWEAK_DEV_KEY_ALIAS:?}"
: "${TWEAK_DEV_KEYSTORE_PASSWORD:?}" "${TWEAK_DEV_KEY_PASSWORD:?}"
: "${TWEAK_DEV_CERT_SHA256:?}" "${ANDROID_HOME:?}"
pin=$(printf '%s' "$TWEAK_DEV_CERT_SHA256" | tr -d ':[:space:]' | tr '[:upper:]' '[:lower:]')
[[ "$pin" =~ ^[0-9a-f]{64}$ ]] || { echo 'Invalid Dev certificate SHA-256 pin' >&2; exit 1; }
[[ "$version" =~ ^[1-9][0-9]*$ ]] || exit 1
signer=$(find "$ANDROID_HOME/build-tools" -type f -name apksigner | sort -V | tail -1)
aapt="$(dirname "$signer")/aapt"
test -x "$signer" && test -x "$aapt" || exit 1
cert=$(keytool -exportcert -keystore "$TWEAK_DEV_KEYSTORE_PATH" -storepass:env TWEAK_DEV_KEYSTORE_PASSWORD -alias "$TWEAK_DEV_KEY_ALIAS" | sha256sum | cut -d' ' -f1)
[[ "$cert" == "$pin" ]] || { echo 'Dev keystore certificate mismatch' >&2; exit 1; }
# Keep staging beside the destination so the final rename stays on one filesystem.
out_dir=$(dirname "$apk")
stage=$(mktemp "$out_dir/.tweak-dev-XXXXXX.apk")
trap 'rm -f "$stage" "$stage.cert" "$stage.badging"' EXIT
"$signer" sign --ks "$TWEAK_DEV_KEYSTORE_PATH" --ks-key-alias "$TWEAK_DEV_KEY_ALIAS" \
  --ks-pass env:TWEAK_DEV_KEYSTORE_PASSWORD --key-pass env:TWEAK_DEV_KEY_PASSWORD \
  --out "$stage" "$apk"
"$signer" verify --verbose --print-certs "$stage" > "$stage.cert"
actual=$(python3 "$(dirname "$0")/apk_signer_digest.py" < "$stage.cert")
[[ "$actual" == "$pin" ]] || { echo 'Signed Dev APK certificate mismatch' >&2; exit 1; }
"$aapt" dump badging "$stage" > "$stage.badging"
grep -F "package: name='com.study.tweek.dev' versionCode='$version'" "$stage.badging"
grep -Fx "application-label:'Tweak Dev'" "$stage.badging"
grep -q '^application-debuggable' "$stage.badging" || { echo 'Dev APK must remain debuggable' >&2; exit 1; }
mv "$stage" "$apk"
if [[ "${TWEAK_DEV_SIGNING_PERSISTENT:-false}" == true ]]; then
  echo "Verified persistent Dev signer $actual"
else
  echo "Verified one-run Dev signer $actual (emulator only; not update-stable)"
fi
