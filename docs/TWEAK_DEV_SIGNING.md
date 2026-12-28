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
keytool -genkeypair -v -keystore tweak-dev-signing.p12 -storetype PKCS12 \
  -alias tweak-dev -keyalg RSA -keysize 3072 -validity 10000
base64 -w 0 tweak-dev-signing.p12 > tweak-dev-signing.base64
keytool -exportcert -keystore tweak-dev-signing.p12 -alias tweak-dev \
  | sha256sum
```

Record the SHA-256 digest from the final command independently. Do not derive
the expected pin inside CI from the same keystore being checked: that would
allow a replacement key to supply its own expected identity.

Keep the keystore and its passwords in a secure backup. Never commit either
file to the repository. Add these four GitHub Actions repository secrets in
Settings -> Secrets and variables -> Actions:

- `TWEAK_DEV_KEYSTORE_BASE64`: complete one-line contents of
  `tweak-dev-signing.base64`
- `TWEAK_DEV_KEYSTORE_PASSWORD`: keystore password
- `TWEAK_DEV_KEY_ALIAS`: `tweak-dev`
- `TWEAK_DEV_KEY_PASSWORD`: password for the `tweak-dev` key

Also add the independent digest as the repository Actions variable
`TWEAK_DEV_SIGNING_CERT_SHA256`. Store the 64 hexadecimal characters
(with or without colon separators); do not put the digest in a secret or
commit it as a repository file.

Delete the temporary base64 file after the secret has been saved securely.
The device workflow uses an ephemeral key only when none of the four Dev
keystore secrets are configured. A partially configured keystore fails closed.
Persistent signing requires all four secrets and the independent certificate
variable. The workflow compares the configured pin with the keystore
certificate, signs both emulator seed/upgrade APKs, and verifies the resulting
APK certificate, package ID, version and debuggable flag before staging.
The production release signing path remains separate and is not changed by
the Dev signing configuration.

## One-time phone migration

The already-installed Dev APK from the old workflow was signed with a
runner-specific key that no longer exists. It cannot be updated by a newly
created permanent key. Android will reject that certificate change even when
the package ID is identical.

1. Keep the production Tweak app installed; do not uninstall it.
2. Back up any files/data that exist only inside Tweak Dev. App-private data
   may be lost during this one-time migration.
3. After all four Dev secrets and the independent certificate variable are
   configured, and a persistent-key Dev APK passes emulator tests, uninstall
   **Tweak Dev only** once.
4. Install the new Dev APK. Future Dev builds will update in place and retain
   the Dev app's data, provided this key and its independently recorded pin
   remain unchanged and backed up.

Do not rotate or regenerate this key. If it is lost, Android will again reject
in-place updates to installations signed with it.
