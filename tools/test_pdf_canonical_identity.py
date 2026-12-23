#!/usr/bin/env python3
"""Regression checks for stable PDF identity across local URI aliases."""

from pathlib import Path
import unittest

SOURCE = Path(
    "app/src/main/java/com/study/pwjarvis/PdfMerge.java"
).read_text(encoding="utf-8")


class PdfCanonicalIdentityRegression(unittest.TestCase):
    def test_primary_storage_document_uses_canonical_file_identity(self):
        self.assertIn('"com.android.externalstorage.documents".equals(uri.getAuthority())', SOURCE)
        self.assertIn('id.startsWith("primary:")', SOURCE)
        self.assertIn("fileIdentity(new File(android.os.Environment.getExternalStorageDirectory()", SOURCE)

    def test_file_uri_uses_the_same_canonical_identity_helper(self):
        self.assertIn('if ("file".equals(uri.getScheme()))', SOURCE)
        self.assertIn("fileIdentity(new File(path))", SOURCE)
        self.assertIn('return "file:" + file.getCanonicalPath();', SOURCE)

    def test_canonicalization_failure_keeps_a_deterministic_fallback(self):
        self.assertIn("catch (IOException unavailable)", SOURCE)
        self.assertIn('return "file:" + file.getAbsolutePath();', SOURCE)

    def test_null_uri_is_rejected_explicitly(self):
        self.assertIn('if (uri == null) throw new IllegalArgumentException("Document URI is required");', SOURCE)


if __name__ == "__main__":
    unittest.main()
