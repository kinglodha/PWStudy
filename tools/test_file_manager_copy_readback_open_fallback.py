#!/usr/bin/env python3
"""Regression checks for optional SAF copy readback stream opening."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
SOURCE = (ROOT / "app/src/main/java/com/study/pwjarvis/FileManagerActivity.java").read_text()
COPY = SOURCE.split("private void copyToDestination(Uri source, Uri destination)", 1)[1].split(
    "private void editName(Entry e)", 1
)[0]


class FileManagerCopyReadbackOpenFallback(unittest.TestCase):
    def test_unavailable_readback_open_is_reported_as_unverified_copy(self):
        open_attempt = COPY.index("verificationStream = getContentResolver().openInputStream(destination)")
        fallback = COPY.index("catch (IOException | RuntimeException unavailable)", open_attempt)
        no_stream = COPY.index("Destination readback unsupported; copy not content-verified", fallback)
        self.assertLess(open_attempt, fallback)
        self.assertLess(fallback, no_stream)
        self.assertIn("if (verificationStream != null)", COPY)

    def test_returned_readback_stream_is_still_checked_for_integrity(self):
        verify = COPY.split("if (verificationStream != null)", 1)[1].split(
            "// Some SAF providers acknowledge writes", 1
        )[0]
        self.assertIn("verify.read(verifyBuffer)", verify)
        self.assertIn("Destination content differs after copy", verify)
        self.assertIn("throw new IOException", verify)
        self.assertIn("contentVerified = true", verify)

    def test_only_open_failure_is_optional_not_readback_corruption(self):
        open_section = COPY.split("verificationStream = getContentResolver().openInputStream(destination)", 1)[1].split(
            "if (verificationStream != null)", 1
        )[0]
        self.assertIn("catch (IOException | RuntimeException unavailable)", open_section)
        verify_section = COPY.split("if (verificationStream != null)", 1)[1].split(
            "else {", 1
        )[0]
        self.assertNotIn("catch (IOException", verify_section)
        self.assertIn("MessageDigest.isEqual", verify_section)


if __name__ == "__main__":
    unittest.main()
