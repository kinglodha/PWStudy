"""Regression checks for bounded, fail-closed local folder deletion preflight."""
from pathlib import Path
import unittest

SOURCE = (Path(__file__).resolve().parents[1] /
          "app/src/main/java/com/study/pwjarvis/FileManagerActivity.java").read_text()


class SafeDeleteStreamingPreflight(unittest.TestCase):
    def test_preflight_uses_the_shared_bounded_reader(self):
        method = SOURCE.split("private boolean safeDeletionTree(File root)", 1)[1].split(
            "/** Copy through a user-selected destination", 1
        )[0]
        self.assertIn("readChildrenBounded(item, remaining)", method)
        self.assertNotIn("item.listFiles()", method)

    def test_preflight_accounts_for_visited_and_pending_entries(self):
        method = SOURCE.split("private boolean safeDeletionTree(File root)", 1)[1].split(
            "/** Copy through a user-selected destination", 1
        )[0]
        self.assertIn("MAX_VISITED - visited - pending.size()", method)
        self.assertIn("if (remaining < 0) return false;", method)

    def test_truncated_or_unreadable_tree_fails_before_delete(self):
        method = SOURCE.split("private boolean safeDeletionTree(File root)", 1)[1].split(
            "/** Copy through a user-selected destination", 1
        )[0]
        self.assertIn("children == null || children.truncated", method)
        delete = SOURCE.split("private void deleteEntry(Entry entry)", 1)[1].split(
            "/** Validate every descendant", 1
        )[0]
        self.assertLess(delete.index("safeDeletionTree(target)"), delete.index("entry.doc.delete()"))

    def test_stream_reader_closes_directory_stream(self):
        reader = SOURCE.split("private static ChildBatch readChildrenBounded", 1)[1]
        self.assertIn("try (java.nio.file.DirectoryStream", reader)
        self.assertIn("children.truncated", SOURCE)

    def test_mid_iteration_io_errors_are_normalized_and_fail_closed(self):
        reader = SOURCE.split("private static final class Api26DirectoryReader", 1)[1].split(
            "// ListView row identity", 1
        )[0]
        self.assertIn("catch (java.nio.file.DirectoryIteratorException error)", reader)
        self.assertIn("cause instanceof IOException", reader)
        self.assertIn('new IOException("Unable to enumerate directory", error)', reader)


if __name__ == "__main__":
    unittest.main()
