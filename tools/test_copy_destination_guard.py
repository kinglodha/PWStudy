"""Regression contract for preserving existing documents during SAF copy.

Run from repository root: python -m unittest tools/test_copy_destination_guard.py
"""
from pathlib import Path
import unittest

SOURCE = Path("app/src/main/java/com/study/pwjarvis/FileManagerActivity.java")


class CopyDestinationGuardTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.source = SOURCE.read_text(encoding="utf-8")
        cls.copy = cls.source.split("private void copyToDestination(Uri source, Uri destination)", 1)[1]
        cls.copy = cls.copy.split("private void editName(Entry e)", 1)[0]

    def test_existing_destination_checked_before_write(self):
        self.assertIn("OpenableColumns.SIZE", self.copy)
        self.assertIn("existing.getLong(0) > 0", self.copy)
        self.assertLess(self.copy.index("existing.getLong(0) > 0"),
                        self.copy.index('openOutputStream(destination, "w")'))

    def test_existing_content_is_never_deleted_by_guard(self):
        guard = self.copy.split("if (ACTIVE_MUTATION.get()", 1)[0]
        self.assertNotIn(".delete(", guard)
        self.assertIn("choose a different file name", guard)

    def test_alias_guard_precedes_metadata_query(self):
        self.assertLess(self.copy.index("sameDocument(source, destination)"),
                        self.copy.index("query(destination,"))

    def test_unknown_or_misreported_size_requires_empty_stream(self):
        self.assertIn("openInputStream(destination)", self.copy)
        self.assertIn("probe.read() != -1", self.copy)
        self.assertLess(self.copy.index("probe.read() != -1"),
                        self.copy.index('openOutputStream(destination, "w")'))

    def test_unreadable_destination_fails_closed(self):
        self.assertIn("Cannot verify destination is empty", self.copy)
        self.assertIn("copy cancelled to protect existing files", self.copy)
        self.assertLess(self.copy.index("Cannot verify destination is empty"),
                        self.copy.index("ACTIVE_COPY.compareAndSet(false, true)"))


if __name__ == "__main__":
    unittest.main()
