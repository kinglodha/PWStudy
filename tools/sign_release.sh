#!/usr/bin/env bash
# Invoked only after the two release manifests have passed verification.
set -euo pipefail
src=${1:?unsigned directory}
dest=${2:?new output directory}
: "${TWEAK_KEYSTORE_PATH:?}" "${KEY_ALIAS:?}" "${KEYSTORE_PASSWORD:?}" "${KEY_PASSWORD:?}"
: "${TWEAK_VERSION_CODE:?}" "${ANDROID_HOME:?}"
pin=$(printf '%s' "${EXPECTED_CERT:?}" | tr -d ':[:space:]' | tr '[:upper:]' '[:lower:]')
[[ "$pin" =~ ^[0-9a-f]{64}$ ]] || { echo 'Invalid SHA-256 pin' >&2; exit 1; }
[[ "$TWEAK_VERSION_CODE" =~ ^[1-9][0-9]*$ ]] || exit 1
signer=$(find "$ANDROID_HOME/build-tools" -type f -name apksigner | sort -V | tail -1)
aapt="$(dirname "$signer")/aapt"
test -x "$signer" && test -x "$aapt" || exit 1
cert=$(keytool -exportcert -keystore "$TWEAK_KEYSTORE_PATH" -storepass:env KEYSTORE_PASSWORD -alias "$KEY_ALIAS" | sha256sum | cut -d' ' -f1)
[[ "$cert" == "$pin" ]] || { echo 'Keystore certificate mismatch' >&2; exit 1; }
stage=$(mktemp -d)
trap 'rm -rf "$stage"' EXIT
for name in TWEAK TWEAK-Preview; do
    id=com.study.tweek
    if [[ "$name" == TWEAK-Preview ]]; then id+=.preview; fi
    apk="$stage/$name.apk"
    "$signer" sign --ks "$TWEAK_KEYSTORE_PATH" --ks-key-alias "$KEY_ALIAS" \
        --ks-pass env:KEYSTORE_PASSWORD --key-pass env:KEY_PASSWORD \
        --out "$apk" "$src/$name.apk"
    "$signer" verify --verbose --print-certs "$apk" > "$stage/cert"
    actual=$(awk '/^Signer #[0-9]+ certificate SHA-256 digest:/ {print $NF}' "$stage/cert")
    [[ "$actual" == "$pin" ]] || { echo 'APK signer mismatch' >&2; exit 1; }
    "$aapt" dump badging "$apk" > "$stage/badging"
    grep -F "package: name='$id' versionCode='$TWEAK_VERSION_CODE'" "$stage/badging"
    if grep -q '^application-debuggable' "$stage/badging"; then exit 1; fi
    echo "Verified $id signing SHA-256 $actual"
done
mkdir "$dest"
mv "$stage/TWEAK.apk" "$stage/TWEAK-Preview.apk" "$dest/"
