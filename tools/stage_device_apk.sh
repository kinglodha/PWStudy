#!/usr/bin/env bash
# Only the exact, successfully exercised development package can be staged.
set -euo pipefail
apk=${1:?tested APK required}
tested_hash=${2:?expected APK digest required}
[[ "${GITHUB_RUN_NUMBER:?}" =~ ^[1-9][0-9]*$ ]] || exit 1
version=$((100000 + GITHUB_RUN_NUMBER))
signer=$(find "${ANDROID_HOME:?}/build-tools" -type f -name apksigner | sort -V | tail -n 1)
aapt="$(dirname "$signer")/aapt"
test -x "$signer" && test -x "$aapt" || exit 1

mkdir -p build/device
stage=$(mktemp -d build/device/check-XXXXXXXX)
trap 'rm -rf "$stage"' EXIT
cp "$apk" "$stage/tested.apk"
actual=$(sha256sum "$stage/tested.apk" | cut -d' ' -f1)
[[ "$actual" == "$tested_hash" ]] || { echo 'APK changed after installation' >&2; exit 1; }
"$signer" verify --verbose --print-certs "$stage/tested.apk" > "$stage/cert"
fingerprint=$(python3 "$(dirname "$0")/apk_signer_digest.py" < "$stage/cert")
echo "Tweak Dev signer SHA-256 $fingerprint"
"$aapt" dump badging "$stage/tested.apk" > "$stage/badging"
grep -F "package: name='com.study.tweek.dev' versionCode='$version'" "$stage/badging"
grep -Fx "application-label:'Tweak Dev'" "$stage/badging"
mv "$stage/tested.apk" "build/device/TWEAK-Dev-$GITHUB_RUN_NUMBER.apk"
echo "Verified Tweak Dev $version SHA-256 $actual"
