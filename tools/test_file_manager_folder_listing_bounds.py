"""Regression checks for bounded SAF folder listings and recursive discovery."""
from pathlib import Path
import unittest

SOURCE = (Path(__file__).resolve().parents[1] /
          "app/src/main/java/com/study/pwjarvis/FileManagerActivity.java").read_text()


class FileManagerFolderListingBounds(unittest.TestCase):
    def scan_method(self):
        return SOURCE.split("private String listGrantedFolder(", 1)[1].split(
            "private void openPickedFile(", 1
        )[0]

    def test_document_and_visit_limits_apply_to_non_recursive_lists(self):
        body = self.scan_method()
        self.assertIn("if (++visited > MAX_VISITED || result.size() >= MAX_DOCUMENTS)", body)
        self.assertNotIn("if (recursive && (++visited", body)

    def test_limit_stops_current_cursor_and_pending_parent_traversal(self):
        body = self.scan_method()
        self.assertIn("limitReached = true;", body)
        self.assertIn("break;", body)
        self.assertIn("while (!pending.isEmpty() && !limitReached", body)

    def test_limit_is_reported_distinctly_from_provider_failures(self):
        body = self.scan_method()
        self.assertIn('return limitReached ? " (scan limit reached)" :', body)
        self.assertIn("some folders unavailable, tap Refresh to retry", body)

    def test_existing_budgets_remain_authoritative(self):
        self.assertIn("MAX_DOCUMENTS = 5000, MAX_VISITED = 100000", SOURCE)


if __name__ == "__main__":
    unittest.main()
