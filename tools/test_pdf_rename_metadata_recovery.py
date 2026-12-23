"""Regression checks for PDF rename metadata failures after a successful rename."""
from pathlib import Path
import unittest

SOURCE = (Path(__file__).resolve().parents[1] /
          "app/src/main/java/com/study/pwjarvis/PdfManagerActivity.java").read_text()
MIGRATION = SOURCE.split("private List<String> moveMetadata(", 1)[1].split(
    "private void updateIds(", 1)[0]
RENAME = SOURCE.split("private void rename(Item file)", 1)[1].split(
    "private void migrateSet(", 1)[0]


class PdfRenameMetadataRecovery(unittest.TestCase):
    def test_each_metadata_store_isolated_from_other_migrations(self):
        for operation in (
            "PdfReadingOptions.moved", "PdfInk.move", "PdfRecentHistory.rename",
            "PdfReadingProgress.move", "PdfReaderSettings.movePage",
            "PdfViewport.move", "PdfStudyStorage.move", "PdfBookmarks.move",
        ):
            with self.subTest(operation=operation):
                start = MIGRATION.index(operation)
                before = MIGRATION.rfind("try {", 0, start)
                after = MIGRATION.find("catch(RuntimeException unavailable)", start)
                self.assertGreaterEqual(before, 0)
                self.assertGreater(after, start)

    def test_metadata_failures_are_reported_without_claiming_rename_failed(self):
        self.assertIn("List<String> failures=new ArrayList<>()", MIGRATION)
        self.assertIn('failures.add("named bookmarks")', MIGRATION)
        self.assertIn("List<String> metadataFailures=moveMetadata(file,newId,newName)", RENAME)
        self.assertIn('"Renamed; some reading data could not be transferred"', RENAME)

    def test_library_refresh_runs_after_metadata_migration_attempt(self):
        migration = RENAME.index("moveMetadata(file,newId,newName)")
        refresh = RENAME.index("readRecents(); resumeCards(); refresh();", migration)
        scan = RENAME.index("scan();", refresh)
        self.assertLess(migration, refresh)
        self.assertLess(refresh, scan)

    def test_library_label_migration_failure_does_not_skip_refresh(self):
        self.assertIn('catch(RuntimeException unavailable) { metadataFailures.add("library labels"); }', RENAME)
        self.assertIn("readRecents(); resumeCards(); refresh();", RENAME)


if __name__ == "__main__":
    unittest.main()
