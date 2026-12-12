"""Regression contracts for copy source stream safety."""
from pathlib import Path
import unittest

SOURCE = Path(__file__).resolve().parents[1] / "app/src/main/java/com/study/pwjarvis/FileManagerActivity.java"


class CopySourceOpenSafetyTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.source = SOURCE.read_text(encoding="utf-8")
        cls.copy = cls.source.split("private void copyToDestination(Uri source, Uri destination)", 1)[1]

    def test_source_stream_is_required_before_truncating_destination(self):
        self.assertIn("new java.io.BufferedInputStream(openRequiredCopySource(source))", self.copy)
        self.assertLess(self.copy.index("input.reset()"),
                        self.copy.index("openCopyDestinationUnlessCancelled(destination)"))
        self.assertLess(self.copy.index("openRequiredCopySource(source)"),
                        self.copy.index("openCopyDestinationUnlessCancelled(destination)"))
        output_helper = self.source.split("private java.io.OutputStream openCopyDestinationUnlessCancelled", 1)[1].split("private void copyToDestination", 1)[0]
        self.assertIn('openOutputStream(destination, "w")', output_helper)

    def test_null_source_stream_fails_before_output_is_opened(self):
        helper = self.source.split("private java.io.InputStream openRequiredCopySource(Uri source)", 1)[1].split("private java.io.OutputStream openCopyDestinationUnlessCancelled", 1)[0]
        self.assertIn("getContentResolver().openInputStream(source)", helper)
        self.assertIn('if (input == null) throw new IOException(', helper)
        self.assertNotIn("openOutputStream(", helper)

    def test_destination_preflight_still_runs_before_source_and_output(self):
        worker = self.copy.split("io.execute(() ->", 1)[1]
        self.assertLess(worker.index("verifyEmptyCopyDestination(destination)"),
                        worker.index("openRequiredCopySource(source)"))


if __name__ == "__main__":
    unittest.main()
