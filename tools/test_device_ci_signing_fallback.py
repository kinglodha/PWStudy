"""Guard the emulator-only signing fallback from leaking disposable APKs."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
WORKFLOW = (ROOT / ".github/workflows/android.yml").read_text(encoding="utf-8")


class DeviceCiSigningFallbackTests(unittest.TestCase):
    def test_missing_all_dev_secrets_uses_ephemeral_test_key(self):
        step = WORKFLOW.split(
            "- name: Load or create an isolated Tweak Dev test signing key", 1
        )[1].split("- uses: actions/setup-java", 1)[0]
        self.assertIn('if [[ "$present" == 0 ]]', step)
        self.assertIn("keytool -genkeypair", step)
        self.assertIn('echo "persistent=false" >> "$GITHUB_OUTPUT"', step)
        self.assertIn("one-run key for emulator tests only", step)

    def test_partial_persistent_configuration_fails_closed(self):
        step = WORKFLOW.split(
            "- name: Load or create an isolated Tweak Dev test signing key", 1
        )[1].split("- uses: actions/setup-java", 1)[0]
        self.assertIn('elif [[ "$missing" != 0 ]]', step)
        self.assertIn("Persistent Dev signing is only partially configured", step)
        self.assertIn("exit 1", step)

    def test_complete_persistent_configuration_is_preserved(self):
        step = WORKFLOW.split(
            "- name: Load or create an isolated Tweak Dev test signing key", 1
        )[1].split("- uses: actions/setup-java", 1)[0]
        self.assertIn("printf '%s' \"$DEV_KEYSTORE_B64\" | base64 --decode", step)
        self.assertIn('echo "persistent=true" >> "$GITHUB_OUTPUT"', step)
        for variable in (
            "TWEAK_DEV_KEYSTORE_PATH",
            "TWEAK_DEV_KEYSTORE_PASSWORD",
            "TWEAK_DEV_KEY_ALIAS",
            "TWEAK_DEV_KEY_PASSWORD",
        ):
            self.assertIn(variable, step)

    def test_persistent_dev_certificate_must_match_the_pinned_fingerprint(self):
        step = WORKFLOW.split(
            "- name: Load or create an isolated Tweak Dev test signing key", 1
        )[1].split("- uses: actions/setup-java", 1)[0]
        self.assertIn("TWEAK_DEV_SIGNING_CERT_SHA256", step)
        self.assertIn("Missing or invalid TWEAK_DEV_SIGNING_CERT_SHA256", step)
        self.assertIn("Dev keystore certificate does not match", step)
        self.assertIn('[[ "$actual" == "$pin" ]]', step)

    def test_disposable_key_cannot_publish_an_installable_artifact(self):
        upload = WORKFLOW.split("- name: Upload the tested Tweak Dev APK", 1)[1].split(
            "- name: Report emulator-only signing fallback", 1
        )[0]
        self.assertIn("steps.dev_signing.outputs.persistent == 'true'", upload)

    def test_fallback_does_not_write_repository_secrets(self):
        step = WORKFLOW.split(
            "- name: Load or create an isolated Tweak Dev test signing key", 1
        )[1].split("- uses: actions/setup-java", 1)[0]
        self.assertNotIn("gh secret set", step)
        self.assertNotIn("gh variable set", step)
        self.assertIn("No repository secrets or variables were changed", WORKFLOW)


if __name__ == "__main__":
    unittest.main()
