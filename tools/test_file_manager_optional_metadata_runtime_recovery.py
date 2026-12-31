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


def catch_body(source: str, marker: str) -> str:
    """Return only the braced body for the catch clause identified by marker."""
    start = source.index(marker)
    opening = source.index("{", start)
    depth = 0
    for index in range(opening, len(source)):
        if source[index] == "{":
            depth += 1
        elif source[index] == "}":
            depth -= 1
            if depth == 0:
                return source[opening + 1:index]
    raise AssertionError(f"Unclosed catch body: {marker}")


class FileManagerOptionalMetadataRuntimeRecovery(unittest.TestCase):
    def test_runtime_metadata_query_failure_does_not_revoke_completed_copy(self):
        size_check = COPY.split("// Some SAF providers acknowledge writes", 1)[1].split(
            "// Stream close may complete", 1
        )[0]
        self.assertIn("catch (RuntimeException unavailable)", size_check)
        self.assertIn("Destination size metadata unavailable", size_check)
        optional_handler = catch_body(size_check, "catch (RuntimeException unavailable)")
        self.assertNotIn("transferComplete = false", optional_handler)

    def test_reported_size_mismatch_remains_a_hard_failure(self):
        mismatch = 'throw new IOException("Destination size differs after copy")'
        size_check = COPY.split("// Some SAF providers acknowledge writes", 1)[1].split(
            "// Stream close may complete", 1
        )[0]
        self.assertIn(mismatch, size_check)
        self.assertLess(
            size_check.index(mismatch),
            size_check.index("catch (RuntimeException unavailable)"),
        )

    def test_content_digest_verification_is_unchanged(self):
        self.assertIn("MessageDigest.isEqual(writtenDigest.digest(), persistedDigest.digest())", COPY)
        self.assertIn("contentVerified = true;", COPY)


if __name__ == "__main__":
    unittest.main()
