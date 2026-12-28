"""Regression checks for bounded, streaming local File Manager listings."""
from pathlib import Path
import unittest

SOURCE = (Path(__file__).resolve().parents[1] /
          "app/src/main/java/com/study/pwjarvis/FileManagerActivity.java").read_text()


class StreamingDirectoryScan(unittest.TestCase):
    def test_api_26_uses_a_closable_directory_stream(self):
        self.assertIn("Build.VERSION.SDK_INT >= 26", SOURCE)
        self.assertIn("java.nio.file.Files.newDirectoryStream(directory.toPath())", SOURCE)
        self.assertIn("try (java.nio.file.DirectoryStream", SOURCE)

    def test_stream_stops_after_one_entry_beyond_the_limit(self):
        self.assertIn("if (files.size() >= limit)", SOURCE)
        self.assertIn("truncated = true;", SOURCE)

    def test_api_23_to_25_keep_a_bounded_result_fallback(self):
        fallback = SOURCE.split("private static ChildBatch readChildrenBounded", 1)[1]
        fallback = fallback.split("private static final class Api26DirectoryReader", 1)[0]
        self.assertIn("File[] all = directory.listFiles();", fallback)
        self.assertIn("Math.min(all.length, Math.max(0, limit))", fallback)
        self.assertIn("all.length > count", fallback)

    def test_normal_folder_listing_uses_the_bounded_reader(self):
        self.assertIn("readChildrenBounded(new File(folder.getUri().getPath())", SOURCE)

    def test_recursive_discovery_uses_remaining_visit_budget(self):
        self.assertIn("int remaining = MAX_VISITED - visited - queue.size();", SOURCE)
        # The activity scan supplies a cancellation predicate as the third argument.
        self.assertIn("readChildrenBounded(next, Math.max(0, remaining),", SOURCE)
        self.assertIn("() -> ticket != generation || Thread.currentThread().isInterrupted()", SOURCE)

    def test_stream_limit_is_reported_without_deleting_files(self):
        self.assertIn('if (children.truncated) label += " (scan limit reached)";', SOURCE)
        self.assertIn("children.truncated", SOURCE)

    def test_api_26_stream_checks_cancellation_between_entries(self):
        reader = SOURCE.split("private static final class Api26DirectoryReader", 1)[1].split(
            "// ListView row identity", 1
        )[0]
        self.assertIn("cancellation.isCancelled()", reader)
        self.assertIn('new java.io.InterruptedIOException("Directory scan cancelled")', reader)

    def test_refresh_scans_are_cancelled_when_generation_changes(self):
        self.assertIn("() -> ticket != generation || Thread.currentThread().isInterrupted()", SOURCE)
        self.assertIn("readChildrenBounded(next, Math.max(0, remaining),", SOURCE)
        self.assertIn("Math.min(MAX_VISITED, MAX_DOCUMENTS),", SOURCE)

    def test_api_23_fallback_checks_cancellation_while_collecting(self):
        fallback = SOURCE.split("private static ChildBatch readChildrenBounded(", 1)[1].split(
            "// Isolated so API 23-25", 1
        )[0]
        self.assertIn("if (cancellation.isCancelled()) return null;", fallback)
        self.assertIn("File[] all = directory.listFiles();", fallback)

    def test_safe_delete_uses_non_activity_cancellable_bounded_reader(self):
        self.assertIn("ChildBatch children = readChildrenBounded(item, remaining);", SOURCE)


if __name__ == "__main__":
    unittest.main()
