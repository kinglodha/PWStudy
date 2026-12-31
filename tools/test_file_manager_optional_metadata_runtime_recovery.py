#!/usr/bin/env python3
"""Regression contract for optional SAF destination-size metadata failures.

This is a source-level test, not a physical document-provider test.
"""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
SOURCE = (ROOT / "app/src/main/java/com/study/pwjarvis/FileManagerActivity.java").read_text()
COPY = SOURCE.split("private void copyToDestination(Uri source, Uri destination)", 1)[1].split(
    "private void editName(Entry e)", 1
)[0]


class FileManagerOptionalMetadataRuntimeRecovery(unittest.TestCase):
    def test_runtime_metadata_query_failure_does_not_revoke_completed_copy(self):
        size_check = COPY.split("// Some SAF providers acknowledge writes", 1)[1].split(
            "// Stream close may complete", 1
        )[0]
        self.assertIn("catch (RuntimeException unavailable)", size_check)
        self.assertIn("Destination size metadata unavailable", size_check)
        self.assertNotIn("transferComplete = false", size_check)

    def test_reported_size_mismatch_remains_a_hard_failure(self):
        mismatch = 'throw new IOException("Destination size differs after copy")'
        self.assertIn(mismatch, COPY)
        self.assertLess(COPY.index(mismatch), COPY.index("catch (RuntimeException unavailable)"))

    def test_content_digest_verification_is_unchanged(self):
        self.assertIn("MessageDigest.isEqual(writtenDigest.digest(), persistedDigest.digest())", COPY)
        self.assertIn("contentVerified = true;", COPY)


if __name__ == "__main__":
    unittest.main()
