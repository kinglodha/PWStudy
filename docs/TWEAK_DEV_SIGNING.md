# Persistent TWEAK Dev updates

The development package is `com.study.tweek.dev`. It can be updated in place
only when each build is signed with the same private key. The default CI fallback
uses a temporary runner key and is not suitable for cross-run updates.

## One-time setup

Create a dedicated Dev keystore on a trusted computer. Do not reuse the
production `com.study.tweek` key. Back up the Dev keystore and passwords offline.
Configure these repository Actions secrets:

- `TWEAK_DEV_KEYSTORE_BASE64`
- `TWEAK_DEV_KEYSTORE_PASSWORD`
- `TWEAK_DEV_KEY_ALIAS`
- `TWEAK_DEV_KEY_PASSWORD`

Configure the Actions variable `TWEAK_DEV_SIGNING_CERT_SHA256` to the SHA-256
fingerprint of the Dev keystore certificate. The workflow never creates, rotates,
or uploads secrets. It fails closed on a partial configuration or certificate
mismatch. With all values present, the Android 15 seed and upgrade phases use
the same pinned Dev key and the exact tested APK is published.

If these values are absent, CI retains the temporary-key fallback and clearly
marks that APK as non-upgradeable across separate workflow runs.

Never uninstall the existing `com.study.tweek` application to install Dev.
The Dev package is separate and has separate application data.
