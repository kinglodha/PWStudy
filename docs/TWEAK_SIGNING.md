# TWEAK updates

## Find the APK on GitHub

Open **Actions → Build Android APK**, select the latest successful run for your
branch and scroll to **Artifacts**. Extract the ZIP before installing.

| Artifact | Contents | When to use it |
| --- | --- | --- |
| TWEAK-update-N | TWEAK.apk | Update `com.study.tweek` on main with the original signing certificate. |
| TWEAK-preview-N | TWEAK-Preview.apk | Install the separate preview package from main. |
| TWEAK-Dev-APK-N | TWEAK-Dev-N.apk | Test a separate copy, `com.study.tweek.dev`, on a development branch or while main awaits signing. |
| PDF-emulator-screens | PNG screenshots | Inspect the reader and Documents screen. |

The device job checks the Dev package on Android 15. Only a successful build
and device check can publish the exact APK installed in the second test phase.
The job summary links to the ZIP and lists the APK's SHA-256 digest.
Dev is debuggable and uses a temporary runner key. The upgrade test reuses
that key within one run. A later run can have a different key. Keep important
data in the original app and use Dev for testing only.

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

1. Run **Build Android APK** on main. Complete signing credentials enable the
   standard update and preview. Partial credentials or a mismatched certificate
   fail the build and block APK publication.
2. Use **TWEAK-update** for updates. **TWEAK-preview** has its own package and data.
   Local debug builds use a separate .dev package. Versions use 100000 plus the workflow
   run number. Start a fresh run for every new version and preserve the workflow counter.
3. Check the installed package, version and signing fingerprint against the next release.
   On a test device open a PDF, save a bookmark, change a setting and install the next
   standard APK with `adb install -r TWEAK.apk`. Confirm data and file access survive.
   A successful build alone does not validate an upgrade. Never uninstall on a mismatch.
