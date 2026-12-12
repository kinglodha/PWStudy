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

    def test_local_aliases_use_canonical_paths_before_destination_open(self):
        guard = self.source.split("private boolean sameDocument(Uri source, Uri destination)", 1)[1].split("private void copyToDestination", 1)[0]
        self.assertIn('"file".equals(source.getScheme())', guard)
        self.assertIn('"file".equals(destination.getScheme())', guard)
        self.assertIn("new File(sourcePath).getCanonicalFile()", guard)
        self.assertIn("new File(destinationPath).getCanonicalFile()", guard)
        self.assertIn("return sourcePath == null || destinationPath == null", guard)
        self.assertIn("catch (IOException | RuntimeException unsafePath)", guard)
        self.assertIn("return true; // Fail closed", guard)

    def test_alias_guard_precedes_any_destination_write(self):
        self.assertLess(self.copy.index("sameDocument(source, destination)"),
                        self.copy.index("openCopyDestinationUnlessCancelled(destination)"))

    def test_source_metadata_precedes_truncating_destination_open(self):
        # A source provider should be queried before any destination stream
        # can truncate an aliased document.
        self.assertLess(self.copy.index("query(source,"),
                        self.copy.index("openCopyDestinationUnlessCancelled(destination)"))
        self.assertLess(self.copy.index("openRequiredCopySource(source)"),
                        self.copy.index("openCopyDestinationUnlessCancelled(destination)"))

    def test_source_read_probe_precedes_destination_open(self):
        self.assertIn("new java.io.BufferedInputStream(openRequiredCopySource(source))", self.copy)
        self.assertLess(self.copy.index("int firstByte = input.read()"),
                        self.copy.index("openCopyDestinationUnlessCancelled(destination)"))
        self.assertIn("input.reset()", self.copy)
        self.assertIn("firstByte == -1 && totalBytes > 0", self.copy)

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
