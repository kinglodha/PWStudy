"""Regression contracts for cancellation between SAF source and destination opens.

Run: python -m unittest tools.test_copy_cancel_before_output
These source contracts complement, but do not replace, Android provider tests.
"""
from pathlib import Path
import re
import unittest

SOURCE = Path(__file__).resolve().parents[1] / "app/src/main/java/com/study/pwjarvis/FileManagerActivity.java"


class CopyCancelBeforeOutputTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.source = SOURCE.read_text(encoding="utf-8")

    def test_source_opens_before_guarded_destination(self):
        worker = self.source.split("private void copyToDestination(Uri source, Uri destination)", 1)[1]
        # The buffered source probe deliberately separates source opening from
        # destination opening; requiring adjacent declarations is now obsolete.
        self.assertIn("new java.io.BufferedInputStream(openRequiredCopySource(source))", worker)
        self.assertLess(worker.index("openRequiredCopySource(source)"),
                        worker.index("openCopyDestinationUnlessCancelled(destination)"))
        self.assertLess(worker.index("input.reset()"),
                        worker.index("openCopyDestinationUnlessCancelled(destination)"))

    def test_cancellation_guard_precedes_truncating_open(self):
        helper = self.source.split("private java.io.OutputStream openCopyDestinationUnlessCancelled", 1)[1]
        helper = helper.split("private void copyToDestination", 1)[0]
        self.assertIn("Thread.currentThread().isInterrupted()", helper)
        self.assertIn("CANCEL_COPY.get()", helper)
        self.assertLess(helper.index("CANCEL_COPY.get()"), helper.index('openOutputStream(destination, "w")'))
        self.assertIn("throw new IOException", helper)

    def test_no_direct_truncating_open_in_copy_worker(self):
        worker = self.source.split("private void copyToDestination", 1)[1]
        self.assertNotIn('openOutputStream(destination, "w")', worker)


if __name__ == "__main__":
    unittest.main()
