# Persistent Tweak Dev signing key

Tweak Dev uses the application ID `com.study.tweek.dev`, separate from the
production Tweak ID `com.study.tweek`. Android only permits an in-place update
when the new APK is signed by the same certificate as the installed APK.

The old CI workflow used the GitHub runner's disposable Android debug key.
That key changes between workflow runs, so a new Dev APK could not update the
previous Dev installation. Production Tweak is not affected.

## One-time repository setup

Create a dedicated Dev-only key on a trusted computer. Do not use the
production release keystore for this purpose.

```sh
keytool -genkeypair -v -keystore tweak-dev-signing.jks -storetype JKS \
  -alias tweak-dev -keyalg RSA -keysize 3072 -validity 10000
base64 -w 0 tweak-dev-signing.jks > tweak-dev-signing.base64
```

Keep the keystore and its passwords in a secure backup. Never commit either
file to the repository. Add these four GitHub Actions repository secrets in
Settings -> Secrets and variables -> Actions:

- `TWEAK_DEV_KEYSTORE_BASE64`: complete one-line contents of
  `tweak-dev-signing.base64`
- `TWEAK_DEV_KEYSTORE_PASSWORD`: keystore password
- `TWEAK_DEV_KEY_ALIAS`: `tweak-dev`
- `TWEAK_DEV_KEY_PASSWORD`: password for the `tweak-dev` key

Also set the Actions variable `TWEAK_DEV_SIGNING_CERT_SHA256` to the SHA-256
fingerprint of the certificate exported from that same keystore:

```sh
keytool -exportcert -keystore tweak-dev-signing.jks -alias tweak-dev | sha256sum
```

The workflow checks this pin before using the persistent key. A changed or
mismatched keystore is rejected before the emulator upgrade test or APK upload.

Delete the temporary base64 file after the secret has been saved securely.
The Android workflow refuses to publish a Dev APK if any secret is missing.
The same key is used for both emulator seed/upgrade installs and every later
Tweak Dev artifact. The production release signing path remains separate.

## One-time phone migration

The already-installed Dev APK from the old workflow was signed with a
runner-specific key that no longer exists. It cannot be updated by a newly
created permanent key. Android will reject that certificate change even when
the package ID is identical.

1. Keep the production Tweak app installed; do not uninstall it.
2. Back up any files/data that exist only inside Tweak Dev. App-private data
   may be lost during this one-time migration.
3. After the secrets are configured and a new persistent-key Dev APK passes
   emulator tests, uninstall **Tweak Dev only** once.
4. Install the new Dev APK. Future Dev builds will update in place and retain
   the Dev app's data, provided this key is kept unchanged and backed up.

Do not rotate or regenerate this key. If it is lost, Android will again reject
in-place updates to installations signed with it.
