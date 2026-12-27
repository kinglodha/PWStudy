"""Static safety contract for persistent Dev APK signing."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parent
SCRIPT = (ROOT / "sign_dev_apk.sh").read_text(encoding="utf-8")
DEVICE = (ROOT / "device_check.sh").read_text(encoding="utf-8")
WORKFLOW = (ROOT.parent / ".github" / "workflows" / "android.yml").read_text(encoding="utf-8")


class PersistentDevSigningTests(unittest.TestCase):
    def test_dedicated_dev_identity_is_pinned_and_separate(self):
        for token in ("TWEAK_DEV_KEYSTORE_PATH", "TWEAK_DEV_KEY_ALIAS",
                      "TWEAK_DEV_KEYSTORE_PASSWORD", "TWEAK_DEV_KEY_PASSWORD",
                      "TWEAK_DEV_CERT_SHA256", "com.study.tweek.dev"):
            self.assertIn(token, SCRIPT)
        self.assertIn("Dev keystore certificate mismatch", SCRIPT)
        self.assertIn("application-debuggable", SCRIPT)

    def test_both_upgrade_versions_use_the_same_dev_signer_when_configured(self):
        self.assertGreaterEqual(DEVICE.count("sign_dev_if_configured"), 3)
        self.assertIn("install_test seed", DEVICE)
        self.assertIn("install_test verify", DEVICE)

    def test_workflow_only_reads_dedicated_dev_signing_configuration(self):
        for name in ("TWEAK_DEV_KEYSTORE_BASE64", "TWEAK_DEV_KEYSTORE_PASSWORD",
                     "TWEAK_DEV_KEY_ALIAS", "TWEAK_DEV_KEY_PASSWORD",
                     "TWEAK_DEV_SIGNING_CERT_SHA256"):
            self.assertIn(name, WORKFLOW)
        self.assertNotIn("TWEAK_KEYSTORE_BASE64", WORKFLOW[WORKFLOW.find("device:"):])
