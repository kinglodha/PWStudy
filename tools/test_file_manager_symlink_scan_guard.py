"""Regression checks for cycle-safe local File Manager discovery."""
from pathlib import Path
import unittest

SOURCE = (Path(__file__).resolve().parents[1] /
          "app/src/main/java/com/study/pwjarvis/FileManagerActivity.java").read_text()


class FileManagerSymlinkScanGuard(unittest.TestCase):
    def test_recursive_local_scan_tracks_canonical_directory_paths(self):
        scan = SOURCE.split("} else if (scanAll) {", 1)[1].split(
            "} else {\n                    File[] children", 1
        )[0]
        self.assertIn("Set<String> visitedDirectories = new HashSet<>();", scan)
        self.assertIn("next.getCanonicalPath()", scan)
        self.assertIn("if (!visitedDirectories.add(canonical)) continue;", scan)

    def test_canonical_path_is_checked_before_listing_children(self):
        scan = SOURCE.split("} else if (scanAll) {", 1)[1].split(
            "} else {\n                    ChildBatch children", 1
        )[0]
        self.assertLess(scan.index("visitedDirectories.add(canonical)"),
                        scan.index("readChildrenBounded(next"))

    def test_unresolvable_paths_are_counted_as_inaccessible(self):
        self.assertIn(
            "catch (IOException inaccessible) { unreadable++; continue; }",
            SOURCE,
        )

    def test_scan_remains_bounded(self):
        self.assertIn("visited < MAX_VISITED", SOURCE)
        self.assertIn("result.size() < MAX_DOCUMENTS", SOURCE)


if __name__ == "__main__":
    unittest.main()
