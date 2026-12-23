from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
MERGE = (ROOT / "app/src/main/java/com/study/pwjarvis/PdfMerge.java").read_text(encoding="utf-8")
COPY = (ROOT / "app/src/main/java/com/study/pwjarvis/PdfCopyTools.java").read_text(encoding="utf-8")


class PdfUriNullGuardTests(unittest.TestCase):
    def test_identity_handles_null_uri_without_dereferencing(self):
        self.assertIn('if (uri == null) return "";', MERGE)

    def test_merge_rejects_missing_destination_before_scheme_access(self):
        self.assertIn('destination == null || !"content".equals(destination.getScheme())', MERGE)

    def test_merge_rejects_empty_source_identity(self):
        self.assertIn('key == null || key.isEmpty() || key.equals(outputId)', MERGE)

    def test_publish_rejects_missing_destination_and_result(self):
        self.assertIn('destination == null || !"content".equals(destination.getScheme()) || result == null', MERGE)

    def test_copy_tools_rejects_missing_destination(self):
        self.assertIn('dest==null || !"content".equals(dest.getScheme())', COPY)


if __name__ == "__main__":
    unittest.main()
