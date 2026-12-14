"""Regression contract: SAF copy verifies persisted destination size.

Run: python3 -m unittest discover -s tools -p 'test_copy_persisted_size.py'
This checks source structure; device/provider integration testing remains necessary.
"""
from pathlib import Path
import unittest

SOURCE = Path(__file__).resolve().parents[1] / "app/src/main/java/com/study/pwjarvis/FileManagerActivity.java"


class CopyPersistedSizeRegression(unittest.TestCase):
    def test_destination_size_checked_after_stream_closes(self):
        code = SOURCE.read_text(encoding="utf-8")
        method = code[code.index("private void copyToDestination("):code.index("private void editName(", code.index("private void copyToDestination("))]
        flush = method.index("output.flush();")
        complete = method.index("transferComplete = true;")
        check = method.index('persisted.getLong(0) != totalBytes')
        failed = method.index('throw new IOException("Destination size differs after copy")')
        success = method.index("success = transferComplete")
        self.assertLess(flush, complete)
        self.assertLess(complete, check)
        self.assertLess(check, failed)
        self.assertLess(failed, success)
        self.assertIn("new String[]{OpenableColumns.SIZE}", method)
        self.assertIn("if (totalBytes >= 0)", method)

    def test_failed_copy_preserves_destination(self):
        code = SOURCE.read_text(encoding="utf-8")
        method = code[code.index("private void copyToDestination("):code.index("private void editName(", code.index("private void copyToDestination("))]
        self.assertIn("Copy incomplete; destination retained for user review", method)
        self.assertNotIn("deleteDocument(destination)", method)


if __name__ == "__main__":
    unittest.main()
