"""Regression contracts for scoped-storage Downloads export lifecycle."""
from pathlib import Path
import unittest

SOURCE = Path(__file__).resolve().parents[1] / "app/src/main/java/com/study/pwjarvis/LibraryActivity.java"


class DownloadsExportContracts(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.method = SOURCE.read_text(encoding="utf-8").split(
            "private void exportToDownloads(File file)", 1
        )[1].split("private void choosePdfsToMerge()", 1)[0]

    def test_pending_before_insert_and_publish_after_copy(self):
        code = self.method
        self.assertLess(code.index("MediaStore.Downloads.IS_PENDING, 1"),
                        code.index("getContentResolver().insert("))
        self.assertLess(code.index("out.flush()"),
                        code.index("MediaStore.Downloads.IS_PENDING, 0"))
        self.assertLess(code.index("MediaStore.Downloads.IS_PENDING, 0"),
                        code.index("getContentResolver().update("))

    def test_failed_export_removes_created_entry(self):
        code = self.method
        self.assertIn("Uri uri = null;", code)
        self.assertIn("if (uri != null)", code)
        self.assertIn("getContentResolver().delete(uri, null, null)", code)
        self.assertIn("catch (Exception cleanupFailure)", code)


if __name__ == "__main__":
    unittest.main()
