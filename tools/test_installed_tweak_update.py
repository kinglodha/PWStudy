"""Regression tests for the read-only APK update preflight."""
import importlib.util
from pathlib import Path
import subprocess
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location(
    "tweak_preflight", Path(__file__).with_name("check_installed_tweak_update.py"))
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)

CERT_A = "a" * 64
CERT_B = "b" * 64


class UpdatePreflightTests(unittest.TestCase):
    def test_badging_and_certificate_reject_missing_or_ambiguous_values(self):
        self.assertEqual(module.badging("package: name='com.study.tweek' versionCode='102000'"),
                         ("com.study.tweek", 102000))
        with self.assertRaises(ValueError):
            module.badging("no package")
        with self.assertRaises(ValueError):
            module.certificate("certificate SHA-256 digest: " + CERT_A + "\n"
                               "certificate SHA-256 digest: " + CERT_B)

    def check_case(self, *, new_package="com.study.tweek", new_version=101000,
                   old_version=100999, new_cert=CERT_A, old_cert=CERT_A,
                   expected_error=None):
        def fake_run(*args):
            if args[0] == "adb":
                return "package:/data/app/example/base.apk\n"
            if args[0] == "aapt":
                version = old_version if args[-1].endswith("installed.apk") else new_version
                package = "com.study.tweek" if args[-1].endswith("installed.apk") else new_package
                return f"package: name='{package}' versionCode='{version}'"
            if args[0] == "apksigner":
                digest = old_cert if args[-1].endswith("installed.apk") else new_cert
                return "Number of signers: 1\nSigner #1 certificate SHA-256 digest: " + digest
            raise AssertionError(args)

        with patch.object(module, "run", side_effect=fake_run), patch.object(
                module.subprocess, "run", return_value=subprocess.CompletedProcess([], 0)):
            if expected_error:
                with self.assertRaisesRegex(ValueError, expected_error):
                    module.preflight(Path("TWEAK.apk"), "adb", "aapt", "apksigner")
            else:
                self.assertEqual(module.preflight(Path("TWEAK.apk"), "adb", "aapt", "apksigner"),
                                 ("com.study.tweek", old_version, new_version))

    def test_reject_multiple_signers_even_with_matching_digest(self):
        report = ("Number of signers: 2\\n"
                  "Signer #1 certificate SHA-256 digest: " + CERT_A + "\\n"
                  "Signer #2 certificate SHA-256 digest: " + CERT_A)
        with self.assertRaisesRegex(ValueError, "exactly one APK signer"):
            module.certificate(report)

    def test_reject_missing_signer_count(self):
        with self.assertRaisesRegex(ValueError, "exactly one APK signer"):
            module.certificate("Signer #1 certificate SHA-256 digest: " + CERT_A)

    def test_matching_package_certificate_and_higher_version(self):
        self.check_case()

    def test_reject_dev_or_preview_package(self):
        for package in ("com.study.tweek.dev", "com.study.tweek.preview"):
            with self.subTest(package=package):
                self.check_case(new_package=package, expected_error="Not a standard TWEAK")

    def test_reject_downgrade_and_same_version(self):
        for version in (100999, 100998):
            with self.subTest(version=version):
                self.check_case(new_version=version, expected_error="must exceed")

    def test_reject_different_signer(self):
        self.check_case(new_cert=CERT_B, expected_error="Signing certificate mismatch")


if __name__ == "__main__":
    unittest.main()
