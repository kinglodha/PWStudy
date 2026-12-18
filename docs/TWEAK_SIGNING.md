# TWEAK APK signing and package migration

Standard application ID: `com.study.tweek`. Preview: `com.study.tweek.preview`. The Java namespace remains `com.study.pwjarvis` to preserve activity and launcher-alias class names.

In repository Settings > Secrets and variables > Actions, set the following repository secrets using a private, backed-up keystore (never commit the key):
- TWEAK_KEYSTORE_BASE64: base64 of the private keystore
- TWEAK_KEYSTORE_PASSWORD
- TWEAK_KEY_ALIAS
- TWEAK_KEY_PASSWORD

Set repository variable TWEAK_SIGNING_CERT_SHA256 to the signing certificate's SHA-256 fingerprint (not the keystore file hash). Obtain it using keytool -list -v -keystore /path/to/keystore -alias YOUR_ALIAS. Keep the same keystore and certificate across future builds. CI refuses to publish an APK when signing secrets are missing or the certificate differs from the pinned fingerprint.

The first install of the new package is a separate Android app, not an in-place update to com.study.pwjarvis. Export available settings and reading data first; leave the old app installed until data is verified. Subsequent updates must keep the new package ID, signing key and increasing version code. Device upgrade testing is still required.

The workflow uses the same signing identity for the standard and preview APKs. Do not distribute local temporary debug builds as updates.
