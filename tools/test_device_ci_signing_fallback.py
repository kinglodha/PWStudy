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

    def test_certificate_pin_without_keystore_fails_closed(self):
        step = WORKFLOW.split(
            "- name: Load or create an isolated Tweak Dev test signing key", 1
        )[1].split("- uses: actions/setup-java", 1)[0]
        self.assertIn('if [[ "$present" == 0 ]]; then', step)
        self.assertIn('if [[ -n "$DEV_CERT_SHA256" ]]; then', step)
        self.assertIn("certificate pin is configured without its keystore secrets", step)
        self.assertIn("exit 1", step)
        self.assertLess(step.index('if [[ -n "$DEV_CERT_SHA256" ]]; then'), step.index("keytool -genkeypair"))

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

    def test_disposable_key_cannot_publish_an_installable_artifact(self):
        upload = WORKFLOW.split("- name: Upload the tested Tweak Dev APK", 1)[1].split(
            "- name: Report emulator-only signing fallback", 1
        )[0]
        self.assertIn("steps.dev_signing.outputs.persistent == 'true'", upload)

    def test_credentials_are_masked_before_export_to_later_steps(self):
        step = WORKFLOW.split(
            "- name: Load or create an isolated Tweak Dev test signing key", 1
        )[1].split("- uses: actions/setup-java", 1)[0]
        for variable in ("DEV_KEYSTORE_B64", "DEV_KEYSTORE_PASSWORD", "DEV_KEY_PASSWORD"):
            self.assertIn(f'echo "::add-mask::${{!name}}"', step)
        mask = step.index('echo "::add-mask::$password"')
        export = step.index('echo "TWEAK_DEV_KEYSTORE_PASSWORD=$password"')
        self.assertLess(mask, export)

    def test_fallback_does_not_write_repository_secrets(self):
        step = WORKFLOW.split(
            "- name: Load or create an isolated Tweak Dev test signing key", 1
        )[1].split("- uses: actions/setup-java", 1)[0]
        self.assertNotIn("gh secret set", step)
        self.assertNotIn("gh variable set", step)
        self.assertIn("No repository secrets or variables were changed", WORKFLOW)

    def test_persistent_signer_checks_keystore_and_final_apk_identity(self):
        script = (ROOT / "tools" / "sign_dev_apk.sh").read_text(encoding="utf-8")
        device = (ROOT / "tools" / "device_check.sh").read_text(encoding="utf-8")
        for token in ("TWEAK_DEV_KEYSTORE_PATH", "TWEAK_DEV_KEY_ALIAS",
                      "TWEAK_DEV_KEYSTORE_PASSWORD", "TWEAK_DEV_KEY_PASSWORD",
                      "TWEAK_DEV_CERT_SHA256", "com.study.tweek.dev"):
            self.assertIn(token, script)
        self.assertIn("Dev keystore certificate mismatch", script)
        self.assertIn("application-debuggable", script)
        self.assertGreaterEqual(device.count("sign_dev_if_configured"), 3)
        self.assertIn("install_test seed", device)
        self.assertIn("install_test verify", device)

    def test_persistent_signing_requires_an_independent_certificate_pin(self):
        step = WORKFLOW.split(
            "- name: Load or create an isolated Tweak Dev test signing key", 1
        )[1].split("- uses: actions/setup-java", 1)[0]
        self.assertIn("DEV_CERT_SHA256: ${{ vars.TWEAK_DEV_SIGNING_CERT_SHA256 }}", WORKFLOW)
        self.assertIn("TWEAK_DEV_SIGNING_CERT_SHA256 repository variable", WORKFLOW)
        self.assertIn("TWEAK_DEV_SIGNING_PERSISTENT=true", step)
        self.assertIn("TWEAK_DEV_CERT_SHA256=$DEV_CERT_SHA256", step)
        device = (ROOT / "tools" / "device_check.sh").read_text(encoding="utf-8")
        persistent = device.split('if [[ "${TWEAK_DEV_SIGNING_PERSISTENT:-false}" == true ]]', 1)[1]
        self.assertIn("TWEAK_DEV_CERT_SHA256:?Independent persistent Dev certificate pin is required", persistent)
        self.assertNotIn("keytool -exportcert", persistent.split("else", 1)[0])

    def test_ephemeral_fallback_derives_only_its_one_run_certificate(self):
        device = (ROOT / "tools" / "device_check.sh").read_text(encoding="utf-8")
        fallback = device.split("else", 1)[1].split("fi", 1)[0]
        self.assertIn("keytool -exportcert", fallback)
        self.assertIn("TWEAK_DEV_SIGNING_PERSISTENT", device)

    def test_signing_report_distinguishes_ephemeral_from_persistent_identity(self):
        script = (ROOT / "tools" / "sign_dev_apk.sh").read_text(encoding="utf-8")
        self.assertIn('if [[ "${TWEAK_DEV_SIGNING_PERSISTENT:-false}" == true ]]', script)
        self.assertIn("Verified persistent Dev signer", script)
        self.assertIn("Verified one-run Dev signer", script)
        self.assertIn("not update-stable", script)

    def test_signing_documentation_requires_independent_repository_pin(self):
        doc = (ROOT / "docs" / "TWEAK_DEV_SIGNING.md").read_text(encoding="utf-8")
        self.assertIn("TWEAK_DEV_SIGNING_CERT_SHA256", doc)
        self.assertIn("independently", doc)
        self.assertIn("four Dev secrets", doc)
        self.assertIn("fails closed", doc)
        self.assertNotIn("The device test derives the certificate SHA-256 fingerprint from this Dev keystore.", doc)

    def test_signer_never_uses_the_production_release_keystore(self):
        script = (ROOT / "tools" / "sign_dev_apk.sh").read_text(encoding="utf-8")
        self.assertIn("TWEAK_DEV_KEYSTORE_PATH", script)
        self.assertNotIn("TWEAK_KEYSTORE_PATH", script)
        self.assertIn("apk_signer_digest.py", script)

    def test_signer_cleanup_removes_all_temporary_sidecars(self):
        script = (ROOT / "tools" / "sign_dev_apk.sh").read_text(encoding="utf-8")
        self.assertIn('trap \'rm -f "$stage" "$stage.cert" "$stage.badging"\' EXIT', script)


    def test_signed_apk_is_published_only_after_all_identity_checks(self):
        script = (ROOT / "tools" / "sign_dev_apk.sh").read_text(encoding="utf-8")
        publish = script.index('mv "$stage" "$apk"')
        required_checks = (
            '[[ "$actual" == "$pin" ]]',
            'grep -F "package: name=\'com.study.tweek.dev\' versionCode=\'$version\'"',
            'grep -Fx "application-label:\'Tweak Dev\'"',
            "application-debuggable",
        )
        for check in required_checks:
            with self.subTest(check=check):
                self.assertLess(script.index(check), publish)
        self.assertEqual(script.count('mv "$stage" "$apk"'), 1)


    def test_verified_apk_is_staged_on_destination_filesystem(self):
        script = (ROOT / "tools" / "sign_dev_apk.sh").read_text(encoding="utf-8")
        destination_dir = 'out_dir=$(dirname "$apk")'
        same_filesystem_stage = 'stage=$(mktemp "$out_dir/.tweak-dev-XXXXXX.apk")'
        self.assertIn(destination_dir, script)
        self.assertIn(same_filesystem_stage, script)
        self.assertLess(script.index(destination_dir), script.index(same_filesystem_stage))
        self.assertLess(script.index(same_filesystem_stage), script.index('mv "$stage" "$apk"'))


    def test_signing_failure_trap_is_armed_before_external_signer_runs(self):
        script = (ROOT / "tools" / "sign_dev_apk.sh").read_text(encoding="utf-8")
        stage = script.index('stage=$(mktemp "$out_dir/.tweak-dev-XXXXXX.apk")')
        cleanup = script.index('trap \'rm -f "$stage" "$stage.cert" "$stage.badging"\' EXIT')
        sign = script.index('"$signer" sign --ks')
        self.assertLess(stage, cleanup)
        self.assertLess(cleanup, sign)


if __name__ == "__main__":
    unittest.main()
