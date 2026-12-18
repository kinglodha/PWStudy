# TWEAK updates

Keep the original app installed until its data has been checked. Builds 643 and 652 used
`com.study.pwjarvis` with different Android debug certificates. Android treats
`com.study.tweek` as a separate app. The first install will need fresh file grants.
Export available reader settings and bookmarks from the old app before migration.
Files inside the old app's private storage must be copied out before removing it.
The code namespace remains `com.study.pwjarvis` to preserve component class names.

## Configure once on a trusted computer

Use Python 3, a JDK with keytool, and GitHub CLI authenticated as a repository administrator.
Review all workflows with access to the repository secrets. Back up the private key and
passwords separately and never send them in chat, paste them in logs or commit them to Git.

For a package already installed as `com.study.tweek`, reuse the exact original keystore.

```sh
python3 tools/configure_signing.py "$HOME/.tweak/original.jks" --alias ORIGINAL_ALIAS
```

Only if there has never been a signed standard release and no existing key, create one once.

```sh
python3 tools/configure_signing.py "$HOME/.tweak/release.p12" --create
```

The helper asks before uploading. It refuses to overwrite an existing setup.
For a partial setup, finish it under Settings → Secrets and variables → Actions.
Set secrets `TWEAK_KEYSTORE_BASE64` (single-line base64), `TWEAK_KEYSTORE_PASSWORD`,
`TWEAK_KEY_ALIAS` and `TWEAK_KEY_PASSWORD`. Set the variable
`TWEAK_SIGNING_CERT_SHA256` to the SHA-256 digest of the public signing certificate.
Use `keytool -list -v -keystore <file> -alias <alias>` to obtain it.

## Verify an update

1. Run **Build Android APK** on main. Without credentials CI checks compilation and
   manifests only. Partial credentials or a mismatched certificate block publication.
2. Use **TWEAK-update** for updates. **TWEAK-preview** has its own package and data.
   Local debug builds use a separate .dev package. Versions use 100000 plus the workflow
   run number. Start a fresh run for every new version and preserve the workflow counter.
3. Check the installed package, version and signing fingerprint against the next release.
   On a test device open a PDF, save a bookmark, change a setting and install the next
   standard APK with `adb install -r TWEAK.apk`. Confirm data and file access survive.
   A successful build alone does not validate an upgrade. Never uninstall on a mismatch.
