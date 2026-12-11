"""Source-level contracts for preserving existing documents during SAF copy."""
from pathlib import Path
import unittest

SOURCE = Path(__file__).resolve().parents[1] / "app/src/main/java/com/study/pwjarvis/FileManagerActivity.java"


class CopyDestinationGuardTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.source = SOURCE.read_text(encoding="utf-8")
        cls.copy = cls.source.split("private void copyToDestination(Uri source, Uri destination)", 1)[1]
        cls.preflight = cls.source.split("private void verifyEmptyCopyDestination(Uri destination)", 1)[1].split("private java.io.InputStream openRequiredCopySource", 1)[0]
        cls.output = cls.source.split("private java.io.OutputStream openCopyDestinationUnlessCancelled", 1)[1].split("private void copyToDestination", 1)[0]

    def test_existing_destination_checked_before_write(self):
        self.assertIn("OpenableColumns.SIZE", self.preflight)
        self.assertIn("existing.getLong(0) > 0", self.preflight)
        self.assertLess(self.copy.index("verifyEmptyCopyDestination(destination)"),
                        self.copy.index("openCopyDestinationUnlessCancelled(destination)"))
        self.assertIn('openOutputStream(destination, "w")', self.output)

    def test_existing_content_is_never_deleted_by_guard(self):
        self.assertNotIn(".delete(", self.preflight)
        self.assertIn("Destination already contains data", self.preflight)
        self.assertIn("destination preserved", self.copy)

    def test_alias_guard_precedes_metadata_query(self):
        self.assertLess(self.copy.index("sameDocument(source, destination)"),
                        self.copy.index("verifyEmptyCopyDestination(destination)"))

    def test_unknown_or_misreported_size_requires_empty_stream(self):
        self.assertIn("openInputStream(destination)", self.preflight)
        self.assertIn("probe.read() != -1", self.preflight)
        self.assertLess(self.copy.index("verifyEmptyCopyDestination(destination)"),
                        self.copy.index("openCopyDestinationUnlessCancelled(destination)"))

    def test_unreadable_destination_fails_closed(self):
        self.assertIn("Cannot inspect copy destination", self.preflight)
        self.assertIn("probe == null || probe.read() != -1", self.preflight)
        self.assertIn("throw new IOException", self.preflight)
        self.assertNotIn('openOutputStream(destination, "w")', self.preflight)


if __name__ == "__main__":
    unittest.main()
