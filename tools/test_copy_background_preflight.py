"""Source-level regression checks for background SAF destination preflight."""
from pathlib import Path
import unittest

SOURCE = Path(__file__).resolve().parents[1] / "app/src/main/java/com/study/pwjarvis/FileManagerActivity.java"


class CopyPreflightThreadingTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.source = SOURCE.read_text(encoding="utf-8")
        cls.method = cls.source.split("private void copyToDestination(Uri source, Uri destination)", 1)[1]

    def test_provider_preflight_not_on_picker_callback_thread(self):
        before_worker = self.method.split("io.execute(() ->", 1)[0]
        self.assertNotIn("verifyEmptyCopyDestination(destination)", before_worker)
        self.assertNotIn("openInputStream(destination)", before_worker)
        self.assertNotIn("query(destination,", before_worker)

    def test_preflight_precedes_truncating_output(self):
        worker = self.method.split("io.execute(() ->", 1)[1]
        self.assertLess(worker.index("verifyEmptyCopyDestination(destination)"),
                        worker.index('openOutputStream(destination, "w")'))

    def test_unreadable_destination_fails_closed(self):
        helper = self.source.split("private void verifyEmptyCopyDestination(Uri destination)", 1)[1].split("private void copyToDestination", 1)[0]
        self.assertIn("probe == null || probe.read() != -1", helper)
        self.assertIn("throws IOException", self.source.split("private void verifyEmptyCopyDestination", 1)[1].split("{", 1)[0])

    def test_cancellation_checked_before_opening_output(self):
        worker = self.method.split("io.execute(() ->", 1)[1]
        self.assertLess(worker.index('CANCEL_COPY.get()) throw new IOException("Copy cancelled before opening destination")'),
                        worker.index('openOutputStream(destination, "w")'))


if __name__ == "__main__":
    unittest.main()
